'use strict';

const fs = require('fs');
const path = require('path');
const { Readable } = require('stream');
const { app, BrowserWindow, ipcMain, dialog, protocol, shell } = require('electron');

const { getAppPaths } = require('./paths');
const { StudioStore } = require('./store');
const { ModelManager } = require('./modelManager');
const { FfmpegTools } = require('./ffmpegTools');
const { GpuTurboManager } = require('./gpuTurboManager');
const { WhisperEngine } = require('./whisperEngine');
const { BatchQueueManager } = require('./batchQueue');
const constants = require('../shared/constants');
const {
  genId,
  clipAndShiftCuesForTrim,
  normalizePersianCharacters
} = require('../shared/persianNlp');
const {
  toSrt,
  toWebVtt,
  toAss,
  toPlainText,
  toWordJson,
  parseSrtOrVtt
} = require('../shared/srtVttAss');

// Register custom local media & font protocol with full streaming + Range seeking support!
protocol.registerSchemesAsPrivileged([
  {
    scheme: 'zirnevis-media',
    privileges: {
      standard: true,
      secure: true,
      supportFetchAPI: true,
      stream: true,
      corsEnabled: true
    }
  }
]);

let mainWindow = null;
let appPaths = null;
let store = null;
let modelManager = null;
let ffmpegTools = null;
let gpuTurboManager = null;
let whisperEngine = null;
let batchQueue = null;
let activeExportSession = null;

const MIME_BY_EXT = {
  '.mp4': 'video/mp4',
  '.m4v': 'video/mp4',
  '.mov': 'video/quicktime',
  '.webm': 'video/webm',
  '.mkv': 'video/x-matroska',
  '.avi': 'video/x-msvideo',
  '.m4a': 'audio/mp4',
  '.mp3': 'audio/mpeg',
  '.wav': 'audio/wav',
  '.ogg': 'audio/ogg',
  '.opus': 'audio/ogg',
  '.aac': 'audio/aac',
  '.flac': 'audio/flac',
  '.jpg': 'image/jpeg',
  '.jpeg': 'image/jpeg',
  '.png': 'image/png',
  '.webp': 'image/webp',
  '.ttf': 'font/ttf',
  '.otf': 'font/otf'
};

function sendToRenderer(channel, payload) {
  if (mainWindow && !mainWindow.isDestroyed()) {
    mainWindow.webContents.send(channel, payload);
  }
}

function registerMediaProtocol() {
  protocol.handle('zirnevis-media', async (request) => {
    try {
      const url = new URL(request.url);
      let filePath = null;

      if (url.hostname === 'font') {
        const fileName = path.basename(decodeURIComponent(url.pathname));
        filePath = path.join(appPaths.bundledFontsDir, fileName);
      } else if (url.hostname === 'userfont') {
        const fileName = path.basename(decodeURIComponent(url.pathname));
        filePath = path.join(appPaths.userFontsDir, fileName);
      } else if (url.hostname === 'asset') {
        const fileName = path.basename(decodeURIComponent(url.pathname));
        filePath = path.join(appPaths.resourceRoot, fileName);
      } else if (url.hostname === 'file') {
        const encoded = url.searchParams.get('p');
        if (encoded) {
          filePath = Buffer.from(encoded, 'base64url').toString('utf8');
        }
      }

      if (!filePath || !fs.existsSync(filePath)) {
        return new Response('Not found', { status: 404 });
      }

      const stat = fs.statSync(filePath);
      const total = stat.size;
      const ext = path.extname(filePath).toLowerCase();
      const contentType = MIME_BY_EXT[ext] || 'application/octet-stream';
      const rangeHeader = request.headers.get('range');

      if (rangeHeader) {
        const match = rangeHeader.match(/bytes=(\d*)-(\d*)/);
        if (match) {
          const start = match[1] ? parseInt(match[1], 10) : 0;
          const end = match[2] ? Math.min(total - 1, parseInt(match[2], 10)) : total - 1;
          if (start >= total || start > end) {
            return new Response(null, {
              status: 416,
              headers: { 'Content-Range': `bytes */${total}` }
            });
          }
          const chunkSize = end - start + 1;
          const stream = fs.createReadStream(filePath, { start, end });
          return new Response(Readable.toWeb(stream), {
            status: 206,
            headers: {
              'Content-Range': `bytes ${start}-${end}/${total}`,
              'Accept-Ranges': 'bytes',
              'Content-Length': String(chunkSize),
              'Content-Type': contentType
            }
          });
        }
      }

      const stream = fs.createReadStream(filePath);
      return new Response(Readable.toWeb(stream), {
        status: 200,
        headers: {
          'Accept-Ranges': 'bytes',
          'Content-Length': String(total),
          'Content-Type': contentType
        }
      });
    } catch (err) {
      return new Response(err.message || 'Media error', { status: 500 });
    }
  });
}

