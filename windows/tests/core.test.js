'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('fs');
const path = require('path');
const os = require('os');
const zlib = require('zlib');

const constants = require('../src/shared/constants');
const nlp = require('../src/shared/persianNlp');
const formats = require('../src/shared/srtVttAss');
const sync = require('../src/shared/syncRefiner');
const { getAppPaths } = require('../src/main/paths');
const { FfmpegTools } = require('../src/main/ffmpegTools');
const { StudioStore } = require('../src/main/store');
const { ModelManager } = require('../src/main/modelManager');
const { GpuTurboManager, CUDA_ENGINE_VARIANTS, ESSENTIAL_CUDA_ENTRY_RE } = require('../src/main/gpuTurboManager');
const { WhisperEngine } = require('../src/main/whisperEngine');

// Minimal valid RGBA PNG generator (zero external dependencies) for streaming FFmpeg export test
function createSolidRgbaPng(width, height, r, g, b, a) {
  function crc32(buf) {
    let c = 0xffffffff;
    for (let i = 0; i < buf.length; i++) {
      c ^= buf[i];
      for (let k = 0; k < 8; k++) c = (c >>> 1) ^ (0xedb88320 & -(c & 1));
    }
    return (c ^ 0xffffffff) >>> 0;
  }
  function chunk(type, data) {
    const len = Buffer.alloc(4);
    len.writeUInt32BE(data.length, 0);
    const t = Buffer.from(type, 'ascii');
    const crcBuf = Buffer.alloc(4);
    crcBuf.writeUInt32BE(crc32(Buffer.concat([t, data])), 0);
    return Buffer.concat([len, t, data, crcBuf]);
  }
  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(width, 0);
  ihdr.writeUInt32BE(height, 4);
  ihdr[8] = 8; // bit depth
  ihdr[9] = 6; // RGBA
  const stride = width * 4 + 1;
  const raw = Buffer.alloc(stride * height);
  for (let y = 0; y < height; y++) {
    const rowOff = y * stride;
    raw[rowOff] = 0;
    for (let x = 0; x < width; x++) {
      const p = rowOff + 1 + x * 4;
      raw[p] = r; raw[p + 1] = g; raw[p + 2] = b; raw[p + 3] = a;
    }
  }
  const idat = zlib.deflateSync(raw);
  return Buffer.concat([
    Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]),
    chunk('IHDR', ihdr),
    chunk('IDAT', idat),
    chunk('IEND', Buffer.alloc(0))
  ]);
}

test('Catalog: 18 presets, 6 viral packs, 19 bundled Persian TTF fonts, 8 aspect ratios, 5 export modes', () => {
  assert.equal(constants.SUBTITLE_STYLE_PRESETS.length, 18);
  assert.equal(constants.VIRAL_STYLE_PACKS.length, 6);
  assert.equal(constants.PERSIAN_FONTS.length, 19);
  assert.equal(constants.ASPECT_RATIOS.length, 8);
  assert.equal(constants.EXPORT_MODES.length, 5);

  const fontsDir = path.resolve(__dirname, '..', 'resources', 'fonts');
  for (const f of constants.PERSIAN_FONTS) {
    const fp = path.join(fontsDir, f.fileName);
    assert.ok(fs.existsSync(fp) && fs.statSync(fp).size > 8000, `Missing Persian font: ${f.fileName}`);
  }

  for (const pr of constants.SUBTITLE_STYLE_PRESETS) {
    const cfg = constants.defaultStyleForPreset(pr.id);
    assert.equal(cfg.preset, pr.id);
    assert.ok(cfg.fontSizeSp >= 20);
  }
});

