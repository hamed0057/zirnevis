'use strict';

const { genId, normalizePersianCharacters } = require('./persianNlp');

/**
 * 1. Natural-pause audio splitter (16kHz Mono Float32 PCM)
 *    - For Persian / Auto (high-density ~4.5 BPE tokens/word): splits into 8.5..13s chunks along
 *      120ms inter-sentence breath valleys so prebuilt whisper-cli.exe NEVER hits its 220-token
 *      per-window ceiling and NEVER drops 3-6s at the end of fast Reels!
 *    - For English (low token density): uses 16..25s chunks with the same 120ms pause valley.
 *    - Trims dead leading/trailing silence (< -46 dBFS, keeping 250ms safety pads) while keeping
 *      exact original millisecond offsets (zero cumulative sync drift!).
 */
function buildTrimmedChunk(samples16k, start, end, sr) {
  if (end <= start) return null;
  const frameSamples = 320; // 20ms
  const leadPad = 4000; // 250ms safety lead-in
  const tailPad = 4000; // 250ms safety tail
  let activeStart = start;
  let foundSound = false;

  for (let pos = start; pos + frameSamples <= end; pos += frameSamples) {
    let sumSq = 0;
    for (let i = pos; i < pos + frameSamples; i += 4) {
      const v = samples16k[i];
      sumSq += v * v;
    }
    const rms = Math.sqrt(sumSq / (frameSamples / 4));
    if (rms >= 0.005) {
      activeStart = Math.max(start, pos - leadPad);
      foundSound = true;
      break;
    }
  }

  if (!foundSound) {
    // Check if pure digital silence (< -58 dBFS)
    let sumSq = 0;
    let count = 0;
    for (let i = start; i < end; i += 8) {
      const v = samples16k[i];
      sumSq += v * v;
      count++;
    }
    const rms = Math.sqrt(sumSq / Math.max(1, count));
    if (rms < 0.0012) return null;
    return { startSample: start, endSample: end, offsetMs: Math.round((start * 1000) / sr) };
  }

  let activeEnd = end;
  for (let tailPos = end - frameSamples; tailPos >= activeStart; tailPos -= frameSamples) {
    let sumSq = 0;
    for (let i = tailPos; i < tailPos + frameSamples; i += 4) {
      const v = samples16k[i];
      sumSq += v * v;
    }
    const rms = Math.sqrt(sumSq / (frameSamples / 4));
    if (rms >= 0.005) {
      activeEnd = Math.min(end, tailPos + frameSamples + tailPad);
      break;
    }
  }

  const finalEnd = Math.max(activeStart + 1, activeEnd);
  return {
    startSample: activeStart,
    endSample: finalEnd,
    offsetMs: Math.round((activeStart * 1000) / sr)
  };
}

function splitAudioOnNaturalPauses(samples16k, opts = {}) {
  const sr = 16000;
  const total = samples16k.length;
  if (total === 0) return [];

  const isLowDensityLatin = String(opts.language || 'fa').toLowerCase() === 'en';
  const minChunk = (isLowDensityLatin ? 16 : 8.5) * sr;
  const targetChunk = (isLowDensityLatin ? 21 : 11.0) * sr;
  const maxChunk = (isLowDensityLatin ? 25 : 13.0) * sr;
  const maxSingleChunk = maxChunk;

  if (total <= maxSingleChunk) {
    const trimmed = buildTrimmedChunk(samples16k, 0, total, sr);
    return [trimmed || { startSample: 0, endSample: total, offsetMs: 0 }];
  }

  const step = 160; // 10ms search step
  const valleyWin = 1920; // 120ms true inter-sentence breath window
  const chunks = [];
  let cursor = 0;

  while (cursor < total) {
    if (total - cursor <= maxSingleChunk) {
      const last = buildTrimmedChunk(samples16k, cursor, total, sr);
      if (last) chunks.push(last);
      break;
    }

    const searchStart = Math.min(total - valleyWin, Math.round(cursor + minChunk));
    const searchEnd = Math.min(total - sr, Math.round(cursor + maxChunk));
    let bestSplit = Math.min(total, Math.round(cursor + targetChunk));
    let minAvgEnergy = Infinity;

    for (let pos = searchStart; pos + valleyWin <= searchEnd; pos += step) {
      let sumSq = 0;
      for (let k = pos; k < pos + valleyWin; k += 4) {
        const v = samples16k[k];
        sumSq += v * v;
      }
      const avgEnergy = sumSq / (valleyWin / 4);
      if (avgEnergy < minAvgEnergy) {
        minAvgEnergy = avgEnergy;
        bestSplit = pos + Math.floor(valleyWin / 2);
      }
    }

    const built = buildTrimmedChunk(samples16k, cursor, bestSplit, sr);
    if (built) chunks.push(built);
    cursor = bestSplit;
  }

  return chunks.length > 0 ? chunks : [{ startSample: 0, endSample: total, offsetMs: 0 }];
}