function createMainWindow() {
  mainWindow = new BrowserWindow({
    width: 1360,
    height: 860,
    minWidth: 1024,
    minHeight: 680,
    title: 'زیرنویس خودکار استودیو — Zirnevis Studio',
    icon: fs.existsSync(appPaths.iconPath) ? appPaths.iconPath : undefined,
    backgroundColor: '#07090F',
    autoHideMenuBar: true,
    show: false,
    webPreferences: {
      preload: path.join(__dirname, '..', 'preload', 'preload.js'),
      contextIsolation: true,
      nodeIntegration: false,
      webSecurity: true,
      spellcheck: false
    }
  });

  mainWindow.once('ready-to-show', () => {
    mainWindow.show();
  });

  mainWindow.loadFile(path.join(__dirname, '..', 'renderer', 'index.html'));

  if (process.env.ZIRNEVIS_SMOKE_TEST === '1') {
    const errors = [];
    mainWindow.webContents.on('console-message', (_, level, message) => {
      if (level >= 2) errors.push(message);
    });
    mainWindow.webContents.on('render-process-gone', (_, details) => {
      console.error('SMOKE_FAIL_CRASH', details);
      app.exit(1);
    });
    mainWindow.webContents.once('did-finish-load', async () => {
      await new Promise((r) => setTimeout(r, 2200));
      try {
        const res = await mainWindow.webContents.executeJavaScript(`(() => {
          const b1 = document.getElementById('btnPickVideo');
          const b2 = document.getElementById('btnPickAudio');
          const b3 = document.getElementById('btnPickBatch');
          const r1 = b1 ? b1.getBoundingClientRect() : null;
          const r2 = b2 ? b2.getBoundingClientRect() : null;
          const r3 = b3 ? b3.getBoundingClientRect() : null;
          const allThreeInOneRow = Boolean(
            r1 && r2 && r3 && r1.height > 20 &&
            Math.abs(r1.top - r2.top) <= 4 &&
            Math.abs(r1.top - r3.top) <= 4
          );
          const hintEl = document.getElementById('canvasHintBadge');
          const hintText = hintEl ? hintEl.textContent.trim() : '';
          return {
            title: document.title,
            hasHeroBtn: Boolean(b1),
            allThreeInOneRow,
            hasGpuTurboBtn: Boolean(document.getElementById('btnGpuTurbo') && document.getElementById('dlgGpuTurbo')),
            hintCompact: hintText.length > 0 && hintText.length <= 50,
            presetsCount: document.querySelectorAll('.preset-card').length,
            fontsCount: document.querySelectorAll('.font-tile').length,
            ratiosCount: document.querySelectorAll('.ratio-card').length,
            loadedFonts: document.fonts ? document.fonts.size : 0
          };
        })()`);
        console.log('SMOKE_RESULT=' + JSON.stringify({ ...res, errors }));
        app.exit(
          errors.length === 0 &&
          res.hasHeroBtn &&
          res.allThreeInOneRow &&
          res.hasGpuTurboBtn &&
          res.hintCompact &&
          res.presetsCount === 18 &&
          res.fontsCount === 19 &&
          res.ratiosCount === 8
            ? 0 : 1
        );
      } catch (e) {
        console.error('SMOKE_FAIL', e);
        app.exit(1);
      }
    });
  }

  mainWindow.on('closed', () => {
    mainWindow = null;
  });
}