test('Aspect Ratios & Safe 4K Overlay Dimension Cap', () => {
  assert.deepEqual(constants.computeOutputDimensions(1920, 1080, 'REELS_9_16', 'FULL_HD_1080P'), { width: 1080, height: 1920 });
  assert.deepEqual(constants.computeOutputDimensions(1920, 1080, 'POST_4_5', 'FULL_HD_1080P'), { width: 1080, height: 1350 });
  assert.deepEqual(constants.computeOutputDimensions(1920, 1080, 'PORTRAIT_3_4', 'FULL_HD_1080P'), { width: 1080, height: 1440 });
  assert.deepEqual(constants.computeOutputDimensions(1920, 1080, 'SQUARE_1_1', 'FULL_HD_1080P'), { width: 1080, height: 1080 });
  assert.deepEqual(constants.computeOutputDimensions(1080, 1920, 'CLASSIC_4_3', 'FULL_HD_1080P'), { width: 1440, height: 1080 });
  assert.deepEqual(constants.computeOutputDimensions(1080, 1920, 'YOUTUBE_16_9', 'FULL_HD_1080P'), { width: 1920, height: 1080 });
  assert.deepEqual(constants.computeOutputDimensions(1080, 1920, 'CINEMA_21_9', 'FULL_HD_1080P'), { width: 2520, height: 1080 });
  assert.deepEqual(constants.computeOutputDimensions(1080, 1920, 'REELS_9_16', 'UHD_4K'), { width: 2160, height: 3840 });

  assert.deepEqual(constants.computeSafeOverlayDimensions(2160, 3840), { width: 1080, height: 1920 });
  assert.deepEqual(constants.computeSafeOverlayDimensions(1080, 1920), { width: 1080, height: 1920 });
});

test('Persian NLP: normalization, fillers, formal conversion, cue rebuild, emojis, custom vocab', () => {
  assert.equal(nlp.normalizePersianCharacters('سلام بچه‌هاي كشور'), 'سلام بچه‌های کشور');
  assert.equal(nlp.isFillerWord('امممم'), true);
  assert.equal(nlp.isFillerWord('اِاِ'), true);
  assert.equal(nlp.isFillerWord('امروز'), false);
  assert.equal(nlp.applyWritingStyleToWord('میخوام', 'FORMAL'), 'می‌خواهم');
  assert.equal(nlp.applyWritingStyleToWord('Instagram', 'FORMAL'), 'Instagram');

  assert.equal(nlp.emojiForWord('پول'), '💰');
  assert.equal(nlp.emojiForWord('خفن!'), '🔥');

  const cue = {
    id: 'c1',
    startMs: 1000,
    endMs: 2600,
    words: [
      { id: 'w1', text: 'امروز', startMs: 1000, endMs: 1400, emphasisColor: null, emphasisScale: 1 },
      { id: 'w2', text: 'ده', startMs: 1400, endMs: 1800, emphasisColor: '#FF3B5C', emphasisScale: 1.25 },
      { id: 'w3', text: 'ترفند', startMs: 1800, endMs: 2200, emphasisColor: null, emphasisScale: 1 },
      { id: 'w4', text: 'ببین', startMs: 2200, endMs: 2600, emphasisColor: null, emphasisScale: 1 }
    ]
  };
  const sameCount = nlp.rebuildCueWordsFromText(cue, 'امروز سه ترفند ببین');
  assert.equal(sameCount.words.length, 4);
  assert.equal(sameCount.words[1].text, 'سه');
  assert.equal(sameCount.words[1].emphasisColor, '#FF3B5C');
  assert.equal(sameCount.words[1].startMs, 1400);

  const added = nlp.rebuildCueWordsFromText(cue, 'سلام امروز سه ترفند ببین');
  assert.equal(added.words.length, 5);
  assert.equal(added.startMs, 1000);
  assert.equal(added.endMs, 2600);
});

test('Subtitle Formats: SRT, WebVTT, Styled ASS, Word-JSON, and Bilingual SRT/VTT Parser', () => {
  const cues = [
    {
      id: 'c1',
      startMs: 1500,
      endMs: 4000,
      secondaryText: 'Hello everyone',
      words: [
        { id: 'w1', text: 'سلام', startMs: 1500, endMs: 2500 },
        { id: 'w2', text: 'بچه‌ها', startMs: 2500, endMs: 4000 }
      ]
    }
  ];
  const srt = formats.toSrt(cues);
  assert.ok(srt.includes('00:00:01,500 --> 00:00:04,000'));
  assert.ok(srt.includes('سلام بچه‌ها\nHello everyone'));

  const vtt = formats.toWebVtt(cues);
  assert.ok(vtt.startsWith('WEBVTT'));

  const ass = formats.toAss(cues, constants.defaultStyleForPreset('INSTAGRAM'), 1080, 1920);
  assert.ok(ass.includes('[V4+ Styles]'));
  assert.ok(ass.includes('\\kf'));

  const parsed = formats.parseSrtOrVtt(srt);
  assert.equal(parsed.length, 1);
  assert.equal(parsed[0].startMs, 1500);
  assert.equal(parsed[0].secondaryText, 'Hello everyone');
  assert.equal(parsed[0].words.length, 2);
});

