'use strict';

const { genId, normalizePersianCharacters } = require('./persianNlp');

/**
 * 1. Natural-pause 18..28s audio splitter (16kHz Mono Float32 PCM)
 *    Keeps exact original timeline offsets so Whisper never drifts or drops words!
 */
function splitAudioOnNaturalPauses(samples16k) {
  const sr = 16000;
  const total = samples16k.length;
  if (total === 0) return [];
  const maxSingleChunk = 28 * sr;
  if (total <= maxSingleChunk) {
    return [{ startSample: 0, endSample: total, offsetMs: 0 }];
  }

  const minChunk = 16 * sr;
  const targetChunk = 22 * sr;
  const maxChunk = 27 * sr;
  const winSize = 320; // 20ms RMS window

  const chunks = [];
  let cursor = 0;

  while (cursor < total) {
    if (total - cursor <= maxSingleChunk) {
      chunks.push({ startSample: cursor, endSample: total, offsetMs: Math.round((cursor * 1000) / sr) });
      break;
    }

    const searchStart = Math.min(total - winSize, cursor + minChunk);
    const searchEnd = Math.min(total - winSize, cursor + maxChunk);
    let bestSplit = Math.min(total, cursor + targetChunk);
    let bestScore = Infinity;

    for (let pos = searchStart; pos < searchEnd; pos += winSize) {
      let sumSq = 0;
      for (let k = pos; k < pos + winSize && k < total; k++) {
        const v = samples16k[k];
        sumSq += v * v;
      }
      const rms = Math.sqrt(sumSq / winSize);
      const distPenalty = Math.abs(pos - (cursor + targetChunk)) / (10 * sr) * 0.004;
      const score = rms + distPenalty;
      if (score < bestScore) {
        bestScore = score;
        bestSplit = pos + Math.floor(winSize / 2);
      }
    }

    chunks.push({ startSample: cursor, endSample: bestSplit, offsetMs: Math.round((cursor * 1000) / sr) });
    cursor = bestSplit;
  }

  return chunks;
}

/**
 * 2. Persian Token Aligner for whisper-cli `--output-json-full` segments:
 *    Reconstructs clean UTF-8 Persian words (even across BPE subword byte splits),
 *    prefers DTW word timestamps when valid, and smoothly redistributes collapsed timestamps!
 */
