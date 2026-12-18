'use strict';

const fs = require('fs');
const path = require('path');
const http = require('http');
const https = require('https');
const crypto = require('crypto');
const { OFFLINE_MODELS } = require('../shared/constants');

/**
 * Multi-model Offline Whisper GGML Model Manager for Windows:
 * - Auto-discovers installed models in userModelsDir, bundledModelsDir, and next to the exe
 * - Resumable HTTPS downloader with automatic mirror fallback (GitHub Releases CDN -> Hugging Face)
 * - Live progress, download speed (MB/s), cancel/resume, GGML binary magic check + SHA-256 verification
 * - Instant local import for existing .bin or Android .obb model files!
 */
class ModelManager {
  constructor(appPaths, store) {
    this.paths = appPaths;
    this.store = store;
    this.activeAbortController = null;
    this.downloadState = { status: 'idle', modelId: null, downloadedBytes: 0, totalBytes: 0, speedBytesPerSec: 0, error: null };
  }

  static isValidGgmlFile(filePath) {
    try {
      if (!filePath || !fs.existsSync(filePath)) return false;
      const stat = fs.statSync(filePath);
      if (!stat.isFile() || stat.size < 10_000_000) return false;
      const fd = fs.openSync(filePath, 'r');
      const buf = Buffer.alloc(4);
      fs.readSync(fd, buf, 0, 4, 0);
      fs.closeSync(fd);
      const magic = buf.readUInt32LE(0);
      // ggml / ggmf / ggjt binary magic headers
      return magic === 0x67676d6c || magic === 0x67676d66 || magic === 0x67676a74;
    } catch {
      return false;
    }
  }

  _searchDirs() {
    const dirs = [
      this.paths.userModelsDir,
      this.paths.bundledModelsDir,
      path.join(this.paths.exeDir, 'models')
    ];
    // Dev convenience: also check parent workspace bazaar_dist if running inside dev repo
    if (!this.paths.isPackaged) {
      dirs.push(path.resolve(this.paths.resourceRoot, '..', '..', 'bazaar_dist'));
    }
    return Array.from(new Set(dirs)).filter((d) => fs.existsSync(d));
  }

  findModelFile(spec) {
    const dirs = this._searchDirs();
    for (const dir of dirs) {
      const direct = path.join(dir, spec.fileName);
      if (ModelManager.isValidGgmlFile(direct)) {
        return { spec, filePath: direct, sizeBytes: fs.statSync(direct).size };
      }
      if (spec.id === 'persian_large_v3_turbo_q5_0') {
        const obb = path.join(dir, 'main.1.ir.zirnevis.app.obb');
        if (ModelManager.isValidGgmlFile(obb)) {
          return { spec, filePath: obb, sizeBytes: fs.statSync(obb).size };
        }
      }
    }
    return null;
  }

  getCatalogStatus() {
    const settings = this.store.getSettings();
    const models = OFFLINE_MODELS.map((spec) => {
      const found = this.findModelFile(spec);
      return {
        ...spec,
        installed: Boolean(found),
        filePath: found ? found.filePath : null,
        actualSizeBytes: found ? found.sizeBytes : 0
      };
    });

    // Also detect any manually imported custom GGML .bin/.obb in userModelsDir
    const knownFiles = new Set(OFFLINE_MODELS.map((m) => m.fileName));
    try {
      for (const f of fs.readdirSync(this.paths.userModelsDir)) {
        if (knownFiles.has(f) || f.includes('silero') || !/\.(bin|obb)$/i.test(f)) continue;
        const fp = path.join(this.paths.userModelsDir, f);
        if (ModelManager.isValidGgmlFile(fp)) {
          const stat = fs.statSync(fp);
          models.push({
            id: `custom_${f}`,
            persianName: `مدل سفارشی (${f})`,
            badge: 'واردشده',
            description: 'مدل Whisper GGML واردشده از کامپیوتر شما',
            fileName: f,
            expectedSizeBytes: stat.size,
            sizeMb: Math.round(stat.size / 1_000_000),
            sha256: null,
            dtwPreset: 'large.v3.turbo',
            recommended: false,
            downloadUrls: [],
            installed: true,
            filePath: fp,
            actualSizeBytes: stat.size
          });
        }
      }
    } catch {
      // ignore
    }

    let activeModel = models.find((m) => m.id === settings.preferredModelId && m.installed)
      || models.find((m) => m.installed)
      || null;

    return {
      models,
      activeModel,
      downloadState: this.downloadState,
      modelsDir: this.paths.userModelsDir
    };
  }