test('Audio Splitter, Truncation Guard, Whisper Token Aligner & 10ms Vocal-Energy Sync Refiner', () => {
  const sr = 16000;
  const samples = new Float32Array(120 * sr);
  for (let i = 0; i < samples.length; i++) {
    const sec = i / sr;
    const mod11 = sec % 11;
    const inPause = sec > 8 && (mod11 < 0.15 || mod11 > 10.85);
    samples[i] = inPause ? 0 : 0.25 * Math.sin((2 * Math.PI * 300 * i) / sr);
  }

  // Persian chunks must stay <= 13.2s to never hit whisper-cli.exe's 220-token ceiling
  const faChunks = sync.splitAudioOnNaturalPauses(samples, { language: 'fa' });
  assert.ok(faChunks.length >= 9 && faChunks.length <= 14, `Unexpected Persian chunk count: ${faChunks.length}`);
  assert.equal(faChunks[0].offsetMs, 0);
  for (const c of faChunks) {
    const durMs = ((c.endSample - c.startSample) * 1000) / sr;
    assert.ok(durMs <= 13200, `Persian chunk exceeded 13.2s safe ceiling: ${durMs}ms`);
  }
  const lastEndMs = faChunks[faChunks.length - 1].endSample * 1000 / sr;
  assert.ok(lastEndMs >= 119500, `Last Persian chunk must reach 120s end, got ${lastEndMs}ms`);

  // English keeps longer efficient chunks (16..25s)
  const enChunks = sync.splitAudioOnNaturalPauses(samples, { language: 'en' });
  assert.ok(enChunks.length >= 5 && enChunks.length <= 8, `Unexpected English chunk count: ${enChunks.length}`);

  // Truncation detector flags 215-token cutoffs and accepts clean EOT segments
  const truncatedTokens = Array.from({ length: 215 }, () => ({ text: 'ت' }));
  assert.equal(sync.isLikelyTokenTruncated([{ tokens: truncatedTokens }]), true);
  const cleanTokens = [...Array.from({ length: 140 }, () => ({ text: 'ت' })), { text: '[_EOT_]' }];
  assert.equal(sync.isLikelyTokenTruncated([{ tokens: cleanTokens }]), false);

  // Midpoint pause split lands cleanly inside the quiet center pause
  const midTest = new Float32Array(10 * sr);
  for (let i = 0; i < midTest.length; i++) {
    const sec = i / sr;
    midTest[i] = (sec >= 4.7 && sec <= 5.1) ? 0 : 0.25 * Math.sin((2 * Math.PI * 300 * i) / sr);
  }
  const splitSample = sync.findBestMidpointSplit(midTest, 0, midTest.length);
  const splitSec = splitSample / sr;
  assert.ok(splitSec >= 4.65 && splitSec <= 5.15, `Expected midpoint pause split near 4.9s, got ${splitSec.toFixed(2)}s`);

  // Collapsed token timestamps redistribute smoothly
  const aligned = sync.alignWhisperJsonSegments([
    {
      offsets: { from: 1000, to: 3000 },
      text: ' بچه‌ها امروز خیلی خوبه',
      tokens: [
        { text: ' بچه‌ها', offsets: { from: 1000, to: 1000 }, t_dtw: -1, p: 0.9 },
        { text: ' امروز', offsets: { from: 1000, to: 1000 }, t_dtw: -1, p: 0.9 },
        { text: ' خیلی', offsets: { from: 1000, to: 1000 }, t_dtw: -1, p: 0.9 },
        { text: ' خوبه', offsets: { from: 1000, to: 1000 }, t_dtw: -1, p: 0.9 }
      ]
    }
  ], 0);
  assert.equal(aligned.length, 4);
  assert.ok(aligned[1].startMs > aligned[0].startMs + 100);
  assert.ok(aligned[3].startMs > aligned[2].startMs + 100);

  // 10ms RMS energy refiner snaps loose boundaries onto real speech [500ms..1800ms]
  const speech3s = new Float32Array(3 * sr);
  for (let i = 0; i < speech3s.length; i++) {
    const ms = (i * 1000) / sr;
    speech3s[i] = ms >= 500 && ms <= 1800 ? 0.35 * Math.sin((2 * Math.PI * 320 * i) / sr) : 0.0004;
  }
  const refined = sync.refineWordTimingsWithAudioEnergy(
    [
      { id: '1', text: 'سلام', startMs: 100, endMs: 1200 },
      { id: '2', text: 'بچه‌ها', startMs: 1200, endMs: 2300 }
    ],
    speech3s,
    520
  );
  assert.ok(refined[0].startMs >= 420 && refined[0].startMs <= 540, `Expected start ~470ms, got ${refined[0].startMs}`);
  assert.ok(refined[1].endMs >= 1760 && refined[1].endMs <= 1920, `Expected end ~1840ms, got ${refined[1].endMs}`);
});

