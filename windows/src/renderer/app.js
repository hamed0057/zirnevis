'use strict';

(function () {
  const api = window.zirnevisApi;
  const R = window.ZirnevisRenderer;
  const $ = (id) => document.getElementById(id);

  // ==================== GLOBAL STATE ====================
  const state = {
    boot: null,
    projects: [],
    customStyles: [],
    customFonts: [],
    vocabulary: { terms: [], replacements: [] },
    modelCatalog: null,
    batchQueue: { isRunning: false, items: [] },
    hwEncoder: { id: 'libx264', label: 'x264 CPU' },
    gpuTurbo: null,
    settings: {},

    // Active Editor state
    project: null,
    undoStack: [],
    redoStack: [],
    lastUndoTs: 0,
    saveTimer: null,
    currentPosMs: 0,
    isPlaying: false,
    showSafeZone: false,
    timelineZoom: 1,
    lastHit: null,
    draggingSub: false,
    dragStartPt: null,
    dragMoved: false,
    snapCenterActive: false,
    rafId: null,
    proxyAttemptedForProject: null,

    // Pre-transcribe dialog state
    pendingFilePath: null,
    pendingMediaInfo: null,
    transcribeOpts: {
      speechLanguage: 'PERSIAN',
      translateToEnglish: false,
      accuracyMode: 'FAST',
      writingStyle: 'COLLOQUIAL',
      removeFillers: true,
      enableDenoiser: false,
      useDtwWordSync: false,
      useWhisperGpu: true,
      initialPreset: 'INSTAGRAM'
    },
    transcribeTimer: null,

    // Cue editor dialog state
    editingCueId: null,
    selectedWordId: null,

    // Export dialog state
    exportMode: 'BURNED_VIDEO',
    exportRunning: false,
    exportCancelled: false,
    lastExportResult: null
  };

  const WORD_SWATCHES = [null, '#FF3B5C', '#FFE135', '#22C55E', '#38BDF8', '#FF5733', '#C084FC'];

  // ==================== UTILITIES ====================
  let toastTimer = null;
  function showToast(msg, durationMs = 3000) {
    const el = $('toast');
    el.textContent = msg;
    el.classList.remove('hidden');
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => el.classList.add('hidden'), durationMs);
  }

  function openPromptDialog(title, placeholder = '', initialValue = '') {
    return new Promise((resolve) => {
      const dlg = $('dlgPrompt');
      const inp = $('inpPromptValue');
      $('dlgPromptTitle').textContent = title;
      inp.placeholder = placeholder;
      inp.value = initialValue;

      const cleanup = (val) => {
        $('btnPromptOk').onclick = null;
        $('btnPromptCancel').onclick = null;
        $('btnPromptCancelX').onclick = null;
        inp.onkeydown = null;
        if (dlg.open) dlg.close();
        resolve(val);
      };

      $('btnPromptOk').onclick = () => cleanup(inp.value);
      $('btnPromptCancel').onclick = () => cleanup(null);
      $('btnPromptCancelX').onclick = () => cleanup(null);
      inp.onkeydown = (e) => {
        if (e.key === 'Enter') {
          e.preventDefault();
          cleanup(inp.value);
        }
      };
      dlg.showModal();
      setTimeout(() => { inp.focus(); inp.select(); }, 30);
    });
  }

  function openConfirmDialog(title, message) {
    return new Promise((resolve) => {
      const dlg = $('dlgConfirm');
      $('dlgConfirmTitle').textContent = title;
      $('dlgConfirmMessage').textContent = message;

      const cleanup = (ok) => {
        $('btnConfirmYes').onclick = null;
        $('btnConfirmNo').onclick = null;
        $('btnConfirmNoX').onclick = null;
        if (dlg.open) dlg.close();
        resolve(ok);
      };

      $('btnConfirmYes').onclick = () => cleanup(true);
      $('btnConfirmNo').onclick = () => cleanup(false);
      $('btnConfirmNoX').onclick = () => cleanup(false);
      dlg.showModal();
    });
  }

  function formatTime(ms) {
    const safe = Math.max(0, Math.round(ms || 0));
    const sec = Math.floor(safe / 1000);
    const m = Math.floor(sec / 60);
    const s = sec % 60;
    const t = Math.floor((safe % 1000) / 100);
    return `${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}.${t}`;
  }

  function formatMmSs(totalSec) {
    const s = Math.max(0, Math.floor(totalSec));
    const m = Math.floor(s / 60);
    const r = s % 60;
    return R.toPersianDigits(`${String(m).padStart(2, '0')}:${String(r).padStart(2, '0')}`);
  }

  function formatMb(bytes) {
    return R.toPersianDigits((bytes / 1_000_000).toFixed(1));
  }

  function cueFullText(cue) {
    return (cue.words || []).map((w) => w.text).join(' ').trim();
  }

  function escapeHtml(str) {
    return String(str || '')
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;');
  }

  function effectiveTrimEndMs(proj) {
    const dur = proj.durationMs || 0;
    if (proj.trimEndMs > (proj.trimStartMs || 0) && proj.trimEndMs <= Math.max(dur, proj.trimEndMs)) {
      return proj.trimEndMs;
    }
    return dur;
  }

  function isProjectTrimmed(proj) {
    const dur = proj.durationMs || 0;
    const s = proj.trimStartMs || 0;
    const e = effectiveTrimEndMs(proj);
    return s > 50 || (dur > 0 && e > 0 && e < dur - 50);
  }

  function computeOutputDims(srcW, srcH, aspectRatioId, qualityId) {
    const toEven = (v) => Math.floor((Math.max(16, Math.round(v)) + 1) / 2) * 2;
    const safeW = Math.max(16, srcW || 1080);
    const safeH = Math.max(16, srcH || 1920);
    const srcShort = Math.min(safeW, safeH);
    const qual = state.boot.constants.EXPORT_QUALITIES.find((q) => q.id === qualityId) || { id: 'ORIGINAL', shortSidePx: 0 };

    if (!aspectRatioId || aspectRatioId === 'ORIGINAL') {
      if (qual.id === 'ORIGINAL' || qual.shortSidePx <= 0) return { width: toEven(safeW), height: toEven(safeH) };
      const r = qual.shortSidePx / srcShort;
      return { width: toEven(safeW * r), height: toEven(safeH * r) };
    }
    const targetShort = qual.id === 'ORIGINAL' || qual.shortSidePx <= 0 ? Math.min(2160, Math.max(720, srcShort)) : qual.shortSidePx;
    const map = {
      REELS_9_16: [targetShort, (targetShort * 16) / 9],
      POST_4_5: [targetShort, (targetShort * 5) / 4],
      PORTRAIT_3_4: [targetShort, (targetShort * 4) / 3],
      SQUARE_1_1: [targetShort, targetShort],
      CLASSIC_4_3: [(targetShort * 4) / 3, targetShort],
      YOUTUBE_16_9: [(targetShort * 16) / 9, targetShort],
      CINEMA_21_9: [(targetShort * 21) / 9, targetShort]
    };
    const pair = map[aspectRatioId] || [safeW, safeH];
    return { width: toEven(pair[0]), height: toEven(pair[1]) };
  }

  function rebuildCueFromText(cue, newFullText) {
    const tokens = String(newFullText || '').trim().split(/\s+/).filter(Boolean);
    if (tokens.length === 0) return null;
    if (tokens.length === cue.words.length) {
      const words = cue.words.map((w, i) => ({ ...w, text: tokens[i] }));
      return { ...cue, words, startMs: words[0].startMs, endMs: words[words.length - 1].endMs };
    }
    const start = Math.max(0, cue.startMs);
    const end = Math.max(start + tokens.length * 60, cue.endMs);
    const span = end - start;
    const weights = tokens.map((t) => Math.max(2, t.length));
    const totalW = weights.reduce((a, b) => a + b, 0);
    let acc = 0;
    let prev = start;
    const words = tokens.map((tok, idx) => {
      const ws = idx === 0 ? start : prev;
      acc += weights[idx];
      const we = idx === tokens.length - 1 ? end : Math.max(ws + 50, Math.round(start + (acc / totalW) * span));
      prev = we;
      return { id: `w_${Date.now()}_${idx}`, text: tok, startMs: ws, endMs: we, confidence: 1, isFiller: false, emphasisColor: null, emphasisScale: 1 };
    });
    return { ...cue, words, startMs: words[0].startMs, endMs: words[words.length - 1].endMs };
  }

  function buildCuesLocal(words, maxWords, pauseMs = 520) {
    if (!words || words.length === 0) return [];
    const safeMax = Math.max(1, Math.min(12, Math.round(maxWords || 3)));
    const endPunct = new Set(['.', '؟', '?', '!', '؛', '…']);
    const phrases = [];
    let cur = [];
    for (let i = 0; i < words.length; i++) {
      const w = words[i];
      if (cur.length > 0) {
        const prev = cur[cur.length - 1];
        const gap = w.startMs - prev.endMs;
        const lastCh = prev.text ? prev.text[prev.text.length - 1] : '';
        if (gap >= pauseMs || endPunct.has(lastCh)) {
          phrases.push(cur);
          cur = [];
        }
      }
      cur.push(w);
      if (i === words.length - 1) phrases.push(cur);
    }
    const cues = [];
    for (const ph of phrases) {
      let c = 0;
      while (c < ph.length) {
        const rem = ph.length - c;
        let take = rem <= safeMax ? rem : (rem === safeMax + 1 && safeMax >= 3 ? Math.floor((rem + 1) / 2) : safeMax);
        const slice = ph.slice(c, c + take);
        cues.push({
          id: `c_${Date.now()}_${cues.length}`,
          words: slice,
          startMs: slice[0].startMs,
          endMs: slice[slice.length - 1].endMs,
          secondaryText: null,
          customPositionX: null,
          customPositionY: null
        });
        c += take;
      }
    }
    return cues;
  }

  // ==================== FONT REGISTRATION ====================
  async function loadAllFonts() {
    const cssRules = [];
    for (const font of state.boot.constants.PERSIAN_FONTS) {
      const url = `zirnevis-media://font/${encodeURIComponent(font.fileName)}`;
      cssRules.push(`@font-face { font-family: "Zirnevis_${font.id}"; src: url("${url}"); font-display: swap; }`);
      try {
        const face = new FontFace(`Zirnevis_${font.id}`, `url("${url}")`);
        await face.load();
        document.fonts.add(face);
      } catch {}
    }
    for (const cf of state.customFonts) {
      await registerUserFontFace(cf);
      cssRules.push(`@font-face { font-family: "ZirnevisUser_${cf.fileName}"; src: url("zirnevis-media://userfont/${encodeURIComponent(cf.fileName)}"); font-display: swap; }`);
    }
    let styleTag = document.getElementById('dynamicFontsStyle');
    if (!styleTag) {
      styleTag = document.createElement('style');
      styleTag.id = 'dynamicFontsStyle';
      document.head.appendChild(styleTag);
    }
    styleTag.textContent = cssRules.join('\n');
  }

  async function registerUserFontFace(cf) {
    try {
      const url = `zirnevis-media://userfont/${encodeURIComponent(cf.fileName)}`;
      const face = new FontFace(`ZirnevisUser_${cf.fileName}`, `url("${url}")`);
      await face.load();
      document.fonts.add(face);
    } catch {}
  }

  // ==================== BOOTSTRAP ====================
  async function init() {
    state.boot = await api.bootstrap();
    state.projects = state.boot.projects || [];
    state.customStyles = state.boot.customStyles || [];
    state.customFonts = state.boot.customFonts || [];
    state.vocabulary = state.boot.vocabulary || { terms: [], replacements: [] };
    state.modelCatalog = state.boot.modelCatalog;
    state.batchQueue = state.boot.batchQueue;
    state.hwEncoder = state.boot.hwEncoder;
    state.gpuTurbo = state.boot.gpuTurbo || null;
    state.settings = state.boot.settings || {};
    state.transcribeOpts.useWhisperGpu = state.settings.useWhisperGpu !== false;

    await loadAllFonts();
    bindGlobalEvents();
    renderHomeHeader();
    renderProjectsGrid();
    populateStaticInspectorControls();

    // Live IPC listeners
    api.onModelDownloadProgress((dl) => {
      if (state.modelCatalog) {
        state.modelCatalog.downloadState = dl;
        if ($('dlgModels').open) renderModelsDialog();
      }
    });
    api.onGpuDownloadProgress((dl) => {
      if (state.gpuTurbo) {
        state.gpuTurbo.downloadState = dl;
        if ($('dlgGpuTurbo').open) renderGpuTurboDialog();
      }
    });
    api.onTranscribeProgress((prog) => {
      const pct = Math.round((prog.overallProgress || 0) * 100);
      $('transcribePct').textContent = `${R.toPersianDigits(pct)}٪`;
      $('transcribeBarFill').style.width = `${pct}%`;
      $('transcribeDetail').textContent = prog.detailText || '';
      if (prog.engineLabel) {
        const engPill = $('transcribeEnginePill');
        engPill.textContent = prog.isGpu ? `🚀 ${prog.engineLabel}` : `⚙️ ${prog.engineLabel}`;
        engPill.className = prog.isGpu ? 'pill pill-gpu-turbo' : 'pill pill-info';
      }
      const stageTitles = {
        PREPARING_MODEL: 'بارگذاری مدل هوش مصنوعی آفلاین',
        EXTRACTING_AUDIO: 'استخراج و پاکسازی صدای فایل',
        RUNNING_WHISPER: 'تشخیص گفتار و زمان‌بندی کلمات',
        POST_PROCESSING: 'همگام‌سازی ۱۰ میلی‌ثانیه‌ای با موج صدا'
      };
      $('transcribeStageTitle').textContent = stageTitles[prog.stage] || 'در حال پردازش...';
      if (prog.liveRecognizedText) {
        $('transcribeLiveText').textContent = `«${prog.liveRecognizedText}»`;
        $('transcribeLiveText').classList.remove('hidden');
      }
    });
    api.onBatchUpdate((bState) => {
      state.batchQueue = bState;
      updateBatchBadge();
      if ($('dlgBatch').open) renderBatchDialog();
    });
    api.onExportProgress(({ progress }) => {
      const pct = Math.round((progress || 0) * 100);
      $('exportPctLabel').textContent = `${R.toPersianDigits(pct)}٪`;
      $('exportBarFill').style.width = `${pct}%`;
    });
  }

  // ==================== HOME VIEW ====================
  function renderHomeHeader() {
    const gpuBtn = $('btnGpuTurbo');
    const g = state.gpuTurbo;
    if (g && g.active) {
      gpuBtn.className = 'pill pill-gpu-turbo pill-clickable';
      gpuBtn.textContent = '🚀 توربو NVIDIA CUDA فعال';
    } else if (g && g.hasNvidia && g.installed && !g.enabledInSettings) {
      gpuBtn.className = 'pill pill-info pill-clickable';
      gpuBtn.textContent = '⚡ NVIDIA CUDA (خاموش)';
    } else if (g && g.hasNvidia && !g.installed) {
      gpuBtn.className = 'pill pill-gpu-ready pill-clickable';
      gpuBtn.textContent = '⚡ NVIDIA • فعال‌سازی توربو';
    } else {
      gpuBtn.className = 'pill pill-info pill-clickable';
      gpuBtn.textContent = `⚡ ${state.hwEncoder.label}`;
    }

    const active = state.modelCatalog && state.modelCatalog.activeModel;
    const pill = $('btnOpenModels');
    if (active) {
      pill.className = 'pill pill-model-ok';
      $('modelStatusText').textContent = `مدل آماده (${R.toPersianDigits(active.sizeMb)} مگ)`;
    } else {
      pill.className = 'pill pill-model-warn';
      $('modelStatusText').textContent = 'نصب مدل آفلاین (۵۷۴ مگ)';
    }
    updateBatchBadge();
  }

  function updateBatchBadge() {
    const activeCount = (state.batchQueue.items || []).filter((i) => i.status === 'pending' || i.status === 'running').length;
    const pill = $('batchCountPill');
    if (activeCount > 0) {
      pill.textContent = R.toPersianDigits(activeCount);
      pill.classList.remove('hidden');
    } else {
      pill.classList.add('hidden');
    }
  }

  async function renderProjectsGrid() {
    const query = ($('projectSearchInput').value || '').trim().toLowerCase();
    const filtered = state.projects.filter((p) => !query || (p.title || '').toLowerCase().includes(query));
    $('projectsCountLabel').textContent = `${R.toPersianDigits(filtered.length)} پروژه`;

    const grid = $('projectsGrid');
    grid.innerHTML = '';

    if (filtered.length === 0) {
      grid.innerHTML = `
        <div class="empty-projects">
          <div style="font-size:40px;margin-bottom:8px;">🎬</div>
          <h3 style="margin:0 0 6px;color:#fff;">هنوز پروژه‌ای نساخته‌اید</h3>
          <p style="margin:0;">یک ویدیو یا فایل صوتی انتخاب کنید یا مستقیماً داخل پنجره بکشید و رها کنید.</p>
        </div>`;
      return;
    }

    for (const p of filtered) {
      const card = document.createElement('div');
      card.className = 'project-card';

      const ratioObj = state.boot.constants.ASPECT_RATIOS.find((a) => a.id === p.aspectRatio) || { ratioLabel: 'اصلی' };
      const presetObj = state.boot.constants.SUBTITLE_STYLE_PRESETS.find((s) => s.id === (p.styleConfig && p.styleConfig.preset)) || { persianTitle: 'اینستاگرامی' };

      let thumbHtml;
      if (p.isAudioOnly) {
        thumbHtml = `<div class="project-audio-thumb"><span style="font-size:34px;">🎙️</span><span>پروژه صوتی</span></div>`;
      } else if (p.thumbnailPath) {
        const url = await api.toMediaUrl(p.thumbnailPath);
        thumbHtml = `<img src="${url}" alt="${escapeHtml(p.title)}" />`;
      } else {
        thumbHtml = `<div class="project-audio-thumb"><span style="font-size:34px;">🎬</span><span>ویدیو</span></div>`;
      }

      card.innerHTML = `
        <div class="project-thumb-wrap">
          ${thumbHtml}
          <span class="project-badge-tl">${escapeHtml(ratioObj.ratioLabel)}</span>
          <span class="project-badge-bl">${formatTime(p.durationMs)}</span>
        </div>
        <div class="project-card-body">
          <div class="project-card-title" title="${escapeHtml(p.title)}">${escapeHtml(p.title)}</div>
          <div class="project-card-meta">${escapeHtml(presetObj.persianTitle)} • ${R.toPersianDigits((p.cues || []).length)} خط زیرنویس</div>
          <div class="project-card-actions">
            <button class="btn btn-xs btn-primary" data-act="open" style="flex:1;">ویرایش</button>
            <button class="btn btn-xs btn-surface" data-act="dup" title="کپی پروژه">⧉</button>
            <button class="btn btn-xs btn-danger" data-act="del" title="حذف پروژه">🗑</button>
          </div>
        </div>`;

      card.addEventListener('click', (e) => {
        const btn = e.target.closest('button[data-act]');
        const act = btn ? btn.dataset.act : 'open';
        if (act === 'open') openProjectInEditor(p.id);
        else if (act === 'dup') {
          e.stopPropagation();
          api.duplicateProject(p.id).then((list) => {
            state.projects = list;
            renderProjectsGrid();
            showToast('پروژه کپی شد');
          });
        } else if (act === 'del') {
          e.stopPropagation();
          openConfirmDialog('حذف پروژه', `آیا مطمئن هستید پروژه «${p.title}» حذف شود؟`).then((ok) => {
            if (!ok) return;
            api.deleteProject(p.id).then((list) => {
              state.projects = list;
              renderProjectsGrid();
              showToast('پروژه حذف شد');
            });
          });
        }
      });

      grid.appendChild(card);
    }
  }

  // ==================== PRE-TRANSCRIBE & TRANSCRIPTION ====================
  async function handleIncomingFilePaths(filePaths) {
    if (!filePaths || filePaths.length === 0) return;

    if (!state.modelCatalog || !state.modelCatalog.activeModel) {
      showToast('ابتدا مدل آفلاین ۵۷۴ مگابایتی را نصب یا انتخاب کنید.');
      openModelsDialog();
      return;
    }

    if (filePaths.length > 1) {
      state.batchQueue = await api.batchAddFiles(filePaths);
      updateBatchBadge();
      openBatchDialog();
      showToast(`${R.toPersianDigits(filePaths.length)} فایل به صف پردازش دسته‌ای اضافه شد!`);
      return;
    }

    const filePath = filePaths[0];
    try {
      const info = await api.probeMedia(filePath);
      state.pendingFilePath = filePath;
      state.pendingMediaInfo = info;
      openPreTranscribeDialog(info);
    } catch (err) {
      showToast(err.message || 'فایل انتخاب‌شده پشتیبانی نمی‌شود.', 4500);
    }
  }

  function openPreTranscribeDialog(info) {
    $('preTranscribeTitle').textContent = info.isAudioOnly ? 'تبدیل فایل صدا به زیرنویس آفلاین' : 'تنظیمات ساخت زیرنویس ویدیو';
    $('pickedFileChip').textContent = `${info.isAudioOnly ? '🎙️' : '🎬'} ${info.fileName} (${formatTime(info.durationMs)})`;

    // Populate installed models dropdown
    const sel = $('selTranscribeModel');
    sel.innerHTML = '';
    const installed = (state.modelCatalog.models || []).filter((m) => m.installed);
    for (const m of installed) {
      const opt = document.createElement('option');
      opt.value = m.id;
      opt.textContent = `${m.persianName} (${R.toPersianDigits(m.sizeMb)} مگ)`;
      if (state.modelCatalog.activeModel && state.modelCatalog.activeModel.id === m.id) opt.selected = true;
      sel.appendChild(opt);
    }

    // Populate language segmented row
    const langRow = $('langSegRow');
    langRow.innerHTML = '';
    for (const lang of state.boot.constants.SPEECH_LANGUAGES) {
      const btn = document.createElement('button');
      btn.type = 'button';
      btn.className = `seg-opt ${state.transcribeOpts.speechLanguage === lang.id ? 'active' : ''}`;
      btn.textContent = lang.persianTitle;
      btn.addEventListener('click', () => {
        state.transcribeOpts.speechLanguage = lang.id;
        syncPreTranscribeUi();
      });
      langRow.appendChild(btn);
    }

    syncPreTranscribeUi();
    $('dlgPreTranscribe').showModal();
  }

  function syncPreTranscribeUi() {
    const langBtns = $('langSegRow').querySelectorAll('.seg-opt');
    state.boot.constants.SPEECH_LANGUAGES.forEach((l, i) => {
      if (langBtns[i]) langBtns[i].classList.toggle('active', state.transcribeOpts.speechLanguage === l.id);
    });
    const isEn = state.transcribeOpts.speechLanguage === 'ENGLISH' || state.transcribeOpts.translateToEnglish;
    $('langHelperNote').classList.toggle('hidden', state.transcribeOpts.speechLanguage !== 'ENGLISH');
    $('writingStyleGroup').classList.toggle('hidden', isEn);

    document.querySelectorAll('[data-acc]').forEach((b) => b.classList.toggle('active', b.dataset.acc === state.transcribeOpts.accuracyMode));
    document.querySelectorAll('[data-wstyle]').forEach((b) => b.classList.toggle('active', b.dataset.wstyle === state.transcribeOpts.writingStyle));
    $('chkOptFillers').checked = state.transcribeOpts.removeFillers;
    $('chkOptDenoiser').checked = state.transcribeOpts.enableDenoiser;
    $('chkOptDtw').checked = state.transcribeOpts.useDtwWordSync;
    $('chkOptTranslateEn').checked = state.transcribeOpts.translateToEnglish;

    const g = state.gpuTurbo;
    const showGpuToggle = Boolean(g && g.hasNvidia && g.installed);
    const showGpuPromo = Boolean(g && g.hasNvidia && !g.installed);
    $('preTranscribeGpuToggleRow').classList.toggle('hidden', !showGpuToggle);
    $('preTranscribeGpuBanner').classList.toggle('hidden', !showGpuPromo);
    if (showGpuToggle) {
      $('chkOptUseGpu').checked = state.transcribeOpts.useWhisperGpu !== false;
      const gName = (g.primaryGpu && g.primaryGpu.name) || 'NVIDIA GPU';
      $('preTranscribeGpuSubLabel').textContent = `اجرا روی ${gName} (در صورت خطا خودکار با CPU ادامه می‌دهد)`;
    }
  }

  async function runSingleTranscription() {
    const filePath = state.pendingFilePath;
    if (!filePath) return;
    $('dlgPreTranscribe').close();

    const opts = {
      ...state.transcribeOpts,
      modelId: $('selTranscribeModel').value || null
    };

    $('transcribePct').textContent = '۳٪';
    $('transcribeBarFill').style.width = '3%';
    $('transcribeStageTitle').textContent = 'آماده‌سازی موتور آفلاین...';
    $('transcribeDetail').textContent = 'در حال استخراج صدا...';
    const willUseGpu = Boolean(state.gpuTurbo && state.gpuTurbo.hasNvidia && state.gpuTurbo.installed && opts.useWhisperGpu !== false);
    $('transcribeEnginePill').textContent = willUseGpu ? '🚀 NVIDIA CUDA' : '⚙️ CPU OpenBLAS';
    $('transcribeEnginePill').className = willUseGpu ? 'pill pill-gpu-turbo' : 'pill pill-info';
    $('transcribeLiveText').classList.add('hidden');
    $('transcribeLiveText').textContent = '';

    let elapsedSec = 0;
    $('transcribeElapsed').textContent = 'زمان: ۰۰:۰۰';
    clearInterval(state.transcribeTimer);
    state.transcribeTimer = setInterval(() => {
      elapsedSec++;
      $('transcribeElapsed').textContent = `زمان: ${formatMmSs(elapsedSec)}`;
    }, 1000);

    $('dlgTranscribing').showModal();

    try {
      const savedProject = await api.startTranscription(filePath, opts);
      clearInterval(state.transcribeTimer);
      $('dlgTranscribing').close();
      state.projects = await api.listProjects();
      renderProjectsGrid();
      await openProjectInEditor(savedProject.id);
      showToast(`زیرنویس با موفقیت آماده شد! (${R.toPersianDigits(savedProject.cues.length)} خط)`);
    } catch (err) {
      clearInterval(state.transcribeTimer);
      $('dlgTranscribing').close();
      if (!String(err.message || '').includes('لغو')) {
        showToast(err.message || 'خطا در پردازش فایل', 5000);
      } else {
        showToast('پردازش لغو شد');
      }
    }
  }

  // ==================== EDITOR LIFECYCLE ====================
  async function openProjectInEditor(projectId) {
    const project = await api.getProject(projectId);
    if (!project) {
      showToast('پروژه پیدا نشد.');
      return;
    }

    state.project = project;
    state.undoStack = [];
    state.redoStack = [];
    state.currentPosMs = project.trimStartMs || 0;
    state.isPlaying = false;
    state.timelineZoom = 1;
    state.proxyAttemptedForProject = null;

    $('viewHome').classList.add('hidden');
    $('viewEditor').classList.remove('hidden');

    const video = $('previewVideo');
    video.pause();
    video.playbackRate = Number($('playbackSpeedSelect').value || 1);

    const mediaUrl = await api.toMediaUrl(project.videoPath);
    video.src = mediaUrl || '';
    video.load();

    // Blur BG image
    if (!project.isAudioOnly && project.thumbnailPath) {
      $('stageBlurImg').src = await api.toMediaUrl(project.thumbnailPath);
    } else {
      $('stageBlurImg').src = '';
    }

    // Audio-only vs video stage
    $('audioOnlyStage').classList.toggle('hidden', !project.isAudioOnly);
    $('stageVideoClip').classList.toggle('hidden', Boolean(project.isAudioOnly));
    $('zoomMirrorAccordion').classList.toggle('hidden', Boolean(project.isAudioOnly));

    // Load waveform peaks if missing
    if (!project.waveformPeaks || project.waveformPeaks.length === 0) {
      api.extractWaveform(project.videoPath).then((peaks) => {
        if (state.project && state.project.id === project.id) {
          state.project.waveformPeaks = peaks;
          drawTimeline();
        }
      }).catch(() => {});
    }

    syncAllEditorUi();
    layoutStageFrame();
    startRenderLoop();
  }

  function closeEditorToHome() {
    stopRenderLoop();
    const video = $('previewVideo');
    video.pause();
    video.removeAttribute('src');
    video.load();

    if (state.project) {
      flushSaveNow();
    }
    state.project = null;
    $('viewEditor').classList.add('hidden');
    $('viewHome').classList.remove('hidden');
    api.listProjects().then((list) => {
      state.projects = list;
      renderProjectsGrid();
    });
  }

  function mutateProject(mutator, { coalesce = false, rebuildCueList = false } = {}) {
    if (!state.project) return;
    const snapshot = JSON.stringify(state.project);
    const clone = JSON.parse(snapshot);
    mutator(clone);
    const nextJson = JSON.stringify(clone);
    if (nextJson === snapshot) return;

    const now = Date.now();
    if (!coalesce || now - state.lastUndoTs > 600 || state.undoStack.length === 0) {
      state.undoStack.push(snapshot);
      if (state.undoStack.length > 40) state.undoStack.shift();
      state.lastUndoTs = now;
    }
    state.redoStack = [];
    state.project = clone;
    syncHistoryButtons();
    syncEditorMetaAndControls();
    if (rebuildCueList) renderCueList();
    scheduleAutoSave();
  }

  function undoProject() {
    if (!state.project || state.undoStack.length === 0) return;
    state.redoStack.push(JSON.stringify(state.project));
    state.project = JSON.parse(state.undoStack.pop());
    syncAllEditorUi();
    scheduleAutoSave();
  }

  function redoProject() {
    if (!state.project || state.redoStack.length === 0) return;
    state.undoStack.push(JSON.stringify(state.project));
    state.project = JSON.parse(state.redoStack.pop());
    syncAllEditorUi();
    scheduleAutoSave();
  }

  function syncHistoryButtons() {
    $('btnUndo').disabled = state.undoStack.length === 0;
    $('btnRedo').disabled = state.redoStack.length === 0;
  }

  function scheduleAutoSave() {
    $('autosaveStatus').textContent = 'در حال ذخیره...';
    clearTimeout(state.saveTimer);
    state.saveTimer = setTimeout(flushSaveNow, 450);
  }

  function flushSaveNow() {
    clearTimeout(state.saveTimer);
    if (!state.project) return;
    api.saveProject(state.project).then(() => {
      $('autosaveStatus').textContent = 'ذخیره شد ✓';
    }).catch(() => {});
  }

  // ==================== INSPECTOR CONTROLS POPULATION ====================
  function populateStaticInspectorControls() {
    const C = state.boot.constants;

    // 1. Viral Style Packs
    const packsGrid = $('viralPacksGrid');
    packsGrid.innerHTML = '';
    for (const pack of C.VIRAL_STYLE_PACKS) {
      const btn = document.createElement('button');
      btn.className = 'pack-card';
      btn.innerHTML = `<span class="pack-emoji">${pack.emoji}</span><div><b>${pack.title}</b><small>${pack.subtitle}</small></div>`;
      btn.addEventListener('click', () => {
        mutateProject((p) => {
          const prev = p.styleConfig;
          const next = {
            ...pack.config,
            positionX: prev.positionX,
            positionY: prev.positionY,
            rotationDegrees: prev.rotationDegrees,
            watermarkText: prev.watermarkText,
            watermarkPosition: prev.watermarkPosition,
            persianDigitsInSubtitles: prev.persianDigitsInSubtitles
          };
          if (next.maxWordsPerCue !== prev.maxWordsPerCue) {
            p.cues = buildCuesLocal(p.cues.flatMap((c) => c.words), next.maxWordsPerCue);
          }
          p.styleConfig = next;
        }, { rebuildCueList: true });
        showToast(`پکیج «${pack.title}» اعمال شد!`);
      });
      packsGrid.appendChild(btn);
    }

    // 2. 18 Subtitle Presets
    const presetsGrid = $('presetsGrid');
    presetsGrid.innerHTML = '';
    for (const pr of C.SUBTITLE_STYLE_PRESETS) {
      const btn = document.createElement('button');
      btn.className = 'preset-card';
      btn.dataset.preset = pr.id;
      const def = C.PRESET_DEFAULTS[pr.id] || {};
      const sampleColor = def.activeWordColor || def.textColor || '#fff';
      btn.innerHTML = `<span class="preset-sample" style="color:${sampleColor};font-family:'Zirnevis_${def.font || 'VAZIRMATN_BLACK'}'">${pr.sample}</span><span class="preset-name">${pr.persianTitle}</span>`;
      btn.addEventListener('click', () => {
        mutateProject((p) => {
          const prev = p.styleConfig;
          const next = {
            ...C.PRESET_DEFAULTS[pr.id],
            positionX: prev.positionX,
            positionY: prev.positionY,
            rotationDegrees: prev.rotationDegrees,
            customFontPath: prev.customFontPath,
            autoEmojiEnabled: prev.autoEmojiEnabled,
            persianDigitsInSubtitles: prev.persianDigitsInSubtitles,
            watermarkText: prev.watermarkText,
            watermarkPosition: prev.watermarkPosition
          };
          if (next.maxWordsPerCue !== prev.maxWordsPerCue) {
            p.cues = buildCuesLocal(p.cues.flatMap((c) => c.words), next.maxWordsPerCue);
          }
          p.styleConfig = next;
        }, { rebuildCueList: true });
      });
      presetsGrid.appendChild(btn);
    }

    // 3. 19 Persian Fonts
    const fontsGrid = $('fontsGrid');
    fontsGrid.innerHTML = '';
    for (const f of C.PERSIAN_FONTS) {
      const btn = document.createElement('button');
      btn.className = 'font-tile';
      btn.dataset.font = f.id;
      btn.style.fontFamily = `"Zirnevis_${f.id}", sans-serif`;
      btn.textContent = f.persianTitle;
      btn.addEventListener('click', () => {
        mutateProject((p) => {
          p.styleConfig.font = f.id;
          p.styleConfig.customFontPath = null;
        });
      });
      fontsGrid.appendChild(btn);
    }

    // 4. Entry Animations
    const animRow = $('animationsRow');
    animRow.innerHTML = '';
    for (const a of C.ENTRY_ANIMATIONS) {
      const btn = document.createElement('button');
      btn.className = 'seg-opt';
      btn.dataset.anim = a.id;
      btn.textContent = a.persianTitle;
      btn.addEventListener('click', () => mutateProject((p) => { p.styleConfig.animation = a.id; }));
      animRow.appendChild(btn);
    }

    // 5. Watermark Positions
    const selWm = $('selWatermarkPos');
    selWm.innerHTML = '';
    for (const wp of C.WATERMARK_POSITIONS) {
      const opt = document.createElement('option');
      opt.value = wp.id;
      opt.textContent = wp.persianTitle;
      selWm.appendChild(opt);
    }

    // 6. 8 Aspect Ratios
    const ratiosGrid = $('aspectRatiosGrid');
    ratiosGrid.innerHTML = '';
    for (const ar of C.ASPECT_RATIOS) {
      const btn = document.createElement('button');
      btn.className = 'ratio-card';
      btn.dataset.ratio = ar.id;
      btn.innerHTML = `<b>${ar.ratioLabel}</b><span>${ar.persianTitle}</span>`;
      btn.addEventListener('click', () => {
        mutateProject((p) => { p.aspectRatio = ar.id; });
        layoutStageFrame();
      });
      ratiosGrid.appendChild(btn);
    }

    // 7. Frame Fit Modes
    const fitRow = $('frameFitRow');
    fitRow.innerHTML = '';
    for (const fm of C.FRAME_FIT_MODES) {
      const btn = document.createElement('button');
      btn.className = 'seg-opt';
      btn.dataset.fit = fm.id;
      btn.textContent = fm.persianTitle;
      btn.addEventListener('click', () => {
        mutateProject((p) => { p.frameFitMode = fm.id; });
        layoutStageFrame();
      });
      fitRow.appendChild(btn);
    }

    // 8. Export Qualities
    const selQual = $('selExportQuality');
    selQual.innerHTML = '';
    for (const q of C.EXPORT_QUALITIES) {
      const opt = document.createElement('option');
      opt.value = q.id;
      opt.textContent = q.persianTitle;
      if (q.id === 'FULL_HD_1080P') opt.selected = true;
      selQual.appendChild(opt);
    }
  }

  function renderCustomStylesSection() {
    const sec = $('customStylesSection');
    const list = $('customStylesList');
    if (state.customStyles.length === 0) {
      sec.classList.add('hidden');
      return;
    }
    sec.classList.remove('hidden');
    list.innerHTML = '';
    for (const cs of state.customStyles) {
      const row = document.createElement('div');
      row.className = 'custom-style-row';
      row.innerHTML = `<span>★ ${escapeHtml(cs.name)}</span><div class="row-gap-sm"><button class="btn btn-xs btn-primary" data-apply>اعمال</button><button class="btn btn-xs btn-danger" data-del>✕</button></div>`;
      row.querySelector('[data-apply]').addEventListener('click', () => {
        mutateProject((p) => {
          if (cs.config.maxWordsPerCue !== p.styleConfig.maxWordsPerCue) {
            p.cues = buildCuesLocal(p.cues.flatMap((c) => c.words), cs.config.maxWordsPerCue);
          }
          p.styleConfig = { ...cs.config };
        }, { rebuildCueList: true });
      });
      row.querySelector('[data-del]').addEventListener('click', async () => {
        state.customStyles = await api.deleteCustomStyle(cs.id);
        renderCustomStylesSection();
      });
      list.appendChild(row);
    }
  }

  function renderCustomFontsRow() {
    const row = $('customFontsRow');
    if (state.customFonts.length === 0) {
      row.classList.add('hidden');
      return;
    }
    row.classList.remove('hidden');
    row.innerHTML = '';
    const activePath = state.project && state.project.styleConfig.customFontPath;
    for (const cf of state.customFonts) {
      const chip = document.createElement('button');
      chip.className = `word-chip ${activePath === cf.filePath ? 'selected' : ''}`;
      chip.style.fontFamily = `"ZirnevisUser_${cf.fileName}", sans-serif`;
      chip.textContent = cf.displayName;
      chip.addEventListener('click', () => {
        mutateProject((p) => { p.styleConfig.customFontPath = cf.filePath; });
      });
      row.appendChild(chip);
    }
  }

  function syncAllEditorUi() {
    syncHistoryButtons();
    syncEditorMetaAndControls();
    renderCustomStylesSection();
    renderCustomFontsRow();
    renderCueList();
    layoutStageFrame();
    drawTimeline();
  }

  function syncEditorMetaAndControls() {
    const p = state.project;
    if (!p) return;
    const s = p.styleConfig;
    const dims = computeOutputDims(p.videoWidth, p.videoHeight, p.aspectRatio, 'ORIGINAL');
    const ratioObj = state.boot.constants.ASPECT_RATIOS.find((a) => a.id === p.aspectRatio) || { ratioLabel: 'اصلی' };

    $('editorTitleInput').value = p.title || '';
    $('editorMetaLine').textContent = `کادر: ${ratioObj.ratioLabel} • ${R.toPersianDigits(dims.width)}×${R.toPersianDigits(dims.height)} • ${R.toPersianDigits((p.cues || []).length)} خط`;
    $('timeTotal').textContent = formatTime(p.durationMs);

    // Presets highlight
    document.querySelectorAll('.preset-card').forEach((el) => el.classList.toggle('active', el.dataset.preset === s.preset));
    // Fonts highlight
    document.querySelectorAll('.font-tile').forEach((el) => el.classList.toggle('active', !s.customFontPath && el.dataset.font === s.font));
    renderCustomFontsRow();
    // Animations highlight
    document.querySelectorAll('[data-anim]').forEach((el) => el.classList.toggle('active', el.dataset.anim === s.animation));

    // Appearance sliders & colors
    $('inpFontSize').value = s.fontSizeSp;
    $('valFontSize').textContent = R.toPersianDigits(Math.round(s.fontSizeSp));
    $('inpMaxWords').value = s.maxWordsPerCue;
    $('valMaxWords').textContent = R.toPersianDigits(s.maxWordsPerCue);

    const toColor6 = (c) => {
      if (!c) return '#ffffff';
      const clean = c.replace('#', '');
      return '#' + (clean.length === 8 ? clean.slice(2) : clean.slice(0, 6));
    };
    $('inpTextColor').value = toColor6(s.textColor);
    $('inpActiveColor').value = toColor6(s.activeWordColor);
    $('inpHighlightColor').value = toColor6(s.highlightPillColor);
    $('inpStrokeColor').value = toColor6(s.strokeColor);
    $('inpNeonColor').value = toColor6(s.neonGlowColor);
    $('inpBgColor').value = toColor6(s.backgroundColor);

    $('inpStrokeWidth').value = s.strokeWidthPx;
    $('valStrokeWidth').textContent = R.toPersianDigits(s.strokeWidthPx);
    $('inpShadowRadius').value = s.shadowRadiusPx;
    $('valShadowRadius').textContent = R.toPersianDigits(s.shadowRadiusPx);
    $('inpBgAlpha').value = s.backgroundAlpha;
    $('valBgAlpha').textContent = `${R.toPersianDigits(Math.round((s.backgroundAlpha || 0) * 100))}٪`;
    $('inpBgRadius').value = s.backgroundCornerRadiusPx;
    $('valBgRadius').textContent = R.toPersianDigits(s.backgroundCornerRadiusPx);
    $('inpPosY').value = s.positionY;
    $('valPosY').textContent = `${R.toPersianDigits(Math.round((s.positionY || 0.76) * 100))}٪`;
    $('inpRotation').value = s.rotationDegrees || 0;
    $('valRotation').textContent = `${R.toPersianDigits(Math.round(s.rotationDegrees || 0))}°`;
    $('chkAutoEmoji').checked = Boolean(s.autoEmojiEnabled);
    $('chkPersianDigits').checked = s.persianDigitsInSubtitles !== false;
    if (document.activeElement !== $('inpWatermarkText')) {
      $('inpWatermarkText').value = s.watermarkText || '';
    }
    $('selWatermarkPos').value = s.watermarkPosition || 'TOP_LEFT';

    // Framing controls
    document.querySelectorAll('.ratio-card').forEach((el) => el.classList.toggle('active', el.dataset.ratio === p.aspectRatio));
    document.querySelectorAll('[data-fit]').forEach((el) => el.classList.toggle('active', el.dataset.fit === p.frameFitMode));
    const showFit = p.aspectRatio !== 'ORIGINAL' && !p.isAudioOnly;
    $('frameFitControls').classList.toggle('hidden', !showFit);
    $('blurStrengthBox').classList.toggle('hidden', !(showFit && p.frameFitMode === 'BLUR_BG'));
    $('inpBlurRadius').value = p.blurBgRadius || 22;
    $('valBlurRadius').textContent = R.toPersianDigits(Math.round(p.blurBgRadius || 22));
    $('inpVideoZoom').value = p.videoZoom || 1;
    $('valVideoZoom').textContent = `${R.toPersianDigits(Math.round((p.videoZoom || 1) * 100))}٪`;
    $('chkMirrorVideo').checked = Boolean(p.mirrorVideoHorizontally);

    // Trim sliders
    const dur = Math.max(1000, p.durationMs || 1000);
    const tStart = Math.max(0, Math.min(dur - 500, p.trimStartMs || 0));
    const tEnd = effectiveTrimEndMs(p);
    $('inpTrimStart').max = dur;
    $('inpTrimEnd').max = dur;
    $('inpTrimStart').value = tStart;
    $('inpTrimEnd').value = tEnd;
    $('valTrimStart').textContent = formatTime(tStart);
    $('valTrimEnd').textContent = formatTime(tEnd);
    $('valTrimDuration').textContent = `مدت خروجی: ${R.toPersianDigits(formatTime(Math.max(500, tEnd - tStart)))}`;

    // Live video transform & Blur BG preview
    const vidEl = $('previewVideo');
    const zoom = p.videoZoom || 1;
    const mirror = p.mirrorVideoHorizontally ? -1 : 1;
    vidEl.style.objectFit = p.frameFitMode === 'CROP_FILL' ? 'cover' : 'contain';
    vidEl.style.transform = `scale(${zoom * mirror}, ${zoom})`;

    const blurImg = $('stageBlurImg');
    const showBlur = showFit && p.frameFitMode === 'BLUR_BG' && Boolean(p.thumbnailPath);
    blurImg.classList.toggle('hidden', !showBlur);
    if (showBlur) {
      blurImg.style.filter = `blur(${Math.round(p.blurBgRadius || 22)}px) brightness(0.74)`;
    }
  }

  function renderCueList() {
    const container = $('cueListContainer');
    container.innerHTML = '';
    const p = state.project;
    if (!p || !p.cues || p.cues.length === 0) {
      container.innerHTML = '<div class="muted-text" style="text-align:center;padding:24px;">هنوز زیرنویسی وجود ندارد. روی «+ خط جدید» بزنید.</div>';
      return;
    }

    for (const cue of p.cues) {
      const div = document.createElement('div');
      div.className = 'cue-item';
      div.dataset.cueId = cue.id;
      const sec = cue.secondaryText ? `<div class="cue-item-sec">${escapeHtml(cue.secondaryText)}</div>` : '';
      div.innerHTML = `
        <div class="cue-item-head">
          <span>${formatTime(cue.startMs)} → ${formatTime(cue.endMs)}</span>
          <button class="btn btn-xs btn-surface" data-edit>✎ ویرایش</button>
        </div>
        <div class="cue-item-text">${escapeHtml(cueFullText(cue))}</div>
        ${sec}`;

      div.addEventListener('click', (e) => {
        seekToMs(cue.startMs + 20);
        if (e.target.closest('[data-edit]')) {
          openCueEditDialog(cue.id);
        }
      });
      div.addEventListener('dblclick', () => openCueEditDialog(cue.id));
      container.appendChild(div);
    }
  }

  // ==================== STAGE LAYOUT & 60FPS RENDER LOOP ====================
  function layoutStageFrame() {
    const p = state.project;
    if (!p) return;
    const outer = $('stageOuter');
    const frame = $('stageFrame');
    const availW = Math.max(120, outer.clientWidth - 32);
    const availH = Math.max(120, outer.clientHeight - 32);

    const ar = state.boot.constants.ASPECT_RATIOS.find((a) => a.id === p.aspectRatio);
    const frameRatio = ar && ar.w && ar.h
      ? ar.w / ar.h
      : Math.max(0.35, Math.min(2.8, (p.videoWidth || 1080) / (p.videoHeight || 1920)));

    let stageW, stageH;
    if (availW / availH > frameRatio) {
      stageH = availH;
      stageW = stageH * frameRatio;
    } else {
      stageW = availW;
      stageH = stageW / frameRatio;
    }

    frame.style.width = `${Math.round(stageW)}px`;
    frame.style.height = `${Math.round(stageH)}px`;

    // For BLUR_BG mode, constrain foreground video clip cleanly to source aspect ratio so zoom stays clipped!
    const clipEl = $('stageVideoClip');
    if (p.aspectRatio !== 'ORIGINAL' && p.frameFitMode === 'BLUR_BG' && !p.isAudioOnly) {
      const srcRatio = Math.max(0.35, Math.min(2.8, (p.videoWidth || 1080) / (p.videoHeight || 1920)));
      let fgW, fgH;
      if (stageW / stageH > srcRatio) {
        fgH = stageH;
        fgW = fgH * srcRatio;
      } else {
        fgW = stageW;
        fgH = fgW / srcRatio;
      }
      clipEl.style.inset = 'auto';
      clipEl.style.left = `${Math.round((stageW - fgW) / 2)}px`;
      clipEl.style.top = `${Math.round((stageH - fgH) / 2)}px`;
      clipEl.style.width = `${Math.round(fgW)}px`;
      clipEl.style.height = `${Math.round(fgH)}px`;
    } else {
      clipEl.style.inset = '0';
      clipEl.style.width = '100%';
      clipEl.style.height = '100%';
    }

    const canvas = $('subtitleCanvas');
    const dpr = Math.min(2, window.devicePixelRatio || 1);
    canvas.width = Math.max(2, Math.round(stageW * dpr));
    canvas.height = Math.max(2, Math.round(stageH * dpr));
  }

  function startRenderLoop() {
    stopRenderLoop();
    const tick = () => {
      const p = state.project;
      if (!p) return;

      const video = $('previewVideo');
      if (!video.paused && !video.ended) {
        state.isPlaying = true;
        let posMs = Math.round(video.currentTime * 1000);
        if (isProjectTrimmed(p)) {
          const ts = p.trimStartMs || 0;
          const te = effectiveTrimEndMs(p);
          if (posMs < ts || posMs >= te) {
            video.currentTime = ts / 1000;
            posMs = ts;
          }
        }
        state.currentPosMs = posMs;
      } else {
        state.isPlaying = false;
      }

      $('btnPlayPause').textContent = state.isPlaying ? '❚❚' : '▶';
      $('timeCurrent').textContent = formatTime(state.currentPosMs);

      renderPreviewCanvas();
      if (p.isAudioOnly) drawAudioStageWave();
      drawTimeline();

      // Highlight active cue item in list without rebuilding DOM
      const activeCue = R.findActiveCue(p.cues, state.currentPosMs);
      const activeId = activeCue ? activeCue.id : null;
      document.querySelectorAll('.cue-item').forEach((el) => {
        el.classList.toggle('active', el.dataset.cueId === activeId);
      });

      state.rafId = requestAnimationFrame(tick);
    };
    state.rafId = requestAnimationFrame(tick);
  }

  function stopRenderLoop() {
    if (state.rafId) {
      cancelAnimationFrame(state.rafId);
      state.rafId = null;
    }
  }

  function renderPreviewCanvas() {
    const p = state.project;
    if (!p) return;
    const canvas = $('subtitleCanvas');
    const ctx = canvas.getContext('2d');
    const w = canvas.width;
    const h = canvas.height;
    const fallbackCue = !state.isPlaying ? R.findNearestCue(p.cues, state.currentPosMs) : null;

    const hit = R.drawSubtitleFrame(ctx, w, h, state.currentPosMs, p.cues, p.styleConfig, {
      previewFallbackCue: fallbackCue
    });
    state.lastHit = hit;

    // Interactive CapCut-style dashed selection border when paused or dragging
    if (hit && (!state.isPlaying || state.draggingSub)) {
      const b = hit.bounds;
      const pad = 10;
      ctx.save();
      ctx.strokeStyle = state.draggingSub ? 'rgba(255, 212, 59, 0.92)' : 'rgba(255, 255, 255, 0.72)';
      ctx.lineWidth = 2;
      ctx.setLineDash([8, 6]);
      ctx.strokeRect(
        Math.max(4, b.left - pad),
        Math.max(4, b.top - pad),
        Math.min(w - 8, b.right - b.left + pad * 2),
        Math.min(h - 8, b.bottom - b.top + pad * 2)
      );
      ctx.restore();
    }

    // Yellow vertical magnetic center snap line while dragging
    if (state.draggingSub && state.snapCenterActive) {
      ctx.save();
      ctx.strokeStyle = 'rgba(255, 212, 59, 0.85)';
      ctx.lineWidth = 2;
      ctx.setLineDash([10, 8]);
      ctx.beginPath();
      ctx.moveTo(w / 2, 0);
      ctx.lineTo(w / 2, h);
      ctx.stroke();
      ctx.restore();
    }
  }

  function drawAudioStageWave() {
    const p = state.project;
    if (!p || !p.isAudioOnly) return;
    const canvas = $('audioStageWaveCanvas');
    const rect = canvas.getBoundingClientRect();
    if (rect.width < 10 || rect.height < 10) return;
    if (canvas.width !== Math.round(rect.width)) canvas.width = Math.round(rect.width);
    if (canvas.height !== Math.round(rect.height)) canvas.height = Math.round(rect.height);

    const ctx = canvas.getContext('2d');
    const w = canvas.width;
    const h = canvas.height;
    ctx.clearRect(0, 0, w, h);

    const peaks = p.waveformPeaks && p.waveformPeaks.length > 0 ? p.waveformPeaks : new Array(60).fill(0.25);
    const barCount = 44;
    const frac = Math.max(0, Math.min(1, state.currentPosMs / Math.max(1, p.durationMs)));
    const centerPeak = Math.floor(frac * (peaks.length - 1));
    const step = w / barCount;
    const barW = step * 0.56;
    const grad = ctx.createLinearGradient(0, 0, w, 0);
    grad.addColorStop(0, '#FF5733');
    grad.addColorStop(0.5, '#FFD43B');
    grad.addColorStop(1, '#FF2E7E');
    ctx.fillStyle = grad;

    for (let i = 0; i < barCount; i++) {
      const idx = Math.max(0, Math.min(peaks.length - 1, centerPeak + (i - Math.floor(barCount / 2))));
      const amp = peaks[idx] || 0.12;
      const bh = Math.max(8, amp * h * 0.85);
      const x = i * step + (step - barW) / 2;
      const y = (h - bh) / 2;
      ctx.beginPath();
      ctx.roundRect(x, y, barW, bh, barW / 2);
      ctx.fill();
    }
  }

  // ==================== MULTI-TRACK ZOOMABLE TIMELINE ====================
  function drawTimeline() {
    const p = state.project;
    if (!p) return;
    const scrollEl = $('timelineScroll');
    const trackEl = $('timelineTrack');
    const canvas = $('timelineCanvas');

    const baseW = Math.max(300, scrollEl.clientWidth - 2);
    const trackW = Math.round(baseW * state.timelineZoom);
    const trackH = Math.max(64, scrollEl.clientHeight - 2);

    trackEl.style.width = `${trackW}px`;
    if (canvas.width !== trackW) canvas.width = trackW;
    if (canvas.height !== trackH) canvas.height = trackH;

    const ctx = canvas.getContext('2d');
    ctx.clearRect(0, 0, trackW, trackH);

    const dur = Math.max(1, p.durationMs || 1);

    // 1. Audio Waveform Track (lower half)
    const peaks = p.waveformPeaks || [];
    if (peaks.length > 0) {
      const stepX = trackW / peaks.length;
      const barW = Math.max(1.5, stepX * 0.62);
      const waveCenter = trackH * 0.72;
      const maxH = trackH * 0.44;
      ctx.fillStyle = 'rgba(56, 189, 248, 0.34)';
      for (let i = 0; i < peaks.length; i++) {
        const bh = Math.max(3, (peaks[i] || 0.08) * maxH);
        ctx.fillRect(i * stepX, waveCenter - bh / 2, barW, bh);
      }
    }

    // 2. Subtitle Cue Blocks (upper track)
    for (const cue of p.cues || []) {
      const x1 = (cue.startMs / dur) * trackW;
      const x2 = (cue.endMs / dur) * trackW;
      const bw = Math.max(6, x2 - x1);
      const isAct = state.currentPosMs >= cue.startMs && state.currentPosMs <= cue.endMs;
      ctx.fillStyle = isAct ? 'rgba(255, 87, 51, 0.88)' : 'rgba(51, 65, 85, 0.78)';
      ctx.beginPath();
      ctx.roundRect(x1, 7, bw, trackH * 0.38, 5);
      ctx.fill();

      if (bw > 44) {
        ctx.save();
        ctx.beginPath();
        ctx.rect(x1 + 3, 7, bw - 6, trackH * 0.38);
        ctx.clip();
        ctx.fillStyle = '#fff';
        ctx.font = '700 11px "Zirnevis_VAZIRMATN_BOLD", sans-serif';
        ctx.textAlign = 'right';
        ctx.textBaseline = 'middle';
        ctx.fillText(cueFullText(cue), x1 + bw - 5, 7 + trackH * 0.19);
        ctx.restore();
      }
    }

    // 3. Trimmed-out shaded regions
    const tStart = p.trimStartMs || 0;
    const tEnd = effectiveTrimEndMs(p);
    if (tStart > 50) {
      const cutX = (tStart / dur) * trackW;
      ctx.fillStyle = 'rgba(4, 6, 12, 0.72)';
      ctx.fillRect(0, 0, cutX, trackH);
      ctx.fillStyle = '#38BDF8';
      ctx.fillRect(cutX - 1.5, 0, 3, trackH);
    }
    if (tEnd > 0 && tEnd < dur - 50) {
      const cutX = (tEnd / dur) * trackW;
      ctx.fillStyle = 'rgba(4, 6, 12, 0.72)';
      ctx.fillRect(cutX, 0, trackW - cutX, trackH);
      ctx.fillStyle = '#38BDF8';
      ctx.fillRect(cutX - 1.5, 0, 3, trackH);
    }

    // 4. Crisp White Playhead
    const px = Math.max(2, Math.min(trackW - 2, (state.currentPosMs / dur) * trackW));
    ctx.strokeStyle = '#ffffff';
    ctx.lineWidth = 2.5;
    ctx.beginPath();
    ctx.moveTo(px, 0);
    ctx.lineTo(px, trackH);
    ctx.stroke();
    ctx.fillStyle = '#ffffff';
    ctx.beginPath();
    ctx.arc(px, 6, 5, 0, Math.PI * 2);
    ctx.fill();
  }

  function seekToMs(ms) {
    if (!state.project) return;
    const clamped = Math.max(0, Math.min(state.project.durationMs || 0, Math.round(ms)));
    state.currentPosMs = clamped;
    const video = $('previewVideo');
    if (video.readyState >= 1) {
      video.currentTime = clamped / 1000;
    }
  }

  function togglePlayPause() {
    const video = $('previewVideo');
    if (video.paused || video.ended) {
      video.play().catch(() => {});
    } else {
      video.pause();
    }
  }

  // ==================== ON-CANVAS QUICK CUE EDITOR ====================
  function openCueEditDialog(cueId) {
    const p = state.project;
    if (!p) return;
    const cue = (p.cues || []).find((c) => c.id === cueId);
    if (!cue) return;

    $('previewVideo').pause();
    state.editingCueId = cueId;
    state.selectedWordId = null;

    $('cueEditTimeBadge').textContent = `${formatTime(cue.startMs)} - ${formatTime(cue.endMs)}`;
    $('inpCueFullText').value = cueFullText(cue);
    $('inpCueSecondary').value = cue.secondaryText || '';
    $('cueStartLabel').textContent = formatTime(cue.startMs);
    $('cueEndLabel').textContent = formatTime(cue.endMs);
    renderCueEditWordChips(cue);
    syncCueCustomPosButtons(cue);

    $('dlgCueEdit').showModal();
  }

  function renderCueEditWordChips(cue) {
    const wrap = $('cueWordsChips');
    wrap.innerHTML = '';
    for (const w of cue.words || []) {
      const btn = document.createElement('button');
      btn.type = 'button';
      btn.className = `word-chip ${w.id === state.selectedWordId ? 'selected' : ''}`;
      if (w.emphasisColor) btn.style.color = w.emphasisColor;
      btn.textContent = w.text;
      btn.addEventListener('click', () => {
        state.selectedWordId = state.selectedWordId === w.id ? null : w.id;
        renderCueEditWordChips(cue);
      });
      wrap.appendChild(btn);
    }

    const selWord = (cue.words || []).find((w) => w.id === state.selectedWordId);
    const box = $('wordEmphasisBox');
    if (!selWord) {
      box.classList.add('hidden');
      return;
    }
    box.classList.remove('hidden');
    $('wordEmphasisTitle').textContent = `تأکید روی «${selWord.text}»`;
    $('chkWordBig').checked = (selWord.emphasisScale || 1) > 1.05;

    const sw = $('wordColorSwatches');
    sw.innerHTML = '';
    for (const col of WORD_SWATCHES) {
      const s = document.createElement('button');
      s.type = 'button';
      s.className = `swatch ${selWord.emphasisColor === col ? 'active' : ''}`;
      s.style.background = col || '#1f263b';
      s.textContent = col ? '' : '×';
      s.addEventListener('click', () => {
        mutateProject((p) => {
          const targetCue = p.cues.find((c) => c.id === state.editingCueId);
          const tw = targetCue && targetCue.words.find((x) => x.id === selWord.id);
          if (tw) tw.emphasisColor = col;
        });
        const updated = state.project.cues.find((c) => c.id === state.editingCueId);
        if (updated) renderCueEditWordChips(updated);
      });
      sw.appendChild(s);
    }
  }

  function syncCueCustomPosButtons(cue) {
    document.querySelectorAll('#cueCustomPosRow .seg-opt').forEach((btn) => {
      const v = btn.dataset.cy;
      const active = v === 'default'
        ? cue.customPositionY == null
        : cue.customPositionY != null && Math.abs(cue.customPositionY - Number(v)) < 0.08;
      btn.classList.toggle('active', active);
    });
  }

  // ==================== PRO EXPORT STUDIO (STREAMING WYSIWYG CANVAS -> FFMPEG) ====================
  function openExportDialog() {
    if (!state.project) return;
    $('previewVideo').pause();
    const p = state.project;

    // Default export mode for audio-only vs video
    if (p.isAudioOnly && state.exportMode === 'BURNED_VIDEO') {
      state.exportMode = 'ALPHA_MOV';
    }

    $('exportSetupView').classList.remove('hidden');
    $('exportProgressView').classList.add('hidden');
    $('exportSuccessView').classList.add('hidden');

    renderExportModeCards();
    updateExportSummary();
    $('dlgExport').showModal();
  }

  function renderExportModeCards() {
    const wrap = $('exportModeCards');
    wrap.innerHTML = '';
    const modes = state.project && state.project.isAudioOnly
      ? state.boot.constants.EXPORT_MODES.filter((m) => m.id !== 'BURNED_VIDEO')
      : state.boot.constants.EXPORT_MODES;

    for (const m of modes) {
      const btn = document.createElement('button');
      btn.type = 'button';
      btn.className = `export-mode-card ${state.exportMode === m.id ? 'active' : ''}`;
      btn.innerHTML = `<b>${m.persianTitle}</b><small>${m.desc}</small>`;
      btn.addEventListener('click', () => {
        state.exportMode = m.id;
        renderExportModeCards();
        updateExportSummary();
      });
      wrap.appendChild(btn);
    }
  }

  function updateExportSummary() {
    const p = state.project;
    if (!p) return;
    const dims = computeOutputDims(p.videoWidth, p.videoHeight, p.aspectRatio, $('selExportQuality').value);
    $('exportDimPreview').textContent = `ابعاد خروجی: ${R.toPersianDigits(dims.width)} × ${R.toPersianDigits(dims.height)}`;
    const encName = state.exportMode === 'ALPHA_MOV'
      ? 'Apple ProRes 4444 (شفاف واقعی Alpha)'
      : state.exportMode === 'ALPHA_WEBM'
        ? 'VP9 Alpha (شفاف سبک)'
        : state.hwEncoder.label;
    $('exportEncoderPreview').textContent = `انکودر: ${encName}`;
  }

  function canvasToPngUint8Array(canvas) {
    return new Promise((resolve, reject) => {
      canvas.toBlob((blob) => {
        if (!blob) return reject(new Error('PNG render failed'));
        blob.arrayBuffer().then((ab) => resolve(new Uint8Array(ab)), reject);
      }, 'image/png');
    });
  }

  async function runVideoExportFlow() {
    const p = state.project;
    if (!p || state.exportRunning) return;

    const qualityId = $('selExportQuality').value;
    const fpsChoice = $('selExportFps').value;
    const bitrateQuality = $('selExportBitrate').value;
    const mode = state.exportMode;

    const ext = mode === 'ALPHA_MOV' ? 'mov' : mode === 'ALPHA_WEBM' ? 'webm' : 'mp4';
    const filterName = mode === 'ALPHA_MOV'
      ? 'ویدیوی شفاف ProRes 4444 (*.mov)'
      : mode === 'ALPHA_WEBM'
        ? 'ویدیوی شفاف WebM (*.webm)'
        : 'ویدیوی استاندارد MP4 (*.mp4)';

    const safeTitle = (p.title || 'Zirnevis').replace(/[\\/:*?"<>|\s]+/g, '_').slice(0, 40);
    const defaultName = `${safeTitle}_${mode.toLowerCase()}.${ext}`;
    const outputPath = await api.saveFile({ defaultName, filters: [{ name: filterName, extensions: [ext] }] });
    if (!outputPath) return;

    state.exportRunning = true;
    state.exportCancelled = false;
    $('exportSetupView').classList.add('hidden');
    $('exportSuccessView').classList.add('hidden');
    $('exportProgressView').classList.remove('hidden');
    $('exportPctLabel').textContent = '۰٪';
    $('exportBarFill').style.width = '0%';
    $('exportStatusTitle').textContent = 'در حال رندر فریم‌های زیرنویس با کیفیت استودیویی...';
    $('exportStatusDetail').textContent = 'آماده‌سازی موتور FFmpeg...';

    const executeAttempt = async (forceCpuX264) => {
      const meta = await api.beginVideoExport({
        project: p,
        qualityId,
        exportMode: mode,
        fpsChoice,
        bitrateQuality,
        outputPath,
        forceCpuX264
      });

      const offCanvas = document.createElement('canvas');
      offCanvas.width = meta.ovW;
      offCanvas.height = meta.ovH;
      const ctx = offCanvas.getContext('2d');

      // Shift cues to match trim window
      const trimStart = meta.trimStartMs || 0;
      const trimDur = meta.exportDurationMs;
      const exportCues = (p.cues || []).map((c) => {
        if (c.endMs <= trimStart || c.startMs >= trimStart + trimDur) return null;
        const words = (c.words || [])
          .filter((w) => w.endMs > trimStart && w.startMs < trimStart + trimDur)
          .map((w) => ({
            ...w,
            startMs: Math.max(0, w.startMs - trimStart),
            endMs: Math.max(40, Math.min(trimDur, w.endMs - trimStart))
          }));
        if (words.length === 0) return null;
        return { ...c, words, startMs: words[0].startMs, endMs: words[words.length - 1].endMs };
      }).filter(Boolean);

      const solidBg = mode === 'GREEN_SCREEN'
        ? '#00FF00'
        : mode === 'BLACK_SCREEN'
          ? '#000000'
          : null;

      let prevSig = null;
      let pendingRepeat = 0;
      let pendingPng = null;

      const flushPending = async () => {
        if (pendingRepeat <= 0) return;
        await api.pushExportFrame(pendingPng, pendingRepeat);
        pendingPng = null;
        pendingRepeat = 0;
      };

      const total = meta.totalFrames;
      for (let f = 0; f < total; f++) {
        if (state.exportCancelled) throw new Error('خروجی لغو شد');
        const timeMs = (f / meta.fps) * 1000;
        const sig = R.computeFrameSignature(timeMs, exportCues, p.styleConfig, solidBg);

        if (sig === prevSig && pendingRepeat < 60) {
          pendingRepeat++;
        } else {
          await flushPending();
          R.drawSubtitleFrame(ctx, meta.ovW, meta.ovH, timeMs, exportCues, p.styleConfig, {
            previewFallbackCue: null,
            solidBgColor: solidBg
          });
          pendingPng = await canvasToPngUint8Array(offCanvas);
          pendingRepeat = 1;
          prevSig = sig;
        }

        if (f % 15 === 0) {
          $('exportStatusDetail').textContent = `فریم ${R.toPersianDigits(f + 1)} از ${R.toPersianDigits(total)} • ${meta.outW}×${meta.outH} (${meta.fps}fps)`;
        }
      }

      await flushPending();
      $('exportStatusTitle').textContent = 'در حال نهایی‌سازی فایل ویدیویی...';
      return await api.finishVideoExport();
    };

    try {
      let res;
      try {
        res = await executeAttempt(false);
      } catch (firstErr) {
        if (state.exportCancelled || mode === 'ALPHA_MOV' || mode === 'ALPHA_WEBM' || state.hwEncoder.id === 'libx264') {
          throw firstErr;
        }
        // Automatic rock-solid CPU libx264 retry if GPU encoder rejects exotic frame dimensions!
        $('exportStatusTitle').textContent = 'تغییر خودکار به انکودر فوق‌سازگار x264...';
        res = await executeAttempt(true);
      }

      state.lastExportResult = res;
      $('exportProgressView').classList.add('hidden');
      $('exportSuccessView').classList.remove('hidden');
      $('exportSuccessMeta').textContent = `${res.outputPath}\nابعاد ${R.toPersianDigits(res.width)}×${R.toPersianDigits(res.height)} • ${formatMb(res.sizeBytes)} مگابایت • ${res.encoderLabel}`;
    } catch (err) {
      $('exportProgressView').classList.add('hidden');
      $('exportSetupView').classList.remove('hidden');
      if (!state.exportCancelled) {
        showToast(`خطا در خروجی: ${err.message || 'لطفاً کیفیت ۱۰۸۰p را امتحان کنید'}`, 5500);
      } else {
        showToast('رندر لغو شد');
      }
    } finally {
      state.exportRunning = false;
    }
  }

  // ==================== NVIDIA CUDA GPU TURBO DIALOG ====================
  async function openGpuTurboDialog(forceRefresh = false) {
    state.gpuTurbo = await api.getGpuStatus(forceRefresh);
    renderHomeHeader();
    renderGpuTurboDialog();
    if (!$('dlgGpuTurbo').open) $('dlgGpuTurbo').showModal();
  }

  function renderGpuTurboDialog() {
    const g = state.gpuTurbo;
    if (!g) return;

    const sum = $('gpuHardwareSummary');
    if (g.hasNvidia && g.primaryGpu) {
      const vramTxt = g.primaryGpu.vramMb > 0
        ? `${R.toPersianDigits((g.primaryGpu.vramMb / 1024).toFixed(1))} گیگابایت`
        : 'تشخیص خودکار';
      const drvTxt = g.primaryGpu.driverVersion
        ? `نسخه ${g.primaryGpu.driverVersion}`
        : 'نصب‌شده';
      const whisperStatus = g.active
        ? '<span style="color:#4ade80;">🚀 توربو NVIDIA CUDA فعال</span>'
        : g.installed
          ? '<span style="color:#fde047;">نصب‌شده (فعلاً خاموش)</span>'
          : '<span style="color:var(--cyan);">⚙️ CPU OpenBLAS (آماده ارتقا به CUDA)</span>';

      sum.innerHTML = `
        <div class="row-between">
          <b style="font-size:14.5px;color:#fff;">🎮 ${escapeHtml(g.primaryGpu.name)}</b>
          <span class="pill ${g.active ? 'pill-gpu-turbo' : 'pill-gpu-ready'}">${g.active ? 'CUDA فعال' : 'NVIDIA شناسایی شد'}</span>
        </div>
        <div class="gpu-summary-grid">
          <div class="gpu-stat-box"><small>حافظه گرافیکی (VRAM) / درایور</small><b>${vramTxt} • ${escapeHtml(drvTxt)}</b></div>
          <div class="gpu-stat-box"><small>شتاب‌دهنده رندر خروجی ویدیو</small><b>⚡ ${escapeHtml((g.hwEncoder && g.hwEncoder.label) || 'NVENC')}</b></div>
          <div class="gpu-stat-box" style="grid-column:1/-1;"><small>موتور هوش مصنوعی تشخیص گفتار (Whisper)</small><b>${whisperStatus}</b></div>
        </div>`;
    } else {
      sum.innerHTML = `
        <div class="row-between">
          <b style="font-size:14px;color:#fff;">⚙️ کارت گرافیک NVIDIA روی این سیستم شناسایی نشد</b>
          <span class="pill pill-info">حالت بهینه CPU</span>
        </div>
        <div class="muted-text" style="line-height:1.7;">
          موتور <b>OpenBLAS چند‌هسته‌ای</b> برای پردازنده شما و انکودر <b>${escapeHtml((g.hwEncoder && g.hwEncoder.label) || 'x264 CPU')}</b> برای رندر خروجی به‌طور کامل فعال و بدون نیاز به تنظیم اضافه است.
          (توربوی CUDA فقط مخصوص کارت‌های گرافیک NVIDIA GeForce / RTX / Quadro است.)
        </div>`;
    }

    // Active control box when installed
    const ctrl = $('gpuActiveControlCard');
    ctrl.classList.toggle('hidden', !g.installed);
    if (g.installed) {
      $('chkGpuTurboEnabled').checked = g.enabledInSettings !== false;
      const sizeMb = g.installedSizeBytes > 0 ? R.toPersianDigits(Math.round(g.installedSizeBytes / 1_000_000)) : '—';
      const varLabel = g.installedVariant === 'cuda118' ? 'CUDA 11.8' : 'CUDA 12.4';
      $('gpuInstalledMeta').textContent = `بسته رسمی ${varLabel} (${g.installedVersion || 'b5907'}) نصب‌شده (${sizeMb} مگابایت روی دیسک) — ۵ تا ۱۵ برابر سریع‌تر از CPU`;

      const devRow = $('gpuDeviceRow');
      if (g.gpus && g.gpus.length > 1) {
        devRow.classList.remove('hidden');
        const sel = $('selGpuDevice');
        sel.innerHTML = '';
        for (const dev of g.gpus) {
          const opt = document.createElement('option');
          opt.value = String(dev.index);
          opt.textContent = `GPU #${dev.index}: ${dev.name}${dev.vramMb ? ` (${(dev.vramMb / 1024).toFixed(1)} GB)` : ''}`;
          if (Number(g.deviceIndex) === Number(dev.index)) opt.selected = true;
          sel.appendChild(opt);
        }
      } else {
        devRow.classList.add('hidden');
      }
    }

    // Variants list
    const wrap = $('gpuVariantsContainer');
    wrap.innerHTML = '';
    const dl = g.downloadState || { status: 'idle' };
    const isBusy = dl.status === 'downloading' || dl.status === 'extracting' || dl.status === 'verifying';

    for (const v of (g.variants || [])) {
      const isThisInstalled = g.installed && g.installedVariant === v.id;
      const isRec = g.recommendedVariant === v.id;
      const isThisDl = dl.status === 'downloading' && dl.variantId === v.id;
      const isThisStage = (dl.status === 'extracting' || dl.status === 'verifying') && dl.variantId === v.id;

      const card = document.createElement('div');
      card.className = `model-card ${isThisInstalled ? 'installed active-model' : ''}`;

      let actionHtml = '';
      if (isThisDl) {
        const pct = dl.totalBytes > 0 ? Math.round((dl.downloadedBytes / dl.totalBytes) * 100) : 0;
        const speedMb = (dl.speedBytesPerSec / 1_000_000).toFixed(1);
        actionHtml = `
          <div class="progress-bar-wrap"><div class="progress-bar-fill" style="width:${pct}%"></div></div>
          <div class="row-between">
            <span class="muted-text">${formatMb(dl.downloadedBytes)} از ${formatMb(dl.totalBytes)} مگابایت (${R.toPersianDigits(speedMb)} MB/s)</span>
            <button class="btn btn-xs btn-danger" data-cancel-gpu>توقف</button>
          </div>`;
      } else if (isThisStage) {
        actionHtml = `
          <div class="progress-bar-wrap"><div class="progress-bar-fill" style="width:100%"></div></div>
          <span class="val-cyan">${escapeHtml(dl.detail || 'در حال استخراج و بررسی سلامت CUDA...')}</span>`;
      } else if (isThisInstalled) {
        actionHtml = `<span style="color:var(--green);font-size:12px;font-weight:700;">✓ این نسخه هم‌اکنون نصب و آماده است</span>`;
      } else {
        const btnDisabled = isBusy || !g.hasNvidia;
        const btnText = !g.hasNvidia
          ? 'نیازمند کارت گرافیک NVIDIA'
          : `⬇ دانلود و نصب خودکار (${R.toPersianDigits(v.sizeMb)} مگابایت)`;
        actionHtml = `<button class="btn ${isRec ? 'btn-primary' : 'btn-surface'} btn-sm" data-install-gpu="${v.id}" ${btnDisabled ? 'disabled' : ''}>${btnText}</button>`;
      }

      card.innerHTML = `
        <div class="row-between">
          <div><b>${escapeHtml(v.title)}</b></div>
          <div class="row-gap-sm">
            <span class="pill pill-info">${R.toPersianDigits(v.sizeMb)} مگ</span>
            ${isRec ? '<span class="badge-desktop">پیشنهادی برای درایور شما</span>' : `<span class="badge-desktop">${escapeHtml(v.badge)}</span>`}
          </div>
        </div>
        <div class="muted-text">${escapeHtml(v.description)}</div>
        ${actionHtml}`;

      const btnInst = card.querySelector('[data-install-gpu]');
      if (btnInst) {
        btnInst.addEventListener('click', async () => {
          try {
            state.gpuTurbo = await api.installGpuTurbo(v.id);
            state.settings.useWhisperGpu = true;
            state.transcribeOpts.useWhisperGpu = true;
            renderHomeHeader();
            renderGpuTurboDialog();
            if ($('dlgPreTranscribe').open) syncPreTranscribeUi();
            showToast('🚀 توربوی NVIDIA CUDA با موفقیت نصب و فعال شد!', 4500);
          } catch (err) {
            state.gpuTurbo = await api.getGpuStatus(false);
            renderHomeHeader();
            renderGpuTurboDialog();
            showToast(err.message || 'خطا در نصب موتور CUDA', 5000);
          }
        });
      }

      const btnCancel = card.querySelector('[data-cancel-gpu]');
      if (btnCancel) {
        btnCancel.addEventListener('click', async () => {
          state.gpuTurbo = await api.cancelGpuInstall();
          renderGpuTurboDialog();
        });
      }

      wrap.appendChild(card);
    }
  }

  // ==================== MODELS DIALOG ====================
  async function openModelsDialog() {
    state.modelCatalog = await api.getModelStatus();
    renderModelsDialog();
    $('dlgModels').showModal();
  }

  function renderModelsDialog() {
    const wrap = $('modelsListContainer');
    wrap.innerHTML = '';
    const cat = state.modelCatalog;
    if (!cat) return;

    const dl = cat.downloadState || { status: 'idle' };
    for (const m of cat.models) {
      const isAct = cat.activeModel && cat.activeModel.id === m.id;
      const isDl = dl.status === 'downloading' && dl.modelId === m.id;
      const isVer = dl.status === 'verifying' && dl.modelId === m.id;

      const card = document.createElement('div');
      card.className = `model-card ${m.installed ? 'installed' : ''} ${isAct ? 'active-model' : ''}`;

      let actionHtml = '';
      if (isDl) {
        const pct = dl.totalBytes > 0 ? Math.round((dl.downloadedBytes / dl.totalBytes) * 100) : 0;
        const speedMb = (dl.speedBytesPerSec / 1_000_000).toFixed(1);
        actionHtml = `
          <div class="progress-bar-wrap"><div class="progress-bar-fill" style="width:${pct}%"></div></div>
          <div class="row-between">
            <span class="muted-text">${formatMb(dl.downloadedBytes)} از ${formatMb(dl.totalBytes)} مگابایت (${R.toPersianDigits(speedMb)} MB/s)</span>
            <button class="btn btn-xs btn-danger" data-cancel-dl>توقف</button>
          </div>`;
      } else if (isVer) {
        actionHtml = `<span class="val-cyan">در حال بررسی سلامت فایل (SHA-256)...</span>`;
      } else if (m.installed) {
        actionHtml = `
          <div class="row-between">
            <span style="color:var(--green);font-size:12px;font-weight:700;">${isAct ? '✓ مدل فعال فعلی' : '✓ نصب‌شده و آماده'}</span>
            <div class="row-gap-sm">
              ${!isAct ? '<button class="btn btn-xs btn-cyan" data-select>انتخاب به‌عنوان مدل فعال</button>' : ''}
              <button class="btn btn-xs btn-danger" data-delete>حذف</button>
            </div>
          </div>`;
      } else {
        actionHtml = `<button class="btn btn-primary btn-sm" data-download ${dl.status === 'downloading' ? 'disabled' : ''}>⬇ دانلود یک‌باره (${R.toPersianDigits(m.sizeMb)} مگابایت)</button>`;
      }

      card.innerHTML = `
        <div class="row-between">
          <div><b>${escapeHtml(m.persianName)}</b></div>
          <div class="row-gap-sm">
            <span class="pill pill-info">${R.toPersianDigits(m.sizeMb)} مگ</span>
            <span class="badge-desktop">${escapeHtml(m.badge)}</span>
          </div>
        </div>
        <div class="muted-text">${escapeHtml(m.description)}</div>
        ${actionHtml}`;

      const btnDl = card.querySelector('[data-download]');
      if (btnDl) {
        btnDl.addEventListener('click', async () => {
          try {
            state.modelCatalog = await api.downloadModel(m.id);
            renderHomeHeader();
            renderModelsDialog();
            showToast(`مدل «${m.persianName}» آماده شد!`);
          } catch (err) {
            state.modelCatalog = await api.getModelStatus();
            renderModelsDialog();
            showToast(err.message || 'خطا در دانلود مدل', 4500);
          }
        });
      }
      const btnCancel = card.querySelector('[data-cancel-dl]');
      if (btnCancel) {
        btnCancel.addEventListener('click', async () => {
          state.modelCatalog = await api.cancelModelDownload();
          renderModelsDialog();
        });
      }
      const btnSel = card.querySelector('[data-select]');
      if (btnSel) {
        btnSel.addEventListener('click', async () => {
          state.modelCatalog = await api.selectModel(m.id);
          renderHomeHeader();
          renderModelsDialog();
          showToast('مدل فعال تغییر کرد');
        });
      }
      const btnDel = card.querySelector('[data-delete]');
      if (btnDel) {
        btnDel.addEventListener('click', async () => {
          const ok = await openConfirmDialog('حذف مدل آفلاین', `مدل «${m.persianName}» از حافظه حذف شود؟`);
          if (ok) {
            state.modelCatalog = await api.deleteModel(m.id);
            renderHomeHeader();
            renderModelsDialog();
          }
        });
      }

      wrap.appendChild(card);
    }
  }

  // ==================== BATCH QUEUE DIALOG ====================
  function openBatchDialog() {
    renderBatchDialog();
    $('dlgBatch').showModal();
  }

  function renderBatchDialog() {
    const list = $('batchItemsList');
    list.innerHTML = '';
    const b = state.batchQueue;
    $('btnBatchStart').classList.toggle('hidden', b.isRunning);
    $('btnBatchCancel').classList.toggle('hidden', !b.isRunning);

    if (!b.items || b.items.length === 0) {
      list.innerHTML = '<div class="muted-text" style="text-align:center;padding:24px;">صف خالی است. روی «+ افزودن فایل‌ها» بزنید یا چند ویدیو را روی پنجره بکشید.</div>';
      return;
    }

    for (const item of b.items) {
      const card = document.createElement('div');
      card.className = 'batch-card';
      const pct = Math.round((item.progress || 0) * 100);
      const statusColor = item.status === 'done' ? 'var(--green)' : item.status === 'error' ? 'var(--red)' : 'var(--cyan)';
      card.innerHTML = `
        <div class="row-between">
          <b>${escapeHtml(item.fileName)}</b>
          <div class="row-gap-sm">
            <span style="font-size:12px;color:${statusColor};font-weight:700;">${R.toPersianDigits(pct)}٪</span>
            ${item.projectId ? '<button class="btn btn-xs btn-primary" data-open>باز کردن در ویرایشگر</button>' : ''}
            ${item.status !== 'running' ? '<button class="btn btn-xs btn-surface" data-rm>✕</button>' : ''}
          </div>
        </div>
        <div class="muted-text">${escapeHtml(item.detail || '')}</div>
        <div class="progress-bar-wrap"><div class="progress-bar-fill" style="width:${pct}%"></div></div>`;

      const openBtn = card.querySelector('[data-open]');
      if (openBtn) {
        openBtn.addEventListener('click', () => {
          $('dlgBatch').close();
          openProjectInEditor(item.projectId);
        });
      }
      const rmBtn = card.querySelector('[data-rm]');
      if (rmBtn) {
        rmBtn.addEventListener('click', async () => {
          state.batchQueue = await api.batchRemoveItem(item.id);
          updateBatchBadge();
          renderBatchDialog();
        });
      }
      list.appendChild(card);
    }
  }

  // ==================== VOCABULARY DIALOG ====================
  function renderVocabDialog() {
    const termsWrap = $('vocabTermsChips');
    termsWrap.innerHTML = '';
    for (const term of state.vocabulary.terms || []) {
      const chip = document.createElement('span');
      chip.className = 'word-chip';
      chip.innerHTML = `${escapeHtml(term)} <b style="margin-right:6px;color:var(--red);cursor:pointer;">×</b>`;
      chip.querySelector('b').addEventListener('click', async () => {
        state.vocabulary = await api.saveVocabulary({
          ...state.vocabulary,
          terms: state.vocabulary.terms.filter((t) => t !== term)
        });
        renderVocabDialog();
      });
      termsWrap.appendChild(chip);
    }

    const rulesWrap = $('vocabRulesList');
    rulesWrap.innerHTML = '';
    for (const rule of state.vocabulary.replacements || []) {
      const row = document.createElement('div');
      row.className = 'vocab-rule-row';
      row.innerHTML = `<span class="val-gold">${escapeHtml(rule.wrong)} ← ${escapeHtml(rule.correct)}</span><button class="btn btn-xs btn-danger">✕</button>`;
      row.querySelector('button').addEventListener('click', async () => {
        state.vocabulary = await api.saveVocabulary({
          ...state.vocabulary,
          replacements: state.vocabulary.replacements.filter((r) => r.wrong !== rule.wrong)
        });
        renderVocabDialog();
      });
      rulesWrap.appendChild(row);
    }
  }

  // ==================== GLOBAL EVENTS & INTERACTIONS ====================
  function bindGlobalEvents() {
    // Close buttons for native <dialog> modals
    document.querySelectorAll('[data-close]').forEach((btn) => {
      btn.addEventListener('click', () => $(btn.dataset.close).close());
    });

    // Global Drag & Drop anywhere in window!
    let dragCounter = 0;
    window.addEventListener('dragenter', (e) => {
      e.preventDefault();
      dragCounter++;
      $('dropOverlay').classList.remove('hidden');
    });
    window.addEventListener('dragleave', (e) => {
      e.preventDefault();
      dragCounter--;
      if (dragCounter <= 0) {
        dragCounter = 0;
        $('dropOverlay').classList.add('hidden');
      }
    });
    window.addEventListener('dragover', (e) => e.preventDefault());
    window.addEventListener('drop', (e) => {
      e.preventDefault();
      dragCounter = 0;
      $('dropOverlay').classList.add('hidden');
      const files = Array.from(e.dataTransfer.files || []);
      const paths = files.map((f) => api.getPathForFile(f)).filter(Boolean);
      if (paths.length > 0) handleIncomingFilePaths(paths);
    });

    // Home buttons
    $('btnPickVideo').addEventListener('click', async () => {
      const paths = await api.pickMedia({ multi: false, audioOnly: false });
      handleIncomingFilePaths(paths);
    });
    $('btnPickAudio').addEventListener('click', async () => {
      const paths = await api.pickMedia({ multi: false, audioOnly: true });
      handleIncomingFilePaths(paths);
    });
    $('btnPickBatch').addEventListener('click', async () => {
      const paths = await api.pickMedia({ multi: true, audioOnly: false });
      if (paths.length > 0) {
        state.batchQueue = await api.batchAddFiles(paths);
        updateBatchBadge();
        openBatchDialog();
      }
    });
    $('projectSearchInput').addEventListener('input', renderProjectsGrid);
    $('btnGpuTurbo').addEventListener('click', () => openGpuTurboDialog(false));
    $('btnOpenModels').addEventListener('click', openModelsDialog);
    $('btnOpenBatch').addEventListener('click', openBatchDialog);
    $('btnOpenVocab').addEventListener('click', () => {
      renderVocabDialog();
      $('dlgVocab').showModal();
    });
    $('btnOpenGuide').addEventListener('click', () => $('dlgGuide').showModal());
    $('btnEditorGuide').addEventListener('click', () => $('dlgGuide').showModal());

    // Pre-transcribe dialog controls
    document.querySelectorAll('[data-acc]').forEach((b) => {
      b.addEventListener('click', () => {
        state.transcribeOpts.accuracyMode = b.dataset.acc;
        syncPreTranscribeUi();
      });
    });
    document.querySelectorAll('[data-wstyle]').forEach((b) => {
      b.addEventListener('click', () => {
        state.transcribeOpts.writingStyle = b.dataset.wstyle;
        syncPreTranscribeUi();
      });
    });
    $('chkOptFillers').addEventListener('change', (e) => { state.transcribeOpts.removeFillers = e.target.checked; });
    $('chkOptDenoiser').addEventListener('change', (e) => { state.transcribeOpts.enableDenoiser = e.target.checked; });
    $('chkOptDtw').addEventListener('change', (e) => { state.transcribeOpts.useDtwWordSync = e.target.checked; });
    $('chkOptTranslateEn').addEventListener('change', (e) => {
      state.transcribeOpts.translateToEnglish = e.target.checked;
      syncPreTranscribeUi();
    });
    $('chkOptUseGpu').addEventListener('change', (e) => {
      state.transcribeOpts.useWhisperGpu = e.target.checked;
    });
    $('btnOpenGpuFromTranscribe').addEventListener('click', () => {
      openGpuTurboDialog(false);
    });
    $('btnStartTranscribeConfirm').addEventListener('click', runSingleTranscription);
    $('btnCancelTranscribe').addEventListener('click', () => api.cancelTranscription());
    $('btnAttachExistingSrt').addEventListener('click', async () => {
      const subPath = await api.pickSubtitle();
      if (!subPath || !state.pendingFilePath) return;
      $('dlgPreTranscribe').close();
      try {
        const created = await api.createProjectFromSubtitle({
          mediaPath: state.pendingFilePath,
          subtitlePath: subPath,
          presetId: state.transcribeOpts.initialPreset
        });
        state.projects = await api.listProjects();
        renderProjectsGrid();
        await openProjectInEditor(created.id);
        showToast('فایل زیرنویس با موفقیت روی ویدیو بارگذاری شد!');
      } catch (err) {
        showToast(err.message || 'خطا در خواندن فایل زیرنویس', 4500);
      }
    });

    // Editor top bar
    $('btnBackHome').addEventListener('click', closeEditorToHome);
    $('editorTitleInput').addEventListener('change', (e) => {
      const val = e.target.value.trim();
      if (val) mutateProject((p) => { p.title = val; });
    });
    $('btnUndo').addEventListener('click', undoProject);
    $('btnRedo').addEventListener('click', redoProject);
    $('btnToggleSafeZone').addEventListener('click', () => {
      state.showSafeZone = !state.showSafeZone;
      $('btnToggleSafeZone').classList.toggle('active', state.showSafeZone);
      $('safeZoneOverlay').classList.toggle('hidden', !state.showSafeZone);
    });
    $('playbackSpeedSelect').addEventListener('change', (e) => {
      $('previewVideo').playbackRate = Number(e.target.value || 1);
    });
    $('btnOpenExport').addEventListener('click', openExportDialog);

    // Inspector tabs
    document.querySelectorAll('.tab-btn').forEach((btn) => {
      btn.addEventListener('click', () => {
        document.querySelectorAll('.tab-btn').forEach((b) => b.classList.toggle('active', b === btn));
        const map = { styles: 'tabStyles', appearance: 'tabAppearance', framing: 'tabFraming', text: 'tabText' };
        document.querySelectorAll('.tab-panel').forEach((tp) => tp.classList.toggle('active', tp.id === map[btn.dataset.tab]));
      });
    });

    // Appearance controls
    $('btnSaveCustomStyle').addEventListener('click', async () => {
      if (!state.project) return;
      const name = await openPromptDialog('ذخیره طرح اختصاصی', 'مثلاً: طرح ریلز پیج من', 'طرح اختصاصی من');
      if (!name || !name.trim()) return;
      state.customStyles = await api.saveCustomStyle(name.trim(), state.project.styleConfig);
      renderCustomStylesSection();
      showToast(`طرح «${name.trim()}» ذخیره شد!`);
    });
    $('btnImportFont').addEventListener('click', async () => {
      try {
        const res = await api.pickFont();
        if (!res) return;
        state.customFonts = res.allFonts;
        await registerUserFontFace(res.imported);
        mutateProject((p) => { p.styleConfig.customFontPath = res.imported.filePath; });
        renderCustomFontsRow();
        showToast(`فونت «${res.imported.displayName}» اضافه شد!`);
      } catch (err) {
        showToast(err.message || 'خطا در افزودن فونت', 4000);
      }
    });

    const bindRange = (id, fn) => $(id).addEventListener('input', (e) => mutateProject((p) => fn(p, Number(e.target.value)), { coalesce: true }));
    bindRange('inpFontSize', (p, v) => { p.styleConfig.fontSizeSp = v; });
    $('inpMaxWords').addEventListener('input', (e) => {
      const v = Number(e.target.value);
      mutateProject((p) => {
        p.styleConfig.maxWordsPerCue = v;
        p.cues = buildCuesLocal(p.cues.flatMap((c) => c.words), v);
      }, { coalesce: true, rebuildCueList: true });
    });
    bindRange('inpStrokeWidth', (p, v) => { p.styleConfig.strokeWidthPx = v; });
    bindRange('inpShadowRadius', (p, v) => { p.styleConfig.shadowRadiusPx = v; });
    bindRange('inpBgAlpha', (p, v) => { p.styleConfig.backgroundAlpha = v; });
    bindRange('inpBgRadius', (p, v) => { p.styleConfig.backgroundCornerRadiusPx = v; });
    bindRange('inpPosY', (p, v) => { p.styleConfig.positionY = v; });
    bindRange('inpRotation', (p, v) => { p.styleConfig.rotationDegrees = v; });
    bindRange('inpBlurRadius', (p, v) => { p.blurBgRadius = v; });
    bindRange('inpVideoZoom', (p, v) => { p.videoZoom = v; });

    const bindColor = (id, key) => $(id).addEventListener('input', (e) => mutateProject((p) => { p.styleConfig[key] = e.target.value; }, { coalesce: true }));
    bindColor('inpTextColor', 'textColor');
    bindColor('inpActiveColor', 'activeWordColor');
    bindColor('inpHighlightColor', 'highlightPillColor');
    bindColor('inpStrokeColor', 'strokeColor');
    bindColor('inpNeonColor', 'neonGlowColor');
    bindColor('inpBgColor', 'backgroundColor');

    $('btnResetSubPos').addEventListener('click', () => mutateProject((p) => {
      p.styleConfig.positionX = 0.5;
      p.styleConfig.positionY = 0.76;
      p.styleConfig.rotationDegrees = 0;
    }));
    $('chkAutoEmoji').addEventListener('change', (e) => mutateProject((p) => { p.styleConfig.autoEmojiEnabled = e.target.checked; }));
    $('chkPersianDigits').addEventListener('change', (e) => mutateProject((p) => { p.styleConfig.persianDigitsInSubtitles = e.target.checked; }));
    $('inpWatermarkText').addEventListener('input', (e) => mutateProject((p) => { p.styleConfig.watermarkText = e.target.value; }, { coalesce: true }));
    $('selWatermarkPos').addEventListener('change', (e) => mutateProject((p) => { p.styleConfig.watermarkPosition = e.target.value; }));

    // Framing controls
    $('chkMirrorVideo').addEventListener('change', (e) => mutateProject((p) => { p.mirrorVideoHorizontally = e.target.checked; }));
    $('btnResetFraming').addEventListener('click', () => {
      mutateProject((p) => {
        p.aspectRatio = p.isAudioOnly ? 'REELS_9_16' : 'ORIGINAL';
        p.frameFitMode = 'FIT';
        p.videoZoom = 1;
        p.mirrorVideoHorizontally = false;
        p.blurBgRadius = 22;
      });
      layoutStageFrame();
    });
    $('inpTrimStart').addEventListener('input', (e) => {
      const val = Number(e.target.value);
      mutateProject((p) => {
        const end = effectiveTrimEndMs(p);
        p.trimStartMs = Math.min(val, Math.max(0, end - 500));
        if (p.trimEndMs === 0) p.trimEndMs = p.durationMs;
      }, { coalesce: true });
    });
    $('inpTrimEnd').addEventListener('input', (e) => {
      const val = Number(e.target.value);
      mutateProject((p) => {
        p.trimEndMs = Math.max(val, (p.trimStartMs || 0) + 500);
      }, { coalesce: true });
    });
    $('btnResetTrim').addEventListener('click', () => mutateProject((p) => {
      p.trimStartMs = 0;
      p.trimEndMs = 0;
    }));

    // Text tab tools
    $('btnAddCue').addEventListener('click', async () => {
      const txt = await openPromptDialog('افزودن خط جدید زیرنویس', 'متن زیرنویس را بنویسید...', '');
      if (!txt || !txt.trim()) return;
      const start = state.currentPosMs;
      const tokens = txt.trim().split(/\s+/).filter(Boolean);
      const dur = Math.max(900, Math.min(4000, tokens.length * 380));
      const per = Math.floor(dur / tokens.length);
      const words = tokens.map((t, i) => ({
        id: `w_${Date.now()}_${i}`,
        text: t,
        startMs: start + i * per,
        endMs: start + (i + 1) * per,
        confidence: 1,
        isFiller: false,
        emphasisColor: null,
        emphasisScale: 1
      }));
      mutateProject((p) => {
        p.cues.push({ id: `c_${Date.now()}`, words, startMs: words[0].startMs, endMs: words[words.length - 1].endMs, secondaryText: null, customPositionX: null, customPositionY: null });
        p.cues.sort((a, b) => a.startMs - b.startMs);
      }, { rebuildCueList: true });
    });

    $('btnImportSrtInEditor').addEventListener('click', async () => {
      const fp = await api.pickSubtitle();
      if (!fp) return;
      try {
        const cues = await api.parseSubtitleFile(fp);
        if (!cues || cues.length === 0) return showToast('زیرنویسی در فایل یافت نشد.');
        mutateProject((p) => {
          p.cues = cues;
          p.rawWords = cues.flatMap((c) => c.words);
        }, { rebuildCueList: true });
        showToast(`${R.toPersianDigits(cues.length)} خط زیرنویس جایگزین شد!`);
      } catch (err) {
        showToast(err.message || 'خطا در خواندن فایل زیرنویس');
      }
    });

    $('btnFindReplaceOpen').addEventListener('click', () => $('dlgFindReplace').showModal());
    $('btnApplyFindReplace').addEventListener('click', () => {
      const find = $('inpFindText').value.trim();
      const repl = $('inpReplaceText').value.trim();
      if (!find) return;
      let count = 0;
      mutateProject((p) => {
        for (const c of p.cues) {
          for (const w of c.words) {
            if (w.text.includes(find)) {
              w.text = w.text.split(find).join(repl);
              count++;
            }
          }
        }
      }, { rebuildCueList: true });
      $('dlgFindReplace').close();
      showToast(`${R.toPersianDigits(count)} مورد جایگزین شد`);
    });

    $('btnReprocessFormal').addEventListener('click', () => {
      if (!state.project) return;
      const nextFormal = state.project.options.writingStyle !== 'FORMAL';
      const swaps = nextFormal
        ? [['میخوام', 'می‌خواهم'], ['میشه', 'می‌شود'], ['میتونم', 'می‌توانم'], ['میگم', 'می‌گویم'], ['واسه', 'برای'], ['یه', 'یک'], ['دیگه', 'دیگر'], ['اون', 'آن'], ['برام', 'برایم'], ['توی', 'در']]
        : [['می‌خواهم', 'میخوام'], ['می‌شود', 'میشه'], ['می‌توانم', 'میتونم'], ['می‌گویم', 'میگم'], ['برای', 'واسه']];
      mutateProject((p) => {
        p.options.writingStyle = nextFormal ? 'FORMAL' : 'COLLOQUIAL';
        for (const c of p.cues) {
          for (const w of c.words) {
            for (const [a, b] of swaps) {
              if (w.text === a) w.text = b;
            }
          }
        }
      }, { rebuildCueList: true });
      showToast(nextFormal ? 'لحن متن به رسمی و کتابی تغییر یافت' : 'لحن متن به محاوره‌ای تغییر یافت');
    });

    const shiftAll = (delta) => {
      mutateProject((p) => {
        for (const c of p.cues) {
          for (const w of c.words) {
            const dur = Math.max(50, w.endMs - w.startMs);
            w.startMs = Math.max(0, w.startMs + delta);
            w.endMs = w.startMs + dur;
          }
          if (c.words.length > 0) {
            c.startMs = c.words[0].startMs;
            c.endMs = c.words[c.words.length - 1].endMs;
          }
        }
      }, { rebuildCueList: true });
      showToast(`زمان همه زیرنویس‌ها ${delta > 0 ? '+' : ''}${R.toPersianDigits(delta)} میلی‌ثانیه جابه‌جا شد`);
    };
    $('btnSyncMinus100').addEventListener('click', () => shiftAll(-100));
    $('btnSyncMinus50').addEventListener('click', () => shiftAll(-50));
    $('btnSyncPlus50').addEventListener('click', () => shiftAll(50));
    $('btnSyncPlus100').addEventListener('click', () => shiftAll(100));

    // Video exotic codec proxy fallback
    $('previewVideo').addEventListener('error', async () => {
      const p = state.project;
      if (!p || p.isAudioOnly || state.proxyAttemptedForProject === p.id) return;
      state.proxyAttemptedForProject = p.id;
      $('proxyBanner').classList.remove('hidden');
      try {
        const proxyPath = await api.buildPreviewProxy(p.id, p.videoPath);
        const url = await api.toMediaUrl(proxyPath);
        const video = $('previewVideo');
        video.src = url;
        video.load();
      } catch {
        showToast('پیش‌نمایش این کدک پشتیبانی نشد اما خروجی FFmpeg کامل کار می‌کند.', 4500);
      } finally {
        $('proxyBanner').classList.add('hidden');
      }
    });

    // Interactive Subtitle Canvas: Click to edit, Drag to move, Wheel to resize!
    const canvas = $('subtitleCanvas');
    canvas.addEventListener('pointerdown', (e) => {
      if (!state.project) return;
      canvas.setPointerCapture(e.pointerId);
      state.draggingSub = true;
      state.dragMoved = false;
      state.dragStartPt = { x: e.clientX, y: e.clientY, px: state.project.styleConfig.positionX, py: state.project.styleConfig.positionY };
    });
    canvas.addEventListener('pointermove', (e) => {
      if (!state.draggingSub || !state.dragStartPt || !state.project) return;
      const dx = e.clientX - state.dragStartPt.x;
      const dy = e.clientY - state.dragStartPt.y;
      if (Math.hypot(dx, dy) > 5) state.dragMoved = true;
      if (!state.dragMoved) return;

      const rect = canvas.getBoundingClientRect();
      let nx = Math.max(0.12, Math.min(0.88, state.dragStartPt.px + dx / Math.max(1, rect.width)));
      const ny = Math.max(0.10, Math.min(0.92, state.dragStartPt.py + dy / Math.max(1, rect.height)));
      if (Math.abs(nx - 0.5) < 0.025) {
        nx = 0.5;
        state.snapCenterActive = true;
      } else {
        state.snapCenterActive = false;
      }
      mutateProject((p) => {
        p.styleConfig.positionX = nx;
        p.styleConfig.positionY = ny;
      }, { coalesce: true });
    });
    canvas.addEventListener('pointerup', (e) => {
      if (!state.draggingSub) return;
      const wasClick = !state.dragMoved;
      state.draggingSub = false;
      state.snapCenterActive = false;
      if (!wasClick) return;

      const rect = canvas.getBoundingClientRect();
      const dprX = canvas.width / Math.max(1, rect.width);
      const dprY = canvas.height / Math.max(1, rect.height);
      const cx = (e.clientX - rect.left) * dprX;
      const cy = (e.clientY - rect.top) * dprY;

      const hit = state.lastHit;
      if (hit && cx >= hit.bounds.left - 24 && cx <= hit.bounds.right + 24 && cy >= hit.bounds.top - 24 && cy <= hit.bounds.bottom + 24) {
        openCueEditDialog(hit.cue.id);
      } else {
        togglePlayPause();
      }
    });
    canvas.addEventListener('wheel', (e) => {
      if (!state.project) return;
      e.preventDefault();
      const delta = e.deltaY < 0 ? 2 : -2;
      mutateProject((p) => {
        p.styleConfig.fontSizeSp = Math.max(18, Math.min(76, (p.styleConfig.fontSizeSp || 38) + delta));
      }, { coalesce: true });
    }, { passive: false });

    // ResizeObserver for crisp stage layout
    new ResizeObserver(() => {
      if (state.project) {
        layoutStageFrame();
        drawTimeline();
      }
    }).observe($('stageOuter'));

    // Transport & Timeline interactions
    $('btnPlayPause').addEventListener('click', togglePlayPause);
    $('btnSkipBack').addEventListener('click', () => seekToMs(state.currentPosMs - 5000));
    $('btnSkipFwd').addEventListener('click', () => seekToMs(state.currentPosMs + 5000));
    document.querySelectorAll('.btn-zoom').forEach((btn) => {
      btn.addEventListener('click', () => {
        state.timelineZoom = Number(btn.dataset.zoom || 1);
        document.querySelectorAll('.btn-zoom').forEach((b) => b.classList.toggle('active', b === btn));
        drawTimeline();
      });
    });

    let timelineScrubbing = false;
    const seekFromTimelineEvent = (e) => {
      if (!state.project) return;
      const rect = $('timelineCanvas').getBoundingClientRect();
      const frac = Math.max(0, Math.min(1, (e.clientX - rect.left) / Math.max(1, rect.width)));
      seekToMs(frac * (state.project.durationMs || 1));
    };
    $('timelineCanvas').addEventListener('pointerdown', (e) => {
      timelineScrubbing = true;
      $('timelineCanvas').setPointerCapture(e.pointerId);
      seekFromTimelineEvent(e);
    });
    $('timelineCanvas').addEventListener('pointermove', (e) => {
      if (timelineScrubbing) seekFromTimelineEvent(e);
    });
    $('timelineCanvas').addEventListener('pointerup', () => { timelineScrubbing = false; });

    // Cue Edit Dialog buttons
    $('chkWordBig').addEventListener('change', (e) => {
      if (!state.editingCueId || !state.selectedWordId) return;
      mutateProject((p) => {
        const c = p.cues.find((x) => x.id === state.editingCueId);
        const w = c && c.words.find((x) => x.id === state.selectedWordId);
        if (w) w.emphasisScale = e.target.checked ? 1.25 : 1;
      });
    });
    document.querySelectorAll('#cueCustomPosRow .seg-opt').forEach((btn) => {
      btn.addEventListener('click', () => {
        const v = btn.dataset.cy === 'default' ? null : Number(btn.dataset.cy);
        mutateProject((p) => {
          const c = p.cues.find((x) => x.id === state.editingCueId);
          if (c) c.customPositionY = v;
        });
        const updated = state.project.cues.find((x) => x.id === state.editingCueId);
        if (updated) syncCueCustomPosButtons(updated);
      });
    });

    const shiftEditingCue = (dStart, dEnd) => {
      mutateProject((p) => {
        const c = p.cues.find((x) => x.id === state.editingCueId);
        if (!c) return;
        const ns = Math.max(0, c.startMs + dStart);
        const ne = Math.max(ns + 150, c.endMs + dEnd);
        const oldSpan = Math.max(1, c.endMs - c.startMs);
        const newSpan = ne - ns;
        c.words = c.words.map((w) => {
          const rs = Math.max(0, Math.min(1, (w.startMs - c.startMs) / oldSpan));
          const re = Math.max(rs, Math.min(1, (w.endMs - c.startMs) / oldSpan));
          const ws = Math.round(ns + rs * newSpan);
          const we = Math.max(ws + 40, Math.round(ns + re * newSpan));
          return { ...w, startMs: ws, endMs: we };
        });
        c.startMs = ns;
        c.endMs = ne;
        p.cues.sort((a, b) => a.startMs - b.startMs);
      }, { rebuildCueList: true });
      const updated = state.project.cues.find((x) => x.id === state.editingCueId);
      if (updated) {
        $('cueStartLabel').textContent = formatTime(updated.startMs);
        $('cueEndLabel').textContent = formatTime(updated.endMs);
        $('cueEditTimeBadge').textContent = `${formatTime(updated.startMs)} - ${formatTime(updated.endMs)}`;
      }
    };
    $('btnCueStartMinus').addEventListener('click', () => shiftEditingCue(-100, 0));
    $('btnCueStartPlus').addEventListener('click', () => shiftEditingCue(100, 0));
    $('btnCueEndMinus').addEventListener('click', () => shiftEditingCue(0, -100));
    $('btnCueEndPlus').addEventListener('click', () => shiftEditingCue(0, 100));

    $('btnCueSave').addEventListener('click', () => {
      const txt = $('inpCueFullText').value;
      const sec = $('inpCueSecondary').value.trim() || null;
      mutateProject((p) => {
        p.cues = p.cues.map((c) => {
          if (c.id !== state.editingCueId) return c;
          const rebuilt = rebuildCueFromText(c, txt);
          return rebuilt ? { ...rebuilt, secondaryText: sec } : null;
        }).filter(Boolean);
      }, { rebuildCueList: true });
      $('dlgCueEdit').close();
    });
    $('btnCueSplit').addEventListener('click', () => {
      mutateProject((p) => {
        const idx = p.cues.findIndex((c) => c.id === state.editingCueId);
        if (idx < 0 || p.cues[idx].words.length < 2) return;
        const c = p.cues[idx];
        const mid = Math.floor(c.words.length / 2);
        const w1 = c.words.slice(0, mid);
        const w2 = c.words.slice(mid);
        p.cues.splice(
          idx,
          1,
          { ...c, id: `c_${Date.now()}_a`, words: w1, startMs: w1[0].startMs, endMs: w1[w1.length - 1].endMs },
          { id: `c_${Date.now()}_b`, words: w2, startMs: w2[0].startMs, endMs: w2[w2.length - 1].endMs, secondaryText: null, customPositionX: null, customPositionY: null }
        );
      }, { rebuildCueList: true });
      $('dlgCueEdit').close();
    });
    $('btnCueMerge').addEventListener('click', () => {
      mutateProject((p) => {
        const idx = p.cues.findIndex((c) => c.id === state.editingCueId);
        if (idx < 0 || idx >= p.cues.length - 1) return;
        const a = p.cues[idx];
        const b = p.cues[idx + 1];
        const mergedWords = [...a.words, ...b.words];
        p.cues.splice(idx, 2, {
          ...a,
          words: mergedWords,
          startMs: mergedWords[0].startMs,
          endMs: mergedWords[mergedWords.length - 1].endMs,
          secondaryText: [a.secondaryText, b.secondaryText].filter(Boolean).join(' ') || null
        });
      }, { rebuildCueList: true });
      $('dlgCueEdit').close();
    });
    $('btnCueDelete').addEventListener('click', () => {
      mutateProject((p) => {
        p.cues = p.cues.filter((c) => c.id !== state.editingCueId);
      }, { rebuildCueList: true });
      $('dlgCueEdit').close();
    });

    // Export dialog events
    $('selExportQuality').addEventListener('change', updateExportSummary);
    $('btnStartVideoExport').addEventListener('click', runVideoExportFlow);
    $('btnCancelVideoExport').addEventListener('click', () => {
      state.exportCancelled = true;
      api.cancelVideoExport();
    });
    $('btnOpenExportedFile').addEventListener('click', () => state.lastExportResult && api.openPath(state.lastExportResult.outputPath));
    $('btnShowExportedFolder').addEventListener('click', () => state.lastExportResult && api.showInFolder(state.lastExportResult.outputPath));
    $('btnNewExport').addEventListener('click', () => {
      $('exportSuccessView').classList.add('hidden');
      $('exportSetupView').classList.remove('hidden');
    });

    document.querySelectorAll('[data-subfmt]').forEach((btn) => {
      btn.addEventListener('click', async () => {
        const p = state.project;
        if (!p) return;
        const fmt = btn.dataset.subfmt;
        const safe = (p.title || 'Zirnevis').replace(/[\\/:*?"<>|\s]+/g, '_').slice(0, 40);
        const outPath = await api.saveFile({
          defaultName: `${safe}.${fmt}`,
          filters: [{ name: `فایل ${fmt.toUpperCase()}`, extensions: [fmt] }]
        });
        if (!outPath) return;
        await api.exportSubtitleFile(p, fmt, outPath);
        showToast(`فایل ${fmt.toUpperCase()} با موفقیت ذخیره شد!`);
        api.showInFolder(outPath);
      });
    });

    $('btnCopyTranscript').addEventListener('click', () => {
      if (!state.project) return;
      const full = (state.project.cues || []).map((c) => cueFullText(c)).join(' ').trim();
      navigator.clipboard.writeText(full).then(() => showToast('متن کامل کپی شد!'));
    });

    // GPU Turbo dialog controls
    $('chkGpuTurboEnabled').addEventListener('change', async (e) => {
      const enabled = e.target.checked;
      state.gpuTurbo = await api.setGpuEnabled(enabled);
      state.settings.useWhisperGpu = enabled;
      state.transcribeOpts.useWhisperGpu = enabled;
      renderHomeHeader();
      renderGpuTurboDialog();
      if ($('dlgPreTranscribe').open) syncPreTranscribeUi();
      showToast(enabled ? '🚀 توربوی NVIDIA CUDA برای تشخیص گفتار فعال شد' : 'موتور تشخیص گفتار روی CPU OpenBLAS قرار گرفت');
    });
    $('selGpuDevice').addEventListener('change', async (e) => {
      const devIdx = Number(e.target.value || 0);
      state.gpuTurbo = await api.setGpuEnabled($('chkGpuTurboEnabled').checked, devIdx);
      renderGpuTurboDialog();
    });
    $('btnOpenGpuFolder').addEventListener('click', () => {
      if (state.gpuTurbo && state.gpuTurbo.cudaEngineDir) {
        api.openPath(state.gpuTurbo.cudaEngineDir);
      }
    });
    $('btnUninstallGpuTurbo').addEventListener('click', async () => {
      const ok = await openConfirmDialog('حذف موتور NVIDIA CUDA', 'فایل‌های موتور CUDA حذف شوند؟ (موتور CPU OpenBLAS همیشه سالم و آماده می‌ماند)');
      if (!ok) return;
      state.gpuTurbo = await api.uninstallGpuTurbo();
      renderHomeHeader();
      renderGpuTurboDialog();
      if ($('dlgPreTranscribe').open) syncPreTranscribeUi();
      showToast('موتور NVIDIA CUDA حذف شد و فضای دیسک آزاد گردید.');
    });
    $('btnImportLocalGpuZip').addEventListener('click', async () => {
      try {
        const res = await api.importGpuZip();
        if (!res) return;
        state.gpuTurbo = res;
        state.settings.useWhisperGpu = true;
        state.transcribeOpts.useWhisperGpu = true;
        renderHomeHeader();
        renderGpuTurboDialog();
        if ($('dlgPreTranscribe').open) syncPreTranscribeUi();
        showToast('🚀 موتور NVIDIA CUDA از فایل ZIP با موفقیت نصب و فعال شد!', 4500);
      } catch (err) {
        state.gpuTurbo = await api.getGpuStatus(false);
        renderGpuTurboDialog();
        showToast(err.message || 'فایل انتخاب‌شده بسته معتبر CUDA نیست', 5000);
      }
    });
    $('btnRefreshGpuHw').addEventListener('click', async () => {
      await openGpuTurboDialog(true);
      showToast('وضعیت سخت‌افزار به‌روزرسانی شد');
    });

    // Models dialog extra buttons
    $('btnImportLocalModel').addEventListener('click', async () => {
      try {
        const res = await api.pickModel();
        if (!res) return;
        state.modelCatalog = res;
        renderHomeHeader();
        renderModelsDialog();
        showToast('مدل آفلاین با موفقیت وارد و فعال شد!');
      } catch (err) {
        showToast(err.message || 'فایل انتخاب‌شده مدل معتبر نیست', 4500);
      }
    });
    $('btnOpenModelsFolder').addEventListener('click', () => {
      if (state.modelCatalog && state.modelCatalog.modelsDir) {
        api.openPath(state.modelCatalog.modelsDir);
      }
    });

    // Batch Queue dialog buttons
    $('btnBatchAddFiles').addEventListener('click', async () => {
      const paths = await api.pickMedia({ multi: true, audioOnly: false });
      if (paths.length > 0) {
        state.batchQueue = await api.batchAddFiles(paths);
        updateBatchBadge();
        renderBatchDialog();
      }
    });
    $('btnBatchClearDone').addEventListener('click', async () => {
      state.batchQueue = await api.batchClearCompleted();
      updateBatchBadge();
      renderBatchDialog();
    });
    $('btnBatchStart').addEventListener('click', async () => {
      if (!state.modelCatalog || !state.modelCatalog.activeModel) {
        showToast('ابتدا مدل آفلاین ۵۷۴ مگابایتی را نصب کنید.');
        $('dlgBatch').close();
        openModelsDialog();
        return;
      }
      const autoExports = {
        srt: $('chkBatchSrt').checked,
        vtt: $('chkBatchVtt').checked,
        txt: $('chkBatchTxt').checked
      };
      await api.batchStart(state.transcribeOpts, autoExports);
      state.projects = await api.listProjects();
      renderProjectsGrid();
      showToast('پردازش صف دسته‌ای تکمیل شد!');
    });
    $('btnBatchCancel').addEventListener('click', () => api.batchCancel());

    // Vocabulary dialog buttons
    $('btnAddVocabTerm').addEventListener('click', async () => {
      const t = $('inpVocabTerm').value.trim();
      if (!t) return;
      state.vocabulary = await api.saveVocabulary({
        ...state.vocabulary,
        terms: [...(state.vocabulary.terms || []), t]
      });
      $('inpVocabTerm').value = '';
      renderVocabDialog();
    });
    $('btnAddVocabRule').addEventListener('click', async () => {
      const wrong = $('inpVocabWrong').value.trim();
      const correct = $('inpVocabCorrect').value.trim();
      if (!wrong) return;
      state.vocabulary = await api.saveVocabulary({
        ...state.vocabulary,
        replacements: [...(state.vocabulary.replacements || []).filter((r) => r.wrong !== wrong), { wrong, correct }]
      });
      $('inpVocabWrong').value = '';
      $('inpVocabCorrect').value = '';
      renderVocabDialog();
    });

    // Global Desktop NLE Keyboard Shortcuts!
    window.addEventListener('keydown', (e) => {
      if (!state.project) return;
      if (document.querySelector('dialog[open]')) return;
      const tag = (document.activeElement && document.activeElement.tagName || '').toLowerCase();
      if (tag === 'input' || tag === 'textarea' || tag === 'select') return;

      if (e.code === 'Space') {
        e.preventDefault();
        togglePlayPause();
      } else if (e.code === 'ArrowLeft' || e.key.toLowerCase() === 'j') {
        e.preventDefault();
        seekToMs(state.currentPosMs - 5000);
      } else if (e.code === 'ArrowRight' || e.key.toLowerCase() === 'l') {
        e.preventDefault();
        seekToMs(state.currentPosMs + 5000);
      } else if (e.key.toLowerCase() === 'k') {
        e.preventDefault();
        $('previewVideo').pause();
      } else if (e.ctrlKey && e.key.toLowerCase() === 'z') {
        e.preventDefault();
        undoProject();
      } else if (e.ctrlKey && e.key.toLowerCase() === 'y') {
        e.preventDefault();
        redoProject();
      } else if (e.ctrlKey && e.key.toLowerCase() === 's') {
        e.preventDefault();
        flushSaveNow();
        showToast('پروژه ذخیره شد ✓');
      } else if (e.ctrlKey && e.key.toLowerCase() === 'e') {
        e.preventDefault();
        openExportDialog();
      }
    });
  }

  init().catch((err) => {
    console.error('Bootstrap failed:', err);
    showToast(`خطا در راه‌اندازی برنامه: ${err.message}`, 6000);
  });
})();