function alignWhisperJsonSegments(transcriptionArray, offsetMs = 0) {
  const outWords = [];
  if (!Array.isArray(transcriptionArray)) return outWords;

  for (const seg of transcriptionArray) {
    const segStart = Math.max(0, (seg.offsets ? seg.offsets.from : 0) + offsetMs);
    const segEnd = Math.max(segStart + 120, (seg.offsets ? seg.offsets.to : segStart + 300) + offsetMs);
    const tokens = Array.isArray(seg.tokens) ? seg.tokens : [];

    // Filter out Whisper special control tokens like [_BEG_], [_TT_123], [_EOT_]
    const contentTokens = tokens.filter((t) => {
      const txt = String(t.text || '');
      if (!txt) return false;
      if (/^\[_.*\]$/.test(txt.trim())) return false;
      if (txt.trim().startsWith('<|') && txt.trim().endsWith('|>')) return false;
      return true;
    });

    let segWords = [];
    if (contentTokens.length > 0) {
      let currentText = '';
      let currentStart = -1;
      let currentEnd = -1;
      let probSum = 0;
      let probCount = 0;

      const flushWord = () => {
        const clean = normalizePersianCharacters(currentText).trim();
        if (clean) {
          const s = currentStart >= 0 ? currentStart : segStart;
          const e = Math.max(s + 40, currentEnd >= 0 ? currentEnd : s + 180);
          segWords.push({
            id: genId(),
            text: clean,
            startMs: s,
            endMs: e,
            confidence: probCount > 0 ? probSum / probCount : 1,
            isFiller: false,
            emphasisColor: null,
            emphasisScale: 1
          });
        }
        currentText = '';
        currentStart = -1;
        currentEnd = -1;
        probSum = 0;
        probCount = 0;
      };

      for (const tok of contentTokens) {
        const rawText = String(tok.text || '');
        const startsWithSpace = /^\s/.test(rawText);
        const tFrom = tok.offsets && typeof tok.offsets.from === 'number' ? tok.offsets.from + offsetMs : segStart;
        const tTo = tok.offsets && typeof tok.offsets.to === 'number' ? tok.offsets.to + offsetMs : tFrom + 80;
        const tDtw = typeof tok.t_dtw === 'number' && tok.t_dtw >= 0 ? tok.t_dtw * 10 + offsetMs : -1;

        const tokStart = tDtw >= 0 ? Math.max(segStart, Math.min(segEnd, tDtw)) : Math.max(segStart, tFrom);
        const tokEnd = tDtw >= 0 ? Math.max(tokStart + 50, Math.min(segEnd, tDtw + 140)) : Math.max(tokStart + 40, tTo);

        if (startsWithSpace && currentText.trim()) {
          flushWord();
        }
        if (currentStart < 0) currentStart = tokStart;
        currentEnd = Math.max(currentEnd, tokEnd);
        currentText += rawText;
        if (typeof tok.p === 'number') {
          probSum += tok.p;
          probCount++;
        }
      }
      flushWord();
    }

    // Fallback: if token list was empty or produced nothing, split segment text cleanly
    if (segWords.length === 0) {
      const fullClean = normalizePersianCharacters(String(seg.text || '')).trim();
      const parts = fullClean.split(/\s+/).filter(Boolean);
      if (parts.length > 0) {
        segWords = distributeWordsAcrossSpan(parts, segStart, segEnd);
      }
    } else if (segWords.length > 1) {
      // Check if Whisper collapsed multiple words onto identical timestamps (very common on Turbo models!)
      let collapsedCount = 0;
      for (let i = 1; i < segWords.length; i++) {
        if (Math.abs(segWords[i].startMs - segWords[i - 1].startMs) <= 25) collapsedCount++;
      }
      if (collapsedCount >= Math.floor(segWords.length / 2)) {
        const redistributed = distributeWordsAcrossSpan(
          segWords.map((w) => w.text),
          segStart,
          segEnd
        );
        segWords = segWords.map((w, idx) => ({
          ...w,
          startMs: redistributed[idx].startMs,
          endMs: redistributed[idx].endMs
        }));
      }
    }

    // Enforce monotonic non-overlapping bounds inside segment
    for (let i = 0; i < segWords.length; i++) {
      if (i > 0 && segWords[i].startMs < segWords[i - 1].endMs) {
        segWords[i].startMs = segWords[i - 1].endMs;
      }
      if (segWords[i].endMs <= segWords[i].startMs) {
        segWords[i].endMs = segWords[i].startMs + 60;
      }
    }

    outWords.push(...segWords);
  }

  // Global monotonic pass
  for (let i = 1; i < outWords.length; i++) {
    if (outWords[i].startMs < outWords[i - 1].endMs) {
      outWords[i].startMs = outWords[i - 1].endMs;
    }
    if (outWords[i].endMs <= outWords[i].startMs) {
      outWords[i].endMs = outWords[i].startMs + 60;
    }
  }

  return outWords;
}

function distributeWordsAcrossSpan(wordTexts, startMs, endMs) {
  const span = Math.max(wordTexts.length * 60, endMs - startMs);
  const weights = wordTexts.map((t) => Math.max(2, t.length));
  const totalW = Math.max(1, weights.reduce((a, b) => a + b, 0));
  let acc = 0;
  let prev = startMs;
  return wordTexts.map((txt, idx) => {
    const ws = idx === 0 ? startMs : prev;
    acc += weights[idx];
    const we = idx === wordTexts.length - 1
      ? Math.max(ws + 50, endMs)
      : Math.max(ws + 50, Math.round(startMs + (acc / totalW) * span));
    prev = we;
    return {
      id: genId(),
      text: txt,
      startMs: ws,
      endMs: we,
      confidence: 1,
      isFiller: false,
      emphasisColor: null,
      emphasisScale: 1
    };
  });
}

/**
 * 3. 10ms RMS Vocal-Energy Word-Boundary Sync Refiner
 *    Snaps loose Whisper phrase start/end overhangs directly onto actual spoken waveform!
 */