test('REAL End-to-End FFmpeg Integration: Probe, Extract PCM, Burned MP4, Transparent Alpha MOV, WebM Alpha & Green Screen', async () => {
  const appPaths = getAppPaths(null);
  const ffmpeg = new FfmpegTools(appPaths);
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'zirnevis_e2e_'));

  try {
    assert.ok(fs.existsSync(appPaths.ffmpegPath), 'ffmpeg.exe missing');
    assert.ok(fs.existsSync(appPaths.ffprobePath), 'ffprobe.exe missing');
    assert.ok(fs.existsSync(appPaths.whisperCliPath), 'whisper-cli.exe missing');

    const hw = await ffmpeg.detectBestH264Encoder();
    assert.ok(hw && hw.id, 'Hardware encoder probe failed');

    // Generate a real 1.5s 720x1280 test MP4 with 440Hz sine audio
    const sampleMp4 = path.join(tmpDir, 'input_sample.mp4');
    await ffmpeg._runProcess(appPaths.ffmpegPath, [
      '-hide_banner', '-loglevel', 'error', '-y',
      '-f', 'lavfi', '-i', 'testsrc2=size=720x1280:rate=30:duration=1.5',
      '-f', 'lavfi', '-i', 'sine=frequency=440:duration=1.5',
      '-c:v', 'libx264', '-preset', 'ultrafast', '-pix_fmt', 'yuv420p',
      '-c:a', 'aac', '-shortest', sampleMp4
    ]);

    const probed = await ffmpeg.probeMedia(sampleMp4);
    assert.equal(probed.width, 720);
    assert.equal(probed.height, 1280);
    assert.equal(probed.hasVideo, true);
    assert.equal(probed.hasAudio, true);

    const pcm = await ffmpeg.extract16kMonoFloat32(sampleMp4, { enableDenoiser: false });
    assert.ok(pcm.length > 20000, `Expected >20000 PCM samples, got ${pcm.length}`);

    const testProj = {
      id: 'e2e_1',
      title: 'Test Clip',
      videoPath: sampleMp4,
      durationMs: 1500,
      videoWidth: 720,
      videoHeight: 1280,
      fps: 30,
      isAudioOnly: false,
      aspectRatio: 'SQUARE_1_1',
      frameFitMode: 'BLUR_BG',
      blurBgRadius: 18,
      videoZoom: 1.15,
      mirrorVideoHorizontally: true,
      trimStartMs: 0,
      trimEndMs: 0,
      cues: [],
      styleConfig: constants.defaultStyleForPreset('INSTAGRAM')
    };

    // 1. Test Burned MP4 with Blur BG + 1:1 Reframing + Zoom + Mirror!
    const burnedOut = path.join(tmpDir, 'burned.mp4');
    const sess1 = await ffmpeg.createStreamingExportSession({
      project: testProj,
      qualityId: 'HD_720P',
      exportMode: 'BURNED_VIDEO',
      fpsChoice: '30',
      bitrateQuality: 'SMALL',
      outputPath: burnedOut,
      useHardwareEncoding: true
    });
    const overlayPng = createSolidRgbaPng(sess1.meta.ovW, sess1.meta.ovH, 255, 212, 59, 180);
    await sess1.pushFrame(overlayPng, sess1.meta.totalFrames);
    const res1 = await sess1.finish();
    assert.ok(res1.sizeBytes > 5000);
    const probeBurned = await ffmpeg.probeMedia(burnedOut);
    assert.equal(probeBurned.width, 720);
    assert.equal(probeBurned.height, 720);

    // 2. Test Transparent Alpha MOV (ProRes 4444 yuva444p10le) — Desktop Exclusive!
    const alphaMovOut = path.join(tmpDir, 'alpha.mov');
    const sess2 = await ffmpeg.createStreamingExportSession({
      project: { ...testProj, aspectRatio: 'REELS_9_16', isAudioOnly: true },
      qualityId: 'HD_720P',
      exportMode: 'ALPHA_MOV',
      fpsChoice: '30',
      bitrateQuality: 'BALANCED',
      outputPath: alphaMovOut
    });
    const transPng = createSolidRgbaPng(sess2.meta.ovW, sess2.meta.ovH, 255, 87, 51, 128);
    await sess2.pushFrame(transPng, sess2.meta.totalFrames);
    const res2 = await sess2.finish();
    assert.ok(res2.sizeBytes > 10000);
    const { stdout: movProbeJson } = await ffmpeg._runProcess(appPaths.ffprobePath, ['-v', 'quiet', '-print_format', 'json', '-show_streams', alphaMovOut]);
    assert.ok(/yuva444p(10|12)le/.test(movProbeJson), `Expected ProRes 4444 Alpha pixel format yuva444p10le/12le, got: ${movProbeJson.slice(0, 600)}`);

    // 2b. Test Transparent Alpha WebM (VP9 alpha_mode=1) — Desktop Exclusive!
    const alphaWebmOut = path.join(tmpDir, 'alpha.webm');
    const sess2b = await ffmpeg.createStreamingExportSession({
      project: { ...testProj, aspectRatio: 'REELS_9_16', isAudioOnly: true },
      qualityId: 'HD_720P',
      exportMode: 'ALPHA_WEBM',
      fpsChoice: '30',
      bitrateQuality: 'BALANCED',
      outputPath: alphaWebmOut
    });
    await sess2b.pushFrame(transPng, sess2b.meta.totalFrames);
    const res2b = await sess2b.finish();
    assert.ok(res2b.sizeBytes > 3000);
    const { stdout: webmProbeJson } = await ffmpeg._runProcess(appPaths.ffprobePath, ['-v', 'quiet', '-print_format', 'json', '-show_streams', alphaWebmOut]);
    assert.ok(webmProbeJson.includes('alpha_mode'), `Expected WebM VP9 alpha_mode tag, got: ${webmProbeJson.slice(0, 400)}`);

    // 3. Test Green Screen MP4!
    const greenOut = path.join(tmpDir, 'green.mp4');
    const sess3 = await ffmpeg.createStreamingExportSession({
      project: { ...testProj, aspectRatio: 'YOUTUBE_16_9', isAudioOnly: true },
      qualityId: 'HD_720P',
      exportMode: 'GREEN_SCREEN',
      fpsChoice: '30',
      bitrateQuality: 'SMALL',
      outputPath: greenOut
    });
    const greenPng = createSolidRgbaPng(sess3.meta.ovW, sess3.meta.ovH, 0, 255, 0, 255);
    await sess3.pushFrame(greenPng, sess3.meta.totalFrames);
    const res3 = await sess3.finish();
    assert.ok(res3.sizeBytes > 5000);
  } finally {
    try { fs.rmSync(tmpDir, { recursive: true, force: true }); } catch {}
  }
});