/**
 * Finds the quietest 100ms natural pause near the middle [35%..65%] of a chunk
 * for automatic safety re-splitting if ultra-fast speech ever approaches whisper-cli's 220-token ceiling.
 */
function findBestMidpointSplit(samples16k, startSample, endSample) {
  const len = endSample - startSample;
  const mid = startSample + Math.floor(len / 2);
  const valleyWin = 1600; // 100ms
  const step = 160; // 10ms
  const sStart = startSample + Math.floor(len * 0.35);
  const sEnd = startSample + Math.floor(len * 0.65);
  if (sEnd - sStart <= valleyWin) return mid;

  let best = mid;
  let minE = Infinity;
  for (let pos = sStart; pos + valleyWin <= sEnd; pos += step) {
    let sumSq = 0;
    for (let k = pos; k < pos + valleyWin; k += 4) {
      const v = samples16k[k];
      sumSq += v * v;
    }
    const avg = sumSq / (valleyWin / 4);
    if (avg < minE) {
      minE = avg;
      best = pos + Math.floor(valleyWin / 2);
    }
  }
  return best;
}

/**
 * Detects when prebuilt whisper-cli.exe hit its internal 220-token ceiling (`n_text_ctx / 2 - 4`)
 * and truncated speech mid-sentence (leaving high token count with no clean [_EOT_]/[_TT_...] ending).
 */
function isLikelyTokenTruncated(transcriptionArray) {
  if (!Array.isArray(transcriptionArray) || transcriptionArray.length === 0) return false;
  let totalTokens = 0;
  for (const seg of transcriptionArray) {
    if (Array.isArray(seg.tokens)) totalTokens += seg.tokens.length;
  }
  if (totalTokens >= 210) return true;
  if (totalTokens >= 198) {
    const lastSeg = transcriptionArray[transcriptionArray.length - 1];
    const toks = Array.isArray(lastSeg && lastSeg.tokens) ? lastSeg.tokens : [];
    const lastTokText = toks.length > 0 ? String(toks[toks.length - 1].text || '').trim() : '';
    const endedCleanly = lastTokText === '[_EOT_]' || /^\[_TT_\d+\]$/.test(lastTokText);
    if (!endedCleanly) return true;
  }
  return false;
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
  const noiseFloor = sorted[Math.floor(numFrames * 0.15)];
  const speechRef = sorted[Math.floor(numFrames * 0.80)];
  // Cap threshold below speechRef*0.45 so videos with constant background music never over-trim speech
  const threshold = Math.max(
    0.004,
    Math.min(speechRef * 0.45, Math.max(noiseFloor * 1.8 + 0.003, speechRef * 0.18))
  );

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

    let phrasePeak = 0;
    for (let f = searchFrom; f <= searchTo; f++) {
      if (rms[f] > phrasePeak) phrasePeak = rms[f];
    }
    const localThreshold = Math.max(0.003, Math.min(phrasePeak * 0.22, threshold));

    let firstSpeechFrame = -1;
    for (let f = searchFrom; f <= searchTo - 2; f++) {
      if (rms[f] >= localThreshold && rms[f + 1] >= localThreshold) {
        firstSpeechFrame = f;
        break;
      }
    }
    let lastSpeechFrame = -1;
    for (let f = searchTo; f >= searchFrom + 2; f--) {
      if (rms[f] >= localThreshold && rms[f - 1] >= localThreshold) {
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
  findBestMidpointSplit,
  isLikelyTokenTruncated,
  alignWhisperJsonSegments,
  refineWordTimingsWithAudioEnergy
};
