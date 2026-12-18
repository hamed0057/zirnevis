'use strict';

const fs = require('fs');
const path = require('path');
const { genId } = require('../shared/persianNlp');
const { toSrt, toWebVtt, toPlainText } = require('../shared/srtVttAss');

/**
 * Windows-Exclusive Multi-File Batch Processing Queue:
 * Drop 5, 10, or 30 videos / audio files -> transcribes sequentially offline ->
 * optionally auto-saves SRT / VTT / TXT alongside each project -> opens any completed project in 1 click!
 */
class BatchQueueManager {
  constructor(whisperEngine, store) {
    this.whisper = whisperEngine;
    this.store = store;
    this.items = [];
    this.isRunning = false;
    this.cancelled = false;
  }

  getState() {
    return {
      isRunning: this.isRunning,
      items: this.items.map((it) => ({ ...it }))
    };
  }

  addFiles(filePaths) {
    const existingPaths = new Set(this.items.filter((i) => i.status === 'pending' || i.status === 'running').map((i) => i.filePath));
    for (const fp of filePaths || []) {
      if (!fp || !fs.existsSync(fp) || existingPaths.has(fp)) continue;
      this.items.push({
        id: genId(),
        filePath: fp,
        fileName: path.basename(fp),
        status: 'pending', // pending | running | done | error | cancelled
        progress: 0,
        detail: 'در صف انتظار',
        projectId: null,
        exportedFiles: [],
        error: null
      });
      existingPaths.add(fp);
    }
    return this.getState();
  }

  removeItem(itemId) {
    this.items = this.items.filter((i) => i.id !== itemId || i.status === 'running');
    return this.getState();
  }

  clearCompleted() {
    this.items = this.items.filter((i) => i.status === 'pending' || i.status === 'running');
    return this.getState();
  }

  cancelQueue() {
    this.cancelled = true;
    this.whisper.cancel();
    for (const it of this.items) {
      if (it.status === 'pending' || it.status === 'running') {
        it.status = 'cancelled';
        it.detail = 'لغو شد';
      }
    }
    this.isRunning = false;
    return this.getState();
  }

  async startQueue(options = {}, autoExports = { srt: true, vtt: false, txt: false }, onUpdate = () => {}) {
    if (this.isRunning) return this.getState();
    this.isRunning = true;
    this.cancelled = false;
    onUpdate(this.getState());

    const settings = this.store.getSettings();
    const outDir = settings.exportDirectory;
    fs.mkdirSync(outDir, { recursive: true });

    try {
      for (const item of this.items) {
        if (this.cancelled) break;
        if (item.status !== 'pending' && item.status !== 'error') continue;

        item.status = 'running';
        item.progress = 0.02;
        item.error = null;
        item.detail = 'شروع پردازش...';
        onUpdate(this.getState());

        try {
          const project = await this.whisper.transcribeFile(item.filePath, options, (prog) => {
            item.progress = prog.overallProgress;
            item.detail = prog.detailText;
            onUpdate(this.getState());
          });

          const exported = [];
          const baseName = project.title.replace(/[\\/:*?"<>|\s]+/g, '_').slice(0, 48) || 'Zirnevis';
          if (autoExports.srt) {
            const p = path.join(outDir, `${baseName}.srt`);
            fs.writeFileSync(p, '\uFEFF' + toSrt(project.cues), 'utf8');
            exported.push(p);
          }
          if (autoExports.vtt) {
            const p = path.join(outDir, `${baseName}.vtt`);
            fs.writeFileSync(p, '\uFEFF' + toWebVtt(project.cues), 'utf8');
            exported.push(p);
          }
          if (autoExports.txt) {
            const p = path.join(outDir, `${baseName}.txt`);
            fs.writeFileSync(p, toPlainText(project.cues), 'utf8');
            exported.push(p);
          }

          item.status = 'done';
          item.progress = 1;
          item.projectId = project.id;
          item.exportedFiles = exported;
          item.detail = `تکمیل شد (${project.cues.length} خط زیرنویس)`;
          onUpdate(this.getState());
        } catch (err) {
          if (this.cancelled || err.name === 'AbortError') {
            item.status = 'cancelled';
            item.detail = 'لغو شد';
          } else {
            item.status = 'error';
            item.error = err.message || 'خطا در پردازش فایل';
            item.detail = item.error;
          }
          onUpdate(this.getState());
        }
      }
    } finally {
      this.isRunning = false;
      onUpdate(this.getState());
    }

    return this.getState();
  }
}

module.exports = { BatchQueueManager };