test('REAL End-to-End Whisper.cpp OpenBLAS Inference with 574MB Persian Model', async () => {
  const appPaths = getAppPaths(null);
  const store = new StudioStore(appPaths);
  const modelMgr = new ModelManager(appPaths, store);
  const ffmpeg = new FfmpegTools(appPaths);
  const engine = new WhisperEngine(appPaths, ffmpeg, modelMgr, store);

  const active = modelMgr.resolveActiveModel();
  assert.ok(active && fs.existsSync(active.filePath), 'Expected 574MB Persian model to be auto-detected from workspace!');

  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'zirnevis_whisper_'));
  try {
    const sampleAudio = path.join(tmpDir, 'short_voice.m4a');
    await ffmpeg._runProcess(appPaths.ffmpegPath, [
      '-hide_banner', '-loglevel', 'error', '-y',
      '-f', 'lavfi', '-i', 'sine=frequency=280:duration=1.2',
      '-c:a', 'aac', sampleAudio
    ]);

    const stages = [];
    const proj = await engine.transcribeFile(
      sampleAudio,
      { ...constants.defaultTranscriptionOptions(), speechLanguage: 'PERSIAN' },
      (p) => stages.push(p.stage)
    );
    assert.ok(proj && proj.id, 'Expected valid transcribed ProjectData');
    assert.equal(proj.isAudioOnly, true);
    assert.ok(stages.includes('RUNNING_WHISPER'), 'Expected RUNNING_WHISPER stage to execute');
    assert.ok(Array.isArray(proj.waveformPeaks) && proj.waveformPeaks.length === 320);

    // Clean up test project from store so user starts fresh
    store.deleteProject(proj.id);
  } finally {
    try { fs.rmSync(tmpDir, { recursive: true, force: true }); } catch {}
  }
});

