'use strict';

const fs = require('fs');
const path = require('path');
const os = require('os');
const { spawn } = require('child_process');
const {
  defaultStyleForPreset,
  SPEECH_LANGUAGES
} = require('../shared/constants');
const {
  genId,
  normalizePersianCharacters,
  processWords,
  applyVocabularyReplacements,
  buildCues
} = require('../shared/persianNlp');

const SENTENCE_END_CHARS = new Set(['.', '؟', '?', '!', '؛', '…']);

/**
 * Converts TinyASR raw word array (`[{ text, start, end, join }]` in seconds)
 * into clean monotonic millisecond Word objects, handling `join=true` subword/punctuation
 * attachment and smooth intra-phrase micro-gap bridging (<= 140ms) for silky Karaoke animations!
 */
function parseTinyAsrWords(rawWords, durationMs = 0) {
  if (!Array.isArray(rawWords) || rawWords.length === 0) return [];

  const merged = [];
  for (const rw of rawWords) {
    if (!rw || typeof rw.text !== 'string') continue;
    const normalized = normalizePersianCharacters(rw.text).replace(/\r?\n/g, ' ').trim();
    if (!normalized) continue;

    const startMs = Math.max(0, Math.round(Number(rw.start || 0) * 1000));
    const endMs = Math.max(startMs + 40, Math.round(Number(rw.end || 0) * 1000));

    if (rw.join && merged.length > 0) {
      const prev = merged[merged.length - 1];
      prev.text = `${prev.text}${normalized}`;
      prev.endMs = Math.max(prev.endMs, endMs);
    } else {
      merged.push({
        id: genId(),
        text: normalized,
        startMs,
        endMs,
        confidence: 1,
        isFiller: false,
        emphasisColor: null,
        emphasisScale: 1
      });
    }
  }

  // Filter pure-punctuation orphan tokens & enforce monotonic bounds
  const clean = merged.filter((w) => /[\p{L}\p{N}]/u.test(w.text));
  for (let i = 0; i < clean.length; i++) {
    const w = clean[i];
    if (durationMs > 0) {
      w.startMs = Math.min(w.startMs, Math.max(0, durationMs - 40));
      w.endMs = Math.min(Math.max(w.startMs + 40, w.endMs), durationMs);
    }
    if (i > 0) {
      const prev = clean[i - 1];
      if (w.startMs < prev.endMs) {
        w.startMs = prev.endMs;
      } else {
        // Bridge tiny intra-phrase gaps (<= 140ms) so Karaoke/Highlight flows continuously without flicker
        const gap = w.startMs - prev.endMs;
        const prevLastCh = prev.text ? prev.text[prev.text.length - 1] : '';
        if (gap > 0 && gap <= 140 && !SENTENCE_END_CHARS.has(prevLastCh)) {
          prev.endMs = w.startMs;
        }
      }
      if (w.endMs <= w.startMs) {
        w.endMs = w.startMs + 50;
      }
    }
  }

  return clean;
}

/**
 * Ultra-Fast 100% Offline Built-in TinyASR v2 Transcription Engine for Windows:
 * - Zero external downloads — Persian v2 (34MB), English (32MB), Spoken LID (3.7MB) & Silero VAD (1.9MB) are built-in!
 * - Native standalone Rust SIMD `tinyasr-cli.exe` (~14–16x realtime on CPU: 1 min in ~4.5s, 5 min in ~19s)
 * - Built-in Silero VAD handles arbitrary-length videos/podcasts with zero token truncation or dropped segments
 * - Native CTC word-level timestamps + Custom Page Vocabulary contextual boosting + Persian NLP!
 */
class WhisperEngine {
  constructor(appPaths, ffmpegTools, modelManager, store) {
    this.paths = appPaths;
    this.ffmpeg = ffmpegTools;
    this.modelManager = modelManager;
    this.store = store;
    this.activeAbort = null;
    this.activeChild = null;
  }