function refineWordTimingsWithAudioEnergy(words, samples16k, pauseSplitMs = 520) {
  if (!words || words.length === 0 || !samples16k || samples16k.length < 3200) return words;

  const sr = 16000;
  const frameMs = 10;
  const samplesPerFrame = (sr * frameMs) / 1000; // 160 samples = 10ms
  const numFrames = Math.floor(samples16k.length / samplesPerFrame);
  if (numFrames < 10) return words;

  const rms = new Float32Array(numFrames);
  const sorted = new Float32Array(numFrames);
  for (let f = 0; f < numFrames; f++) {
    let sumSq = 0;
    const base = f * samplesPerFrame;
    for (let k = 0; k < samplesPerFrame; k++) {
      const v = samples16k[base + k];
      sumSq += v * v;
    }
    const r = Math.sqrt(sumSq / samplesPerFrame);
    rms[f] = r;
    sorted[f] = r;
  }
  sorted.sort();
  const noiseFloor = sorted[Math.floor(numFrames * 0.12)];
  const speechRef = sorted[Math.floor(numFrames * 0.85)];
  const threshold = Math.max(noiseFloor * 2.5, noiseFloor + (speechRef - noiseFloor) * 0.14, 0.008);

  // Group into continuous spoken phrases separated by >= pauseSplitMs
  const phrases = [];
  let cur = [words[0]];
  for (let i = 1; i < words.length; i++) {
    if (words[i].startMs - cur[cur.length - 1].endMs >= pauseSplitMs) {
      phrases.push(cur);
      cur = [words[i]];
    } else {
      cur.push(words[i]);
    }
  }
  phrases.push(cur);

  const refined = [];
  for (const phrase of phrases) {
    const pStart = phrase[0].startMs;
    const pEnd = phrase[phrase.length - 1].endMs;
    const oldSpan = Math.max(120, pEnd - pStart);

    const searchFrom = Math.max(0, Math.floor((pStart - 180) / frameMs));
    const searchTo = Math.min(numFrames - 1, Math.floor((pEnd + 180) / frameMs));

    let firstSpeechFrame = -1;
    for (let f = searchFrom; f <= searchTo - 2; f++) {
      if (rms[f] >= threshold && rms[f + 1] >= threshold) {
        firstSpeechFrame = f;
        break;
      }
    }
    let lastSpeechFrame = -1;
    for (let f = searchTo; f >= searchFrom + 2; f--) {
      if (rms[f] >= threshold && rms[f - 1] >= threshold) {
        lastSpeechFrame = f;
        break;
      }
    }

    if (firstSpeechFrame >= 0 && lastSpeechFrame > firstSpeechFrame) {
      const snappedStart = Math.max(0, firstSpeechFrame * frameMs - 30);
      const snappedEnd = Math.max(snappedStart + 120, (lastSpeechFrame + 1) * frameMs + 40);
      const startDelta = Math.abs(snappedStart - pStart);
      const endDelta = Math.abs(snappedEnd - pEnd);

      const newStart = startDelta <= 900 ? snappedStart : pStart;
      const newEnd = endDelta <= 900 ? snappedEnd : pEnd;
      const newSpan = Math.max(phrase.length * 60, newEnd - newStart);

      let prevEnd = newStart;
      for (let i = 0; i < phrase.length; i++) {
        const w = phrase[i];
        const relS = Math.max(0, Math.min(1, (w.startMs - pStart) / oldSpan));
        const relE = Math.max(relS, Math.min(1, (w.endMs - pStart) / oldSpan));
        const ws = i === 0 ? newStart : Math.max(prevEnd, Math.round(newStart + relS * newSpan));
        const we = i === phrase.length - 1
          ? Math.max(ws + 50, newEnd)
          : Math.max(ws + 50, Math.round(newStart + relE * newSpan));
        prevEnd = we;
        refined.push({ ...w, startMs: ws, endMs: we });
      }
    } else {
      refined.push(...phrase);
    }
  }

  return refined;
}

module.exports = {
  splitAudioOnNaturalPauses,
  alignWhisperJsonSegments,
  refineWordTimingsWithAudioEnergy
};