test('REAL Electron Desktop App Smoke Test: Bootstrap, 18 Presets, 19 Persian Fonts, 8 Aspect Ratios, Zero Console Errors', async () => {
  const { spawn } = require('child_process');
  const electronExe = path.resolve(__dirname, '..', 'node_modules', 'electron', 'dist', 'electron.exe');
  const appRoot = path.resolve(__dirname, '..');
  assert.ok(fs.existsSync(electronExe), 'electron.exe missing');

  const result = await new Promise((resolve, reject) => {
    const cleanEnv = { ...process.env, ZIRNEVIS_SMOKE_TEST: '1' };
    delete cleanEnv.ELECTRON_RUN_AS_NODE;
    const proc = spawn(electronExe, [appRoot], {
      env: cleanEnv,
      windowsHide: true
    });
    let out = '';
    let err = '';
    const timer = setTimeout(() => {
      try { proc.kill('SIGKILL'); } catch {}
      reject(new Error('Electron smoke test timed out'));
    }, 25000);
    proc.stdout.on('data', (d) => { out += d.toString('utf8'); });
    proc.stderr.on('data', (d) => { err += d.toString('utf8'); });
    proc.on('close', (code) => {
      clearTimeout(timer);
      resolve({ code, out, err });
    });
  });

  const line = result.out.split(/\r?\n/).find((l) => l.startsWith('SMOKE_RESULT='));
  assert.ok(line, `Expected SMOKE_RESULT line from Electron, code=${result.code}, out=${result.out}, err=${result.err}`);
  const parsed = JSON.parse(line.replace('SMOKE_RESULT=', ''));
  assert.equal(result.code, 0, `Electron smoke failed: ${JSON.stringify(parsed)}`);
  assert.equal(parsed.presetsCount, 18);
  assert.equal(parsed.fontsCount, 19);
  assert.equal(parsed.ratiosCount, 8);
  assert.equal(parsed.allThreeInOneRow, true, `Home launcher buttons must be aligned on 1 row: ${JSON.stringify(parsed)}`);
  assert.equal(parsed.hasGpuTurboBtn, true, 'GPU Turbo button/modal missing');
  assert.equal(parsed.hintCompact, true, 'Editor 9:16 hint text should be compact');
  assert.ok(parsed.loadedFonts >= 19, `Expected >=19 loaded Persian fonts, got ${parsed.loadedFonts}`);
  assert.equal(parsed.errors.length, 0, `Renderer console errors: ${JSON.stringify(parsed.errors)}`);
});

