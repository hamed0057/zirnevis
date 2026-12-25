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
  buildWhisperInitialPrompt,
  buildCues
} = require('../shared/persianNlp');
const {
  splitAudioOnNaturalPauses,
  findBestMidpointSplit,
  isLikelyTokenTruncated,
  alignWhisperJsonSegments,
  refineWordTimingsWithAudioEnergy
} = require('../shared/syncRefiner');

/**
 * High-Speed Multi-Core OpenBLAS Windows Whisper.cpp Transcription Engine:
 * - Splits audio on natural pauses (18..28s) keeping exact original timeline offsets
 * - Runs bundled `whisper-cli.exe` with OpenBLAS SIMD across optimal PC cores
 * - Streams live Persian text previews + monotonic progress to the UI
 * - Supports Persian, English, Auto-Detect (99 languages), AND Desktop-exclusive Translate-to-English
 * - Runs 10ms RMS Vocal-Energy word boundary alignment + Custom Page Vocabulary + Persian NLP!
 */
class WhisperEngine {
  constructor(appPaths, ffmpegTools, modelManager, store, gpuTurboManager = null) {
    this.paths = appPaths;
    this.ffmpeg = ffmpegTools;
    this.modelManager = modelManager;
    this.store = store;
    this.gpuTurbo = gpuTurboManager;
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
    let activeEngineLabel = 'CPU OpenBLAS';
    let activeEngineIsGpu = false;
    const emit = (stage, rawProgress, detailText, liveText = '') => {
      const clamped = Math.max(0, Math.min(1, rawProgress));
      maxProgress = Math.max(maxProgress, clamped);
      onProgress({
        stage,
        overallProgress: maxProgress,
        detailText,
        liveRecognizedText: liveText,
        engineLabel: activeEngineLabel,
        isGpu: activeEngineIsGpu
      });
    };

    const tempRunDir = path.join(this.paths.cacheDir, `run_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`);
    fs.mkdirSync(tempRunDir, { recursive: true });

    try {
      emit('PREPARING_MODEL', 0.03, 'بررسی مدل هوش مصنوعی آفلاین...');

      const activeModel = this.modelManager.resolveActiveModel(options.modelId);
      if (!activeModel || !activeModel.filePath || !fs.existsSync(activeModel.filePath)) {
        throw new Error('هیچ مدل آفلاینی نصب نشده است. لطفاً ابتدا از بخش «مدل‌های آفلاین» مدل فارسی ۵۷۴ مگابایتی را دانلود یا انتخاب کنید.');
      }

      emit('EXTRACTING_AUDIO', 0.06, 'تحلیل اطلاعات ویدیو و استخراج صدا با کیفیت ۱۶ کیلوهرتز...');
      const mediaInfo = await this.ffmpeg.probeMedia(filePath);
      if (!mediaInfo.hasAudio) {
        throw new Error('فایل انتخاب‌شده هیچ ترک صوتی ندارد.');
      }

      if (signal.aborted) throw Object.assign(new Error('عملیات لغو شد'), { name: 'AbortError' });

      const samples16k = await this.ffmpeg.extract16kMonoFloat32(filePath, {
        enableDenoiser: Boolean(options.enableDenoiser),
        signal
      });

      const vocab = this.store.getVocabulary();
      const langEntry = SPEECH_LANGUAGES.find((l) => l.id === options.speechLanguage) || SPEECH_LANGUAGES[0];
      const whisperLang = langEntry.whisperCode;
      const initialPrompt = whisperLang === 'en' ? null : buildWhisperInitialPrompt(vocab);

      emit('EXTRACTING_AUDIO', 0.14, 'تقسیم هوشمند صدا بر اساس مکث‌های طبیعی گوینده...');
      const chunks = splitAudioOnNaturalPauses(samples16k, { language: whisperLang });
      if (chunks.length === 0) {
        throw new Error('صدایی برای پردازش یافت نشد.');
      }

      const settings = this.store.getSettings();
      const logicalCores = Math.max(2, (os.cpus() || []).length);
      const threads = settings.cpuThreads > 0
        ? Math.min(logicalCores, settings.cpuThreads)
        : Math.max(2, Math.min(12, logicalCores));

      let runtime = this.gpuTurbo
        ? await this.gpuTurbo.resolveWhisperRuntime(options)
        : {
            useGpu: false,
            exePath: this.paths.whisperCliPath,
            binDir: this.paths.binDir,
            deviceIndex: 0,
            gpuName: null,
            engineLabel: 'CPU OpenBLAS'
          };
      activeEngineLabel = runtime.engineLabel;
      activeEngineIsGpu = Boolean(runtime.useGpu);

      const totalSamples = chunks.reduce((acc, c) => acc + (c.endSample - c.startSample), 0) || 1;
      let processedSamples = 0;
      const allAlignedWords = [];
      let livePreviewText = '';

      emit(
        'RUNNING_WHISPER',
        0.18,
        runtime.useGpu
          ? (chunks.length > 1
              ? `شروع تحلیل توربو ${chunks.length} بخش با کارت گرافیک ${runtime.gpuName || 'NVIDIA CUDA'}...`
              : `تحلیل گفتار توربو با کارت گرافیک ${runtime.gpuName || 'NVIDIA CUDA'}...`)
          : (chunks.length > 1
              ? `شروع تحلیل ${chunks.length} بخش با ${threads} هسته CPU (موتور OpenBLAS)...`
              : `تحلیل گفتار آفلاین با ${threads} هسته سریع (OpenBLAS)...`)
      );

      for (let i = 0; i < chunks.length; i++) {
        if (signal.aborted) throw Object.assign(new Error('عملیات لغو شد'), { name: 'AbortError' });

        const chunk = chunks[i];
        const chunkLen = chunk.endSample - chunk.startSample;
        const chunkBase = 0.18 + (processedSamples / totalSamples) * 0.74;
        const chunkWeight = (chunkLen / totalSamples) * 0.74;
        const chunkPrefix = chunks.length > 1 ? `بخش ${i + 1} از ${chunks.length} • ` : '';

        const runWavRange = async (startSample, endSample, tag, baseP, weightP) => {
          const wavPath = path.join(tempRunDir, `chunk_${tag}.wav`);
          const outBase = path.join(tempRunDir, `chunk_${tag}_out`);
          this.ffmpeg.writeFloat32SliceToWav(samples16k, startSample, endSample, wavPath);

          const execWithRuntime = (rt) => this._runWhisperChunk({
            exePath: rt.exePath,
            binDir: rt.binDir,
            useGpu: rt.useGpu,
            deviceIndex: rt.deviceIndex,
            modelPath: activeModel.filePath,
            dtwPreset: activeModel.dtwPreset,
            wavPath,
            outBase,
            threads,
            whisperLang,
            translateToEnglish: Boolean(options.translateToEnglish),
            highAccuracyMode: options.accuracyMode === 'HIGH_ACCURACY',
            useDtwWordSync: Boolean(options.useDtwWordSync),
            initialPrompt,
            signal,
            onChunkPercent: (pct) => {
              emit(
                'RUNNING_WHISPER',
                baseP + (pct / 100) * weightP * 0.96,
                `${chunkPrefix}تحلیل گفتار (${pct}٪)...`,
                livePreviewText
              );
            },
            onLiveSegmentLine: (line) => {
              const clean = normalizePersianCharacters(line).trim();
              if (clean) {
                livePreviewText = livePreviewText ? `${livePreviewText} ${clean}` : clean;
                if (livePreviewText.length > 260) {
                  livePreviewText = '… ' + livePreviewText.slice(-240);
                }
                emit('RUNNING_WHISPER', baseP + weightP * 0.6, `${chunkPrefix}استخراج کلمات...`, livePreviewText);
              }
            }
          });

          try {
            return await execWithRuntime(runtime);
          } catch (chunkErr) {
            if (runtime.useGpu && !signal.aborted && chunkErr.name !== 'AbortError') {
              // Bulletproof automatic fallback to bundled CPU OpenBLAS if CUDA encounters VRAM/driver error
              runtime = {
                useGpu: false,
                exePath: this.paths.whisperCliPath,
                binDir: this.paths.binDir,
                deviceIndex: 0,
                gpuName: null,
                engineLabel: 'CPU OpenBLAS (پشتیبان خودکار)'
              };
              activeEngineLabel = runtime.engineLabel;
              activeEngineIsGpu = false;
              emit('RUNNING_WHISPER', baseP, `${chunkPrefix}ادامه خودکار با موتور CPU OpenBLAS...`, livePreviewText);
              return await execWithRuntime(runtime);
            }
            throw chunkErr;
          }
        };

        emit(
          'RUNNING_WHISPER',
          chunkBase,
          runtime.useGpu
            ? `${chunkPrefix}تشخیص گفتار توربو با NVIDIA CUDA...`
            : `${chunkPrefix}در حال تشخیص گفتار و زمان‌بندی کلمات...`,
          livePreviewText
        );

        const segs = await runWavRange(chunk.startSample, chunk.endSample, `${i}`, chunkBase, chunkWeight);

        // Safety net: if ultra-fast Persian speech EVER approaches whisper-cli's 220-token ceiling,
        // automatically split just this chunk in half at its quietest midpoint pause and re-transcribe!
        if (!signal.aborted && chunkLen > 6.5 * 16000 && isLikelyTokenTruncated(segs)) {
          const midSample = findBestMidpointSplit(samples16k, chunk.startSample, chunk.endSample);
          emit('RUNNING_WHISPER', chunkBase + chunkWeight * 0.5, `${chunkPrefix}تکمیل دقیق کلمات سریع...`, livePreviewText);
          const leftSegs = await runWavRange(chunk.startSample, midSample, `${i}_a`, chunkBase, chunkWeight * 0.5);
          const rightSegs = await runWavRange(midSample, chunk.endSample, `${i}_b`, chunkBase + chunkWeight * 0.5, chunkWeight * 0.5);
          const leftOffsetMs = Math.round((chunk.startSample * 1000) / 16000);
          const rightOffsetMs = Math.round((midSample * 1000) / 16000);
          allAlignedWords.push(...alignWhisperJsonSegments(leftSegs, leftOffsetMs));
          allAlignedWords.push(...alignWhisperJsonSegments(rightSegs, rightOffsetMs));
        } else {
          const chunkWords = alignWhisperJsonSegments(segs, chunk.offsetMs);
          allAlignedWords.push(...chunkWords);
        }
        processedSamples += chunkLen;
        emit('RUNNING_WHISPER', chunkBase + chunkWeight, `${chunkPrefix}تکمیل شد`, livePreviewText);
      }

      if (signal.aborted) throw Object.assign(new Error('عملیات لغو شد'), { name: 'AbortError' });

      emit('POST_PROCESSING', 0.94, 'همگام‌سازی ۱۰ میلی‌ثانیه‌ای کلمات با موج صدای گوینده...', livePreviewText);

      const pauseSplit = Number(options.pauseSplitThresholdMs || 520);
      const energySynced = refineWordTimingsWithAudioEnergy(allAlignedWords, samples16k, pauseSplit);
      const vocabApplied = applyVocabularyReplacements(energySynced, vocab.replacements);

      const finalWords = (whisperLang === 'en' || options.translateToEnglish)
        ? vocabApplied
        : processWords(vocabApplied, {
            removeFillers: options.removeFillers !== false,
            writingStyle: options.writingStyle || 'COLLOQUIAL'
          });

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
        options: { ...options },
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

  _runWhisperChunk({
    exePath,
    binDir,
    useGpu = false,
    deviceIndex = 0,
    modelPath,
    dtwPreset,
    wavPath,
    outBase,
    threads,
    whisperLang,
    translateToEnglish,
    highAccuracyMode,
    useDtwWordSync,
    initialPrompt,
    signal,
    onChunkPercent,
    onLiveSegmentLine
  }) {
    return new Promise((resolve, reject) => {
      const args = [
        '-m', modelPath,
        '-f', wavPath,
        '-t', String(threads),
        '-l', whisperLang,
        '-mc', '0',
        '-nf',
        '-tp', '0.0',
        '-tpi', '0.0',
        '-et', '2.8',
        '-lpt', '-2.0',
        '-nth', '0.85',
        '-wt', '0.01',
        '-sns',
        '-pp',
        '-ojf',
        '-of', outBase
      ];

      if (useGpu) {
        args.push('-dev', String(deviceIndex || 0));
      } else {
        args.push('-ng');
      }

      if (translateToEnglish) {
        args.push('-tr');
      }

      if (highAccuracyMode) {
        args.push('-bo', '1', '-bs', '2');
      } else {
        args.push('-bo', '1', '-bs', '1');
      }

      if (useDtwWordSync && dtwPreset) {
        args.push('-nfa', '-dtw', dtwPreset);
      } else {
        args.push('-fa');
      }

      if (initialPrompt) {
        args.push('--prompt', initialPrompt);
      }

      const targetExe = exePath || this.paths.whisperCliPath;
      const targetCwd = binDir || this.paths.binDir;
      const proc = spawn(targetExe, args, {
        cwd: targetCwd,
        windowsHide: true
      });
      this.activeChild = proc;

      let stderr = '';
      let settled = false;

      const finish = (err, segs) => {
        if (settled) return;
        settled = true;
        if (this.activeChild === proc) this.activeChild = null;
        if (signal && onAbort) signal.removeEventListener('abort', onAbort);
        if (err) reject(err);
        else resolve(segs);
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
        const text = chunk.toString('utf8');
        for (const line of text.split(/\r?\n/)) {
          // Format: [00:00:00.000 --> 00:00:02.500]   متن تشخیص داده‌شده
          const m = line.match(/\]\s+(.+)$/);
          if (m && m[1]) onLiveSegmentLine(m[1]);
        }
      });

      proc.stderr.on('data', (chunk) => {
        const text = chunk.toString('utf8');
        stderr += text;
        const m = text.match(/progress\s*=\s*(\d+)%/i);
        if (m) onChunkPercent(Math.max(0, Math.min(100, Number(m[1]))));
      });

      proc.on('error', (err) => finish(err));
      proc.on('close', (code) => {
        const jsonPath = `${outBase}.json`;
        if (code === 0 && fs.existsSync(jsonPath)) {
          try {
            const parsed = JSON.parse(fs.readFileSync(jsonPath, 'utf8'));
            return finish(null, Array.isArray(parsed.transcription) ? parsed.transcription : []);
          } catch (e) {
            return finish(new Error(`خطا در خواندن خروجی JSON موتور گفتار: ${e.message}`));
          }
        }
        finish(new Error(stderr.slice(-600) || `whisper-cli با کد ${code} متوقف شد.`));
      });
    });
  }
}

module.exports = { WhisperEngine };