  cancel() {
    if (this.activeAbort) {
      this.activeAbort.abort();
      this.activeAbort = null;
    }
    if (this.activeChild) {
      try { this.activeChild.kill('SIGKILL'); } catch {}
      this.activeChild = null;
    }
  }

  async transcribeFile(filePath, options = {}, onProgress = () => {}) {
    this.cancel();
    const controller = new AbortController();
    this.activeAbort = controller;
    const signal = controller.signal;

    let maxProgress = 0;
    const activeEngineLabel = 'TinyASR v2 • آفلاین';
    const emit = (stage, rawProgress, detailText, liveText = '') => {
      const clamped = Math.max(0, Math.min(1, rawProgress));
      maxProgress = Math.max(maxProgress, clamped);
      onProgress({
        stage,
        overallProgress: maxProgress,
        detailText,
        liveRecognizedText: liveText,
        engineLabel: activeEngineLabel,
        isGpu: false
      });
    };

    const tempRunDir = path.join(this.paths.cacheDir, `run_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`);
    fs.mkdirSync(tempRunDir, { recursive: true });

    try {
      emit('PREPARING_MODEL', 0.04, 'آماده‌سازی موتور هوشمند داخلی TinyASR v2...');

      const langEntry = SPEECH_LANGUAGES.find((l) => l.id === options.speechLanguage) || SPEECH_LANGUAGES[0];
      const langCode = langEntry.whisperCode; // 'fa' | 'en' | 'auto'

      const models = await this.modelManager.ensureBundledModelsReady({
        needEnglish: langCode === 'en' || langCode === 'auto',
        needLid: langCode === 'auto'
      });

      if (!fs.existsSync(this.paths.tinyAsrCliPath)) {
        throw new Error('فایل اجرایی موتور TinyASR یافت نشد. لطفاً برنامه را مجدداً نصب کنید.');
      }

      emit('EXTRACTING_AUDIO', 0.10, 'تحلیل اطلاعات فایل و استخراج صدا با کیفیت ۱۶ کیلوهرتز...');
      const mediaInfo = await this.ffmpeg.probeMedia(filePath);
      if (!mediaInfo.hasAudio) {
        throw new Error('فایل انتخاب‌شده هیچ ترک صوتی ندارد.');
      }
      if (signal.aborted) throw Object.assign(new Error('عملیات لغو شد'), { name: 'AbortError' });

      const samples16k = await this.ffmpeg.extract16kMonoFloat32(filePath, {
        enableDenoiser: Boolean(options.enableDenoiser),
        signal
      });
      if (!samples16k || samples16k.length < 160) {
        throw new Error('صدایی برای پردازش یافت نشد.');
      }

      const rawAudioPath = path.join(tempRunDir, 'audio_16k.f32');
      const outJsonPath = path.join(tempRunDir, 'tinyasr_out.json');
      fs.writeFileSync(
        rawAudioPath,
        Buffer.from(samples16k.buffer, samples16k.byteOffset, samples16k.byteLength)
      );

      const vocab = this.store.getVocabulary();
      const contextTerms = (vocab.terms || [])
        .map((t) => String(t || '').trim())
        .filter(Boolean)
        .slice(0, 40)
        .join('\n');

      const settings = this.store.getSettings();
      const logicalCores = Math.max(2, (os.cpus() || []).length);
      // TinyASR achieves peak speed with 4..6 threads (avoids thread oversubscription overhead)
      const threads = settings.cpuThreads > 0
        ? Math.min(logicalCores, settings.cpuThreads)
        : Math.max(2, Math.min(6, logicalCores));

      const beam = options.accuracyMode === 'HIGH_ACCURACY' ? 8 : 4;
      let livePreviewText = '';

      emit(
        'RUNNING_WHISPER',
        0.18,
        beam >= 8
          ? `تشخیص فوق‌دقیق گفتار (Beam ${beam}) با ${threads} هسته سریع...`
          : `تشخیص فوق‌سریع گفتار با موتور داخلی TinyASR v2 (${threads} هسته)...`
      );

      const cliResult = await this._runTinyAsrCli({
        models,
        rawAudioPath,
        outJsonPath,
        langCode,
        beam,
        threads,
        contextTerms,
        signal,
        onDetectedLang: (code) => {
          const label = code === 'en' ? 'انگلیسی' : 'فارسی';
          emit('RUNNING_WHISPER', 0.20, `زبان گفتار تشخیص داده شد: ${label}...`, livePreviewText);
        },
        onProgressFraction: (frac) => {
          const mapped = 0.18 + Math.max(0, Math.min(1, frac)) * 0.74;
          const pct = Math.round(Math.max(0, Math.min(1, frac)) * 100);
          emit('RUNNING_WHISPER', mapped, `تشخیص گفتار و زمان‌بندی دقیق کلمات (${pct}٪)...`, livePreviewText);
        },
        onLivePiece: (pieceText) => {
          const clean = normalizePersianCharacters(pieceText).trim();
          if (clean) {
            livePreviewText = livePreviewText ? `${livePreviewText} ${clean}` : clean;
            if (livePreviewText.length > 260) {
              livePreviewText = '… ' + livePreviewText.slice(-240);
            }
            emit('RUNNING_WHISPER', maxProgress, 'در حال استخراج کلمات...', livePreviewText);
          }
        }
      });

      if (signal.aborted) throw Object.assign(new Error('عملیات لغو شد'), { name: 'AbortError' });

      emit('POST_PROCESSING', 0.94, 'مرتب‌سازی کلمات، نیم‌فاصله فارسی و ساخت خطوط زیرنویس...', livePreviewText);

      const parsedWords = parseTinyAsrWords(cliResult.words, mediaInfo.durationMs);
      const vocabApplied = applyVocabularyReplacements(parsedWords, vocab.replacements);

      const resolvedLang = String(cliResult.language || langCode || 'fa').toLowerCase();
      const finalWords = resolvedLang === 'en'
        ? vocabApplied
        : processWords(vocabApplied, {
            removeFillers: options.removeFillers !== false,
            writingStyle: options.writingStyle || 'COLLOQUIAL'
          });

      const pauseSplit = Number(options.pauseSplitThresholdMs || 520);
      const styleConfig = defaultStyleForPreset(options.initialPreset || 'INSTAGRAM');
      const cues = buildCues(finalWords, styleConfig.maxWordsPerCue, pauseSplit);

      // Build lightweight thumbnail + waveform peaks cache
      let thumbnailPath = null;
      if (!mediaInfo.isAudioOnly) {
        try {
          const thumbOut = path.join(this.paths.cacheDir, `thumb_${Date.now()}.jpg`);
          thumbnailPath = await this.ffmpeg.extractThumbnail(filePath, thumbOut);
        } catch {
          thumbnailPath = null;
        }
      }

      const waveformPeaks = this._computeWaveformFromFloat32(samples16k, 320);

      const project = {
        id: genId(),
        title: mediaInfo.title,
        videoPath: filePath,
        thumbnailPath,
        durationMs: mediaInfo.durationMs,
        videoWidth: mediaInfo.isAudioOnly ? 1080 : mediaInfo.width,
        videoHeight: mediaInfo.isAudioOnly ? 1920 : mediaInfo.height,
        fps: mediaInfo.fps || 30,
        isAudioOnly: mediaInfo.isAudioOnly,
        rawWords: vocabApplied,
        cues,
        waveformPeaks,
        styleConfig,
        options: { ...options, detectedLanguage: resolvedLang },
        aspectRatio: mediaInfo.isAudioOnly ? 'REELS_9_16' : 'ORIGINAL',
        frameFitMode: 'FIT',
        videoZoom: 1.0,
        mirrorVideoHorizontally: false,
        blurBgRadius: 22,
        trimStartMs: 0,
        trimEndMs: 0,
        updatedAtEpochMs: Date.now()
      };

      const saved = this.store.saveProject(project);
      emit('POST_PROCESSING', 1.0, `آماده شد! ${finalWords.length} کلمه تشخیص داده شد.`, livePreviewText);
      return saved;
    } finally {
      this.activeAbort = null;
      this.activeChild = null;
      try { fs.rmSync(tempRunDir, { recursive: true, force: true }); } catch {}
    }
  }