  resolveActiveModel(requestedModelId = null) {
    const status = this.getCatalogStatus();
    if (requestedModelId) {
      const match = status.models.find((m) => m.id === requestedModelId && m.installed);
      if (match) return match;
    }
    return status.activeModel;
  }

  selectActiveModel(modelId) {
    this.store.updateSettings({ preferredModelId: modelId });
    return this.getCatalogStatus();
  }

  cancelDownload() {
    if (this.activeAbortController) {
      this.activeAbortController.abort();
      this.activeAbortController = null;
    }
    this.downloadState = { status: 'idle', modelId: null, downloadedBytes: 0, totalBytes: 0, speedBytesPerSec: 0, error: null };
  }

  async downloadModel(modelId, onProgress) {
    const spec = OFFLINE_MODELS.find((m) => m.id === modelId);
    if (!spec) throw new Error('مدل موردنظر در فهرست یافت نشد.');

    const existing = this.findModelFile(spec);
    if (existing) {
      this.store.updateSettings({ preferredModelId: spec.id });
      return this.getCatalogStatus();
    }

    this.cancelDownload();
    const controller = new AbortController();
    this.activeAbortController = controller;

    const finalPath = path.join(this.paths.userModelsDir, spec.fileName);
    const partPath = `${finalPath}.part`;

    let lastErr = null;
    for (const url of spec.downloadUrls) {
      if (controller.signal.aborted) break;
      try {
        await this._downloadWithResume(url, partPath, spec, controller.signal, onProgress);

        this.downloadState = { status: 'verifying', modelId: spec.id, downloadedBytes: spec.expectedSizeBytes, totalBytes: spec.expectedSizeBytes, speedBytesPerSec: 0, error: null };
        onProgress && onProgress(this.downloadState);

        if (!ModelManager.isValidGgmlFile(partPath)) {
          fs.unlinkSync(partPath);
          throw new Error('فایل دانلودشده ساختار معتبر GGML ندارد.');
        }
        if (spec.sha256) {
          const hash = await this._sha256File(partPath);
          if (hash.toLowerCase() !== spec.sha256.toLowerCase()) {
            fs.unlinkSync(partPath);
            throw new Error('سلامت فایل دانلودشده (SHA-256) تأیید نشد.');
          }
        }
        if (fs.existsSync(finalPath)) fs.unlinkSync(finalPath);
        fs.renameSync(partPath, finalPath);

        this.store.updateSettings({ preferredModelId: spec.id });
        this.downloadState = { status: 'idle', modelId: null, downloadedBytes: 0, totalBytes: 0, speedBytesPerSec: 0, error: null };
        this.activeAbortController = null;
        onProgress && onProgress(this.downloadState);
        return this.getCatalogStatus();
      } catch (err) {
        if (controller.signal.aborted || err.name === 'AbortError') {
          this.downloadState = { status: 'idle', modelId: null, downloadedBytes: 0, totalBytes: 0, speedBytesPerSec: 0, error: null };
          onProgress && onProgress(this.downloadState);
          throw new Error('دانلود متوقف شد.');
        }
        lastErr = err;
      }
    }

    const msg = (lastErr && lastErr.message) || 'خطا در دانلود مدل آفلاین. لطفاً اتصال اینترنت را بررسی کنید.';
    this.downloadState = { status: 'error', modelId: spec.id, downloadedBytes: 0, totalBytes: spec.expectedSizeBytes, speedBytesPerSec: 0, error: msg };
    this.activeAbortController = null;
    onProgress && onProgress(this.downloadState);
    throw new Error(msg);
  }