function registerIpcHandlers() {
  // --- App Bootstrap & Info ---
  ipcMain.handle('app:bootstrap', async () => {
    const hwEncoder = await ffmpegTools.detectBestH264Encoder();
    const gpuTurbo = await gpuTurboManager.getStatus(false);
    return {
      version: app.getVersion(),
      platform: process.platform,
      arch: process.arch,
      hwEncoder,
      gpuTurbo,
      settings: store.getSettings(),
      projects: store.listProjects(),
      customStyles: store.listCustomStyles(),
      customFonts: store.listCustomFonts(),
      vocabulary: store.getVocabulary(),
      modelCatalog: modelManager.getCatalogStatus(),
      batchQueue: batchQueue.getState(),
      constants: {
        PERSIAN_FONTS: constants.PERSIAN_FONTS,
        SUBTITLE_STYLE_PRESETS: constants.SUBTITLE_STYLE_PRESETS,
        ENTRY_ANIMATIONS: constants.ENTRY_ANIMATIONS,
        ASPECT_RATIOS: constants.ASPECT_RATIOS,
        FRAME_FIT_MODES: constants.FRAME_FIT_MODES,
        EXPORT_QUALITIES: constants.EXPORT_QUALITIES,
        EXPORT_MODES: constants.EXPORT_MODES,
        WATERMARK_POSITIONS: constants.WATERMARK_POSITIONS,
        SPEECH_LANGUAGES: constants.SPEECH_LANGUAGES,
        VIRAL_STYLE_PACKS: constants.VIRAL_STYLE_PACKS.map((p) => ({
          id: p.id,
          emoji: p.emoji,
          title: p.title,
          subtitle: p.subtitle,
          accentColor: p.accentColor,
          config: p.buildConfig()
        })),
        PRESET_DEFAULTS: Object.fromEntries(
          constants.SUBTITLE_STYLE_PRESETS.map((p) => [p.id, constants.defaultStyleForPreset(p.id)])
        )
      }
    };
  });

  ipcMain.handle('app:updateSettings', (_, patch) => store.updateSettings(patch));
  ipcMain.handle('app:openExternal', (_, url) => {
    if (typeof url === 'string' && /^https?:\/\//i.test(url)) {
      shell.openExternal(url);
    }
  });
  ipcMain.handle('app:showInFolder', (_, targetPath) => {
    if (targetPath && fs.existsSync(targetPath)) {
      shell.showItemInFolder(targetPath);
    }
  });
  ipcMain.handle('app:openPath', (_, targetPath) => {
    if (targetPath && fs.existsSync(targetPath)) {
      shell.openPath(targetPath);
    }
  });

  // --- Native File Dialogs ---
  ipcMain.handle('dialog:pickMedia', async (_, { multi = false, audioOnly = false } = {}) => {
    const filters = audioOnly
      ? [
          { name: 'فایل‌های صوتی (M4A, MP3, WAV, OGG, OPUS, FLAC)', extensions: ['m4a', 'mp3', 'wav', 'ogg', 'opus', 'aac', 'flac', 'amr', 'wma'] },
          { name: 'همه فایل‌ها', extensions: ['*'] }
        ]
      : [
          { name: 'ویدیو و صدا', extensions: ['mp4', 'mov', 'mkv', 'webm', 'avi', 'm4v', 'wmv', 'flv', 'ts', 'mts', 'm4a', 'mp3', 'wav', 'ogg', 'opus', 'aac', 'flac'] },
          { name: 'همه فایل‌ها', extensions: ['*'] }
        ];
    const props = ['openFile'];
    if (multi) props.push('multiSelections');
    const res = await dialog.showOpenDialog(mainWindow, {
      title: audioOnly ? 'انتخاب فایل صوتی یا ویس' : 'انتخاب ویدیو یا فایل صوتی',
      properties: props,
      filters
    });
    if (res.canceled || !res.filePaths.length) return [];
    return res.filePaths;
  });

  ipcMain.handle('dialog:pickSubtitle', async () => {
    const res = await dialog.showOpenDialog(mainWindow, {
      title: 'انتخاب فایل زیرنویس (.srt / .vtt)',
      properties: ['openFile'],
      filters: [
        { name: 'فایل‌های زیرنویس', extensions: ['srt', 'vtt', 'txt'] },
        { name: 'همه فایل‌ها', extensions: ['*'] }
      ]
    });
    return res.canceled ? null : (res.filePaths[0] || null);
  });

  ipcMain.handle('dialog:pickFont', async () => {
    const res = await dialog.showOpenDialog(mainWindow, {
      title: 'انتخاب فایل فونت (.ttf / .otf)',
      properties: ['openFile'],
      filters: [{ name: 'فونت (TTF / OTF)', extensions: ['ttf', 'otf'] }]
    });
    if (res.canceled || !res.filePaths[0]) return null;
    const imported = store.importCustomFont(res.filePaths[0]);
    return { imported, allFonts: store.listCustomFonts() };
  });

  ipcMain.handle('dialog:pickModel', async () => {
    const res = await dialog.showOpenDialog(mainWindow, {
      title: 'انتخاب فایل مدل Whisper GGML (.bin / .obb)',
      properties: ['openFile'],
      filters: [
        { name: 'مدل آفلاین Whisper (.bin / .obb)', extensions: ['bin', 'obb'] },
        { name: 'همه فایل‌ها', extensions: ['*'] }
      ]
    });
    if (res.canceled || !res.filePaths[0]) return null;
    return modelManager.importLocalModel(res.filePaths[0]);
  });

  ipcMain.handle('dialog:pickFolder', async () => {
    const res = await dialog.showOpenDialog(mainWindow, {
      title: 'انتخاب پوشه ذخیره خروجی‌ها',
      properties: ['openDirectory', 'createDirectory']
    });
    if (res.canceled || !res.filePaths[0]) return null;
    return store.updateSettings({ exportDirectory: res.filePaths[0] });
  });

  ipcMain.handle('dialog:saveFile', async (_, { defaultName, filters }) => {
    const settings = store.getSettings();
    fs.mkdirSync(settings.exportDirectory, { recursive: true });
    const res = await dialog.showSaveDialog(mainWindow, {
      title: 'ذخیره فایل خروجی',
      defaultPath: path.join(settings.exportDirectory, defaultName),
      filters
    });
    return res.canceled ? null : res.filePath;
  });

  // --- Media Probing & Preview Proxy ---
  ipcMain.handle('media:probe', (_, filePath) => ffmpegTools.probeMedia(filePath));
  ipcMain.handle('media:waveform', (_, filePath) => ffmpegTools.extractWaveformPeaks(filePath, 360));
  ipcMain.handle('media:buildProxy', async (_, { projectId, videoPath }) => {
    const proxyPath = path.join(appPaths.cacheDir, `proxy_${String(projectId).replace(/[^a-zA-Z0-9_-]/g, '')}.mp4`);
    await ffmpegTools.buildPreviewProxy(videoPath, proxyPath);
    return proxyPath;
  });
  ipcMain.handle('media:toMediaUrl', (_, filePath) => {
    if (!filePath) return null;
    return `zirnevis-media://file?p=${Buffer.from(String(filePath), 'utf8').toString('base64url')}`;
  });

  // --- Offline Model Manager ---
  ipcMain.handle('models:status', () => modelManager.getCatalogStatus());
  ipcMain.handle('models:select', (_, modelId) => modelManager.selectActiveModel(modelId));
  ipcMain.handle('models:delete', (_, modelId) => modelManager.deleteModel(modelId));
  ipcMain.handle('models:cancelDownload', () => {
    modelManager.cancelDownload();
    return modelManager.getCatalogStatus();
  });
  ipcMain.handle('models:download', async (_, modelId) => {
    return modelManager.downloadModel(modelId, (state) => {
      sendToRenderer('models:downloadProgress', state);
    });
  });

  // --- NVIDIA CUDA GPU Turbo Engine for Whisper ---
  ipcMain.handle('gpu:status', (_, forceRefresh = false) => gpuTurboManager.getStatus(Boolean(forceRefresh)));
  ipcMain.handle('gpu:setEnabled', async (_, { enabled, deviceIndex }) => {
    const patch = { useWhisperGpu: Boolean(enabled) };
    if (deviceIndex !== undefined && Number.isFinite(Number(deviceIndex))) {
      patch.whisperGpuDeviceIndex = Number(deviceIndex);
    }
    store.updateSettings(patch);
    return gpuTurboManager.getStatus(false);
  });
  ipcMain.handle('gpu:install', async (_, variantId) => {
    return gpuTurboManager.installVariant(variantId, (dlState) => {
      sendToRenderer('gpu:downloadProgress', dlState);
    });
  });
  ipcMain.handle('gpu:cancelInstall', async () => {
    gpuTurboManager.cancelDownload();
    return gpuTurboManager.getStatus(false);
  });
  ipcMain.handle('gpu:importZip', async () => {
    const res = await dialog.showOpenDialog(mainWindow, {
      title: 'انتخاب فایل فشرده موتور NVIDIA CUDA (whisper-bin-win-cuda-*.zip)',
      properties: ['openFile'],
      filters: [
        { name: 'بسته رسمی Whisper CUDA (.zip)', extensions: ['zip'] },
        { name: 'همه فایل‌ها', extensions: ['*'] }
      ]
    });
    if (res.canceled || !res.filePaths[0]) return null;
    return gpuTurboManager.importLocalZip(res.filePaths[0], (dlState) => {
      sendToRenderer('gpu:downloadProgress', dlState);
    });
  });
  ipcMain.handle('gpu:uninstall', async () => gpuTurboManager.uninstallCudaEngine());

  // --- Projects & Custom Data ---
  ipcMain.handle('projects:list', () => store.listProjects());
  ipcMain.handle('projects:get', (_, id) => store.getProject(id));
  ipcMain.handle('projects:save', (_, project) => store.saveProject(project));
  ipcMain.handle('projects:delete', (_, id) => {
    store.deleteProject(id);
    return store.listProjects();
  });
  ipcMain.handle('projects:rename', (_, { id, title }) => {
    store.renameProject(id, title);
    return store.listProjects();
  });
  ipcMain.handle('projects:duplicate', (_, id) => {
    store.duplicateProject(id);
    return store.listProjects();
  });

  ipcMain.handle('styles:save', (_, { name, config }) => {
    store.saveCustomStyle(name, config);
    return store.listCustomStyles();
  });
  ipcMain.handle('styles:delete', (_, id) => store.deleteCustomStyle(id));
  ipcMain.handle('fonts:delete', (_, filePath) => store.deleteCustomFont(filePath));
  ipcMain.handle('vocab:save', (_, vocab) => store.saveVocabulary(vocab));

  // --- Create Project Directly from Video + Existing SRT/VTT ---
  ipcMain.handle('projects:createFromSubtitle', async (_, { mediaPath, subtitlePath, presetId }) => {
    const rawText = fs.readFileSync(subtitlePath, 'utf8');
    const cues = parseSrtOrVtt(rawText);
    if (cues.length === 0) {
      throw new Error('هیچ زیرنویس معتبری داخل فایل SRT/VTT پیدا نشد.');
    }
    const mediaInfo = await ffmpegTools.probeMedia(mediaPath);
    let thumbnailPath = null;
    if (!mediaInfo.isAudioOnly) {
      try {
        thumbnailPath = await ffmpegTools.extractThumbnail(mediaPath, path.join(appPaths.cacheDir, `thumb_${Date.now()}.jpg`));
      } catch {}
    }
    let waveformPeaks = [];
    try {
      waveformPeaks = await ffmpegTools.extractWaveformPeaks(mediaPath, 320);
    } catch {}

    const project = {
      id: genId(),
      title: mediaInfo.title,
      videoPath: mediaPath,
      thumbnailPath,
      durationMs: mediaInfo.durationMs,
      videoWidth: mediaInfo.isAudioOnly ? 1080 : mediaInfo.width,
      videoHeight: mediaInfo.isAudioOnly ? 1920 : mediaInfo.height,
      fps: mediaInfo.fps || 30,
      isAudioOnly: mediaInfo.isAudioOnly,
      rawWords: cues.flatMap((c) => c.words),
      cues,
      waveformPeaks,
      styleConfig: constants.defaultStyleForPreset(presetId || 'INSTAGRAM'),
      options: constants.defaultTranscriptionOptions(),
      aspectRatio: mediaInfo.isAudioOnly ? 'REELS_9_16' : 'ORIGINAL',
      frameFitMode: 'FIT',
      videoZoom: 1.0,
      mirrorVideoHorizontally: false,
      blurBgRadius: 22,
      trimStartMs: 0,
      trimEndMs: 0,
      updatedAtEpochMs: Date.now()
    };
    return store.saveProject(project);
  });

  ipcMain.handle('subtitles:parseFile', (_, filePath) => {
    const raw = fs.readFileSync(filePath, 'utf8');
    return parseSrtOrVtt(raw);
  });

  // --- Transcription (Single File) ---
  ipcMain.handle('transcribe:start', async (_, { filePath, options }) => {
    return whisperEngine.transcribeFile(filePath, options, (prog) => {
      sendToRenderer('transcribe:progress', prog);
    });
  });
  ipcMain.handle('transcribe:cancel', () => {
    whisperEngine.cancel();
    return true;
  });

  // --- Batch Queue (Windows Exclusive!) ---
  ipcMain.handle('batch:addFiles', (_, filePaths) => batchQueue.addFiles(filePaths));
  ipcMain.handle('batch:removeItem', (_, id) => batchQueue.removeItem(id));
  ipcMain.handle('batch:clearCompleted', () => batchQueue.clearCompleted());
  ipcMain.handle('batch:cancel', () => {
    const s = batchQueue.cancelQueue();
    sendToRenderer('batch:update', s);
    return s;
  });
  ipcMain.handle('batch:start', async (_, { options, autoExports }) => {
    return batchQueue.startQueue(options, autoExports, (state) => {
      sendToRenderer('batch:update', state);
    });
  });

  // --- Text Subtitle Exports (SRT, VTT, Styled ASS, Word-JSON, Plain TXT) ---
  ipcMain.handle('export:subtitleFile', async (_, { project, format, outputPath }) => {
    const cues = clipAndShiftCuesForTrim(project);
    const { width, height } = constants.computeOutputDimensions(
      project.videoWidth,
      project.videoHeight,
      project.aspectRatio,
      'FULL_HD_1080P'
    );
    let content = '';
    if (format === 'srt') content = '\uFEFF' + toSrt(cues);
    else if (format === 'vtt') content = '\uFEFF' + toWebVtt(cues);
    else if (format === 'ass') content = '\uFEFF' + toAss(cues, project.styleConfig, width, height);
    else if (format === 'json') content = toWordJson({ ...project, cues });
    else content = toPlainText(cues);

    fs.mkdirSync(path.dirname(outputPath), { recursive: true });
    fs.writeFileSync(outputPath, content, 'utf8');
    return { outputPath, sizeBytes: fs.statSync(outputPath).size };
  });

  // --- Streaming Video / Transparent Alpha / Green-Screen / Black-Screen Export ---
  ipcMain.handle('export:beginVideo', async (_, params) => {
    if (activeExportSession) {
      activeExportSession.cancel();
      activeExportSession = null;
    }
    const settings = store.getSettings();
    fs.mkdirSync(path.dirname(params.outputPath), { recursive: true });
    const session = await ffmpegTools.createStreamingExportSession({
      ...params,
      useHardwareEncoding: settings.useHardwareEncoding !== false,
      onProgress: (pct) => sendToRenderer('export:progress', { progress: pct })
    });
    activeExportSession = session;
    return session.meta;
  });

  ipcMain.handle('export:pushFrame', async (_, { pngBytes, repeatCount }) => {
    if (!activeExportSession) throw new Error('جلسه خروجی فعال نیست.');
    await activeExportSession.pushFrame(pngBytes, repeatCount || 1);
    return true;
  });

  ipcMain.handle('export:finishVideo', async () => {
    if (!activeExportSession) throw new Error('جلسه خروجی فعال نیست.');
    const session = activeExportSession;
    activeExportSession = null;
    return session.finish();
  });

  ipcMain.handle('export:cancelVideo', () => {
    if (activeExportSession) {
      activeExportSession.cancel();
      activeExportSession = null;
    }
    return true;
  });
}

app.whenReady().then(() => {
  appPaths = getAppPaths(app);
  store = new StudioStore(appPaths);
  modelManager = new ModelManager(appPaths, store);
  ffmpegTools = new FfmpegTools(appPaths);
  gpuTurboManager = new GpuTurboManager(appPaths, ffmpegTools, store);
  whisperEngine = new WhisperEngine(appPaths, ffmpegTools, modelManager, store, gpuTurboManager);
  batchQueue = new BatchQueueManager(whisperEngine, store);

  registerMediaProtocol();
  registerIpcHandlers();
  createMainWindow();

  app.on('activate', () => {
    if (BrowserWindow.getAllWindows().length === 0) createMainWindow();
  });
});

app.on('before-quit', () => {
  try { whisperEngine && whisperEngine.cancel(); } catch {}
  try { modelManager && modelManager.cancelDownload(); } catch {}
  try { gpuTurboManager && gpuTurboManager.cancelDownload(); } catch {}
  try { activeExportSession && activeExportSession.cancel(); } catch {}
});

app.on('window-all-closed', () => {
  if (process.platform !== 'darwin') app.quit();
});