  _computeWaveformFromFloat32(samples, count = 320) {
    const step = Math.max(1, Math.floor(samples.length / count));
    const peaks = new Array(count);
    let maxRms = 0.01;
    for (let b = 0; b < count; b++) {
      const s = b * step;
      const e = Math.min(samples.length, s + step);
      let sumSq = 0;
      for (let k = s; k < e; k++) sumSq += samples[k] * samples[k];
      const rms = Math.sqrt(sumSq / Math.max(1, e - s));
      peaks[b] = rms;
      if (rms > maxRms) maxRms = rms;
    }
    for (let b = 0; b < count; b++) {
      peaks[b] = Math.max(0.06, Math.min(1, peaks[b] / maxRms));
    }
    return peaks;
  }

  _runTinyAsrCli({
    models,
    rawAudioPath,
    outJsonPath,
    langCode,
    beam,
    threads,
    contextTerms,
    signal,
    onDetectedLang,
    onProgressFraction,
    onLivePiece
  }) {
    return new Promise((resolve, reject) => {
      const args = [
        '--model', models.faModelPath,
        '--vad', models.vadModelPath,
        '--audio', rawAudioPath,
        '--out', outJsonPath,
        '--lang', langCode,
        '--beam', String(beam),
        '--threads', String(threads)
      ];

      if (models.enModelPath) {
        args.push('--en-model', models.enModelPath);
      }
      if (models.lidModelPath) {
        args.push('--lid', models.lidModelPath);
      }
      if (contextTerms) {
        args.push('--context', contextTerms);
      }

      const proc = spawn(this.paths.tinyAsrCliPath, args, {
        cwd: this.paths.binDir,
        windowsHide: true
      });
      this.activeChild = proc;

      let stderr = '';
      let stdoutBuf = '';
      let settled = false;

      const finish = (err, data) => {
        if (settled) return;
        settled = true;
        if (this.activeChild === proc) this.activeChild = null;
        if (signal && onAbort) signal.removeEventListener('abort', onAbort);
        if (err) reject(err);
        else resolve(data);
      };

      const onAbort = () => {
        try { proc.kill('SIGKILL'); } catch {}
        finish(Object.assign(new Error('پردازش لغو شد'), { name: 'AbortError' }));
      };
      if (signal) {
        if (signal.aborted) return onAbort();
        signal.addEventListener('abort', onAbort, { once: true });
      }

      proc.stdout.on('data', (chunk) => {
        stdoutBuf += chunk.toString('utf8');
        let idx;
        while ((idx = stdoutBuf.indexOf('\n')) >= 0) {
          const line = stdoutBuf.slice(0, idx).trim();
          stdoutBuf = stdoutBuf.slice(idx + 1);
          if (!line) continue;
          if (line.startsWith('PROGRESS ')) {
            const val = Number(line.slice(9));
            if (Number.isFinite(val)) onProgressFraction(val);
          } else if (line.startsWith('LIVE ')) {
            onLivePiece(line.slice(5));
          } else if (line.startsWith('LANG ')) {
            onDetectedLang(line.slice(5).trim());
          }
        }
      });

      proc.stderr.on('data', (chunk) => {
        stderr += chunk.toString('utf8');
      });

      proc.on('error', (err) => finish(err));
      proc.on('close', (code) => {
        if (code === 0 && fs.existsSync(outJsonPath)) {
          try {
            const parsed = JSON.parse(fs.readFileSync(outJsonPath, 'utf8'));
            return finish(null, parsed);
          } catch (e) {
            return finish(new Error(`خطا در خواندن خروجی JSON موتور TinyASR: ${e.message}`));
          }
        }
        finish(new Error(stderr.slice(-600) || `موتور TinyASR با کد ${code} متوقف شد.`));
      });
    });
  }
}

module.exports = { WhisperEngine, parseTinyAsrWords };