  _downloadWithResume(initialUrl, partPath, spec, signal, onProgress) {
    return new Promise((resolve, reject) => {
      let existingBytes = fs.existsSync(partPath) ? fs.statSync(partPath).size : 0;
      if (existingBytes > spec.expectedSizeBytes) {
        try { fs.unlinkSync(partPath); } catch {}
        existingBytes = 0;
      }

      const fetchRedirect = (targetUrl, depth = 0) => {
        if (signal.aborted) return reject(Object.assign(new Error('Aborted'), { name: 'AbortError' }));
        if (depth > 8) return reject(new Error('تعداد تغییر مسیرهای لینک دانلود بیش از حد است.'));

        const parsed = new URL(targetUrl);
        const mod = parsed.protocol === 'http:' ? http : https;
        const headers = { 'User-Agent': 'Zirnevis-Studio-Windows/1.0' };
        if (existingBytes > 0) headers.Range = `bytes=${existingBytes}-`;

        const req = mod.get(parsed, { headers, timeout: 30000 }, (res) => {
          if ([301, 302, 303, 307, 308].includes(res.statusCode) && res.headers.location) {
            res.resume();
            const nextUrl = new URL(res.headers.location, targetUrl).toString();
            return fetchRedirect(nextUrl, depth + 1);
          }

          const isPartial = res.statusCode === 206;
          if (res.statusCode !== 200 && !isPartial) {
            res.resume();
            return reject(new Error(`خطای سرور هنگام دانلود (کد ${res.statusCode})`));
          }

          if (!isPartial && existingBytes > 0) {
            try { fs.unlinkSync(partPath); } catch {}
            existingBytes = 0;
          }

          const contentLen = Number(res.headers['content-length'] || 0);
          const totalBytes = contentLen > 0
            ? (isPartial ? existingBytes + contentLen : contentLen)
            : spec.expectedSizeBytes;

          let downloaded = existingBytes;
          let lastTick = Date.now();
          let bytesSinceTick = 0;

          const out = fs.createWriteStream(partPath, { flags: isPartial ? 'a' : 'w' });

          const onAbort = () => {
            req.destroy();
            res.destroy();
            out.destroy();
            reject(Object.assign(new Error('Aborted'), { name: 'AbortError' }));
          };
          signal.addEventListener('abort', onAbort, { once: true });

          this.downloadState = { status: 'downloading', modelId: spec.id, downloadedBytes: downloaded, totalBytes, speedBytesPerSec: 0, error: null };
          onProgress && onProgress(this.downloadState);

          res.on('data', (chunk) => {
            downloaded += chunk.length;
            bytesSinceTick += chunk.length;
            const now = Date.now();
            const elapsed = now - lastTick;
            if (elapsed >= 300) {
              const speed = Math.round((bytesSinceTick * 1000) / Math.max(1, elapsed));
              this.downloadState = { status: 'downloading', modelId: spec.id, downloadedBytes: downloaded, totalBytes, speedBytesPerSec: speed, error: null };
              onProgress && onProgress(this.downloadState);
              lastTick = now;
              bytesSinceTick = 0;
            }
          });

          res.pipe(out);

          out.on('finish', () => {
            signal.removeEventListener('abort', onAbort);
            resolve();
          });
          out.on('error', (e) => {
            signal.removeEventListener('abort', onAbort);
            reject(e);
          });
          res.on('error', (e) => {
            signal.removeEventListener('abort', onAbort);
            out.destroy();
            reject(e);
          });
        });

        req.on('timeout', () => {
          req.destroy();
          reject(new Error('زمان اتصال به سرور دانلود به پایان رسید.'));
        });
        req.on('error', reject);
      };

      fetchRedirect(initialUrl, 0);
    });
  }

  importLocalModel(sourceFilePath) {
    if (!sourceFilePath || !fs.existsSync(sourceFilePath)) {
      throw new Error('فایل انتخاب‌شده وجود ندارد.');
    }
    if (!ModelManager.isValidGgmlFile(sourceFilePath)) {
      throw new Error('فایل انتخاب‌شده یک مدل معتبر Whisper GGML (.bin یا .obb) نیست.');
    }
    const stat = fs.statSync(sourceFilePath);
    // Match against known Persian 574MB model if size is close
    let targetFileName = path.basename(sourceFilePath);
    let matchedId = `custom_${targetFileName}`;
    for (const spec of OFFLINE_MODELS) {
      if (Math.abs(stat.size - spec.expectedSizeBytes) < 1_000_000) {
        targetFileName = spec.fileName;
        matchedId = spec.id;
        break;
      }
    }
    const dest = path.join(this.paths.userModelsDir, targetFileName);
    if (path.resolve(sourceFilePath) !== path.resolve(dest)) {
      fs.copyFileSync(sourceFilePath, dest);
    }
    this.store.updateSettings({ preferredModelId: matchedId });
    return this.getCatalogStatus();
  }

  deleteModel(modelId) {
    const status = this.getCatalogStatus();
    const target = status.models.find((m) => m.id === modelId);
    if (target && target.filePath && target.filePath.startsWith(this.paths.userModelsDir)) {
      try { fs.unlinkSync(target.filePath); } catch {}
      try { fs.unlinkSync(`${target.filePath}.part`); } catch {}
    }
    return this.getCatalogStatus();
  }

  _sha256File(filePath) {
    return new Promise((resolve, reject) => {
      const hash = crypto.createHash('sha256');
      const stream = fs.createReadStream(filePath);
      stream.on('data', (d) => hash.update(d));
      stream.on('end', () => resolve(hash.digest('hex')));
      stream.on('error', reject);
    });
  }
}

module.exports = { ModelManager };