test('NVIDIA CUDA GPU Turbo Manager: Hardware Probe, Essential Allowlist & Automatic CUDA-to-CPU Fallback', async () => {
  const appPaths = getAppPaths(null);
  const store = new StudioStore(appPaths);
  const ffmpeg = new FfmpegTools(appPaths);
  const modelMgr = new ModelManager(appPaths, store);
  const gpuMgr = new GpuTurboManager(appPaths, ffmpeg, store);

  // 1. Official CUDA variants catalog sanity
  assert.equal(CUDA_ENGINE_VARIANTS.length, 2);
  assert.ok(CUDA_ENGINE_VARIANTS.some((v) => v.id === 'cuda124' && v.downloadUrls[0].includes('ggml-org/whisper.cpp')));
  assert.ok(CUDA_ENGINE_VARIANTS.some((v) => v.id === 'cuda118' && v.downloadUrls[0].includes('ggml-org/whisper.cpp')));

  // 2. Selective ZIP entry allowlist accepts CUDA runtime + Whisper, skips test/unused binaries
  for (const okName of ['whisper-cli.exe', 'whisper.dll', 'ggml.dll', 'ggml-base.dll', 'ggml-cuda.dll', 'ggml-cpu-alderlake.dll', 'cublas64_12.dll', 'cublasLt64_12.dll', 'cudart64_12.dll', 'nvrtc64_120_0.dll']) {
    assert.ok(ESSENTIAL_CUDA_ENTRY_RE.test(okName), `Expected allowlist to accept ${okName}`);
  }
  for (const skipName of ['test-vad.exe', 'wchess.exe', 'llama.dll', 'SDL2.dll', 'parakeet-cli.exe']) {
    assert.equal(ESSENTIAL_CUDA_ENTRY_RE.test(skipName), false, `Expected allowlist to skip ${skipName}`);
  }

  // 3. Hardware status + runtime fallback cleanly returns CPU OpenBLAS when CUDA not installed
  const status = await gpuMgr.getStatus(true);
  assert.equal(typeof status.hasNvidia, 'boolean');
  assert.equal(status.installed, false);
  const rt = await gpuMgr.resolveWhisperRuntime({ useWhisperGpu: true });
  assert.equal(rt.useGpu, false);
  assert.equal(rt.exePath, appPaths.whisperCliPath);

  // 4. REAL Bulletproof CUDA->CPU Auto-Fallback inside WhisperEngine!
  const fakeFailingGpuMgr = {
    resolveWhisperRuntime: async () => ({
      useGpu: true,
      exePath: path.join(os.tmpdir(), 'nonexistent_cuda_whisper_cli.exe'),
      binDir: os.tmpdir(),
      deviceIndex: 0,
      gpuName: 'Mock NVIDIA RTX',
      engineLabel: 'NVIDIA CUDA (Mock NVIDIA RTX)'
    })
  };
  const engine = new WhisperEngine(appPaths, ffmpeg, modelMgr, store, fakeFailingGpuMgr);
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'zirnevis_gpu_fb_'));
  try {
    const sampleAudio = path.join(tmpDir, 'fallback_test.m4a');
    await ffmpeg._runProcess(appPaths.ffmpegPath, [
      '-hide_banner', '-loglevel', 'error', '-y',
      '-f', 'lavfi', '-i', 'sine=frequency=320:duration=1.0',
      '-c:a', 'aac', sampleAudio
    ]);
    const progressEvents = [];
    const proj = await engine.transcribeFile(
      sampleAudio,
      { ...constants.defaultTranscriptionOptions(), speechLanguage: 'PERSIAN', useWhisperGpu: true },
      (p) => progressEvents.push(p)
    );
    assert.ok(proj && proj.id, 'Expected automatic CPU fallback to produce a valid project');
    assert.ok(progressEvents.some((p) => String(p.engineLabel || '').includes('پشتیبان خودکار')), 'Expected engineLabel to indicate automatic CPU fallback');
    store.deleteProject(proj.id);
  } finally {
    try { fs.rmSync(tmpDir, { recursive: true, force: true }); } catch {}
  }
});
