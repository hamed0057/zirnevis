'use strict';

const fs = require('fs');
const path = require('path');
const zlib = require('zlib');
const { pipeline } = require('stream/promises');
const { OFFLINE_MODELS } = require('../shared/constants');

/**
 * Built-in Zero-Download Offline TinyASR v2 Model Manager:
 * - All AI speech models (Persian v2, English, Spoken LID, Silero VAD) are bundled right inside the app!
 * - Lazily & atomically gunzips compressed .gz assets into `unpackedModelsDir` once (~150ms) and caches them.
 * - Zero internet required, zero external downloads, zero user setup.
 */
class ModelManager {
  constructor(appPaths, store) {
    this.paths = appPaths;
    this.store = store;
    this._unpackPromises = new Map();
  }

  async _ensureUnpacked(gzSourcePath, outputName) {
    const destPath = path.join(this.paths.unpackedModelsDir, outputName);
    const stampPath = `${destPath}.stamp`;

    if (!fs.existsSync(gzSourcePath)) {
      // Fallback: check if uncompressed file already sits beside gzSourcePath
      const plainBundled = gzSourcePath.replace(/\.gz$/i, '');
      if (fs.existsSync(plainBundled)) return plainBundled;
      throw new Error(`فایل مدل داخلی یافت نشد: ${path.basename(gzSourcePath)}`);
    }

    const srcStat = fs.statSync(gzSourcePath);
    const expectedStamp = `${srcStat.size}`;

    if (fs.existsSync(destPath) && fs.statSync(destPath).size > 100_000) {
      try {
        if (fs.existsSync(stampPath) && fs.readFileSync(stampPath, 'utf8').trim() === expectedStamp) {
          return destPath;
        }
      } catch {}
    }

    if (this._unpackPromises.has(outputName)) {
      return this._unpackPromises.get(outputName);
    }

    const job = (async () => {
      fs.mkdirSync(this.paths.unpackedModelsDir, { recursive: true });
      const tmpPath = `${destPath}.${process.pid}.${Date.now()}.tmp`;
      try {
        await pipeline(
          fs.createReadStream(gzSourcePath),
          zlib.createGunzip(),
          fs.createWriteStream(tmpPath)
        );
        if (fs.existsSync(destPath)) {
          try { fs.unlinkSync(destPath); } catch {}
        }
        fs.renameSync(tmpPath, destPath);
        fs.writeFileSync(stampPath, expectedStamp, 'utf8');
        return destPath;
      } catch (err) {
        try { if (fs.existsSync(tmpPath)) fs.unlinkSync(tmpPath); } catch {}
        throw new Error(`خطا در آماده‌سازی مدل داخلی ${outputName}: ${err.message}`);
      } finally {
        this._unpackPromises.delete(outputName);
      }
    })();

    this._unpackPromises.set(outputName, job);
    return job;
  }

  async ensureBundledModelsReady({ needEnglish = false, needLid = false } = {}) {
    const [faModelPath, vadModelPath] = await Promise.all([
      this._ensureUnpacked(this.paths.bundledFaModelGzPath, 'fa.tzf'),
      this._ensureUnpacked(this.paths.bundledVadModelGzPath, 'silero_vad.onnx')
    ]);

    let enModelPath = null;
    if (needEnglish && fs.existsSync(this.paths.bundledEnModelGzPath)) {
      enModelPath = await this._ensureUnpacked(this.paths.bundledEnModelGzPath, 'en-ru-uk.tzf');
    }

    let lidModelPath = null;
    if (needLid && fs.existsSync(this.paths.bundledLidModelGzPath)) {
      lidModelPath = await this._ensureUnpacked(this.paths.bundledLidModelGzPath, 'tinylid.bin');
    }

    return { faModelPath, enModelPath, vadModelPath, lidModelPath };
  }

  warmupInBackground() {
    this.ensureBundledModelsReady({ needEnglish: false, needLid: false }).catch(() => {});
  }

  getCatalogStatus() {
    const faAvailable = fs.existsSync(this.paths.bundledFaModelGzPath);
    const enAvailable = fs.existsSync(this.paths.bundledEnModelGzPath);
    const models = OFFLINE_MODELS.map((spec) => ({
      ...spec,
      installed: spec.id === 'tinyasr_english_v2' ? enAvailable : faAvailable
    }));
    return {
      builtIn: true,
      ready: faAvailable,
      models,
      activeModel: models[0]
    };
  }

  cancelDownload() {
    // No external downloads in v2.0 (models are built-in)
  }
}

module.exports = { ModelManager };
