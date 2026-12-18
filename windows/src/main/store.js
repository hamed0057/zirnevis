'use strict';

const fs = require('fs');
const path = require('path');
const { genId } = require('../shared/persianNlp');

/**
 * Atomic JSON store for Zirnevis Studio Desktop:
 * - Projects (each saved as individual JSON file so large project histories stay super fast & crash-safe)
 * - Custom Saved Styles
 * - Custom Page Vocabulary (terms + permanent wrong->right replacements)
 * - Custom Imported Fonts (.ttf / .otf)
 * - User Preferences (selected model, output folder, GPU preference)
 */
class StudioStore {
  constructor(appPaths) {
    this.paths = appPaths;
    this.stylesFile = path.join(appPaths.dataDir, 'custom_styles.json');
    this.vocabFile = path.join(appPaths.dataDir, 'vocabulary.json');
    this.settingsFile = path.join(appPaths.dataDir, 'settings.json');
  }

  _readJsonSafe(filePath, fallback) {
    try {
      if (!fs.existsSync(filePath)) return fallback;
      const raw = fs.readFileSync(filePath, 'utf8');
      return JSON.parse(raw);
    } catch {
      return fallback;
    }
  }

  _writeJsonAtomic(filePath, data) {
    const tmp = `${filePath}.${Date.now()}.tmp`;
    fs.writeFileSync(tmp, JSON.stringify(data, null, 2), 'utf8');
    fs.renameSync(tmp, filePath);
  }

  // --- Projects ---
  listProjects() {
    try {
      const files = fs.readdirSync(this.paths.projectsDir).filter((f) => f.endsWith('.json'));
      const list = [];
      for (const f of files) {
        const p = this._readJsonSafe(path.join(this.paths.projectsDir, f), null);
        if (p && p.id) list.push(p);
      }
      return list.sort((a, b) => (b.updatedAtEpochMs || 0) - (a.updatedAtEpochMs || 0));
    } catch {
      return [];
    }
  }

  getProject(projectId) {
    if (!projectId) return null;
    const safeId = String(projectId).replace(/[^a-zA-Z0-9_-]/g, '');
    return this._readJsonSafe(path.join(this.paths.projectsDir, `${safeId}.json`), null);
  }

  saveProject(project) {
    const safeId = String(project.id || genId()).replace(/[^a-zA-Z0-9_-]/g, '');
    const updated = {
      ...project,
      id: safeId,
      updatedAtEpochMs: Date.now()
    };
    this._writeJsonAtomic(path.join(this.paths.projectsDir, `${safeId}.json`), updated);
    return updated;
  }

  deleteProject(projectId) {
    const safeId = String(projectId || '').replace(/[^a-zA-Z0-9_-]/g, '');
    const fp = path.join(this.paths.projectsDir, `${safeId}.json`);
    if (fs.existsSync(fp)) fs.unlinkSync(fp);
    return true;
  }

  renameProject(projectId, newTitle) {
    const cleaned = String(newTitle || '').trim();
    if (!cleaned) return null;
    const existing = this.getProject(projectId);
    if (!existing) return null;
    return this.saveProject({ ...existing, title: cleaned });
  }

  duplicateProject(projectId) {
    const existing = this.getProject(projectId);
    if (!existing) return null;
    return this.saveProject({
      ...existing,
      id: genId(),
      title: `${existing.title} (کپی)`,
      updatedAtEpochMs: Date.now()
    });
  }

  // --- Custom Styles ---
  listCustomStyles() {
    return this._readJsonSafe(this.stylesFile, []);
  }

  saveCustomStyle(name, config) {
    const cleaned = String(name || '').trim() || 'طرح اختصاصی من';
    const styles = this.listCustomStyles();
    const item = {
      id: genId(),
      name: cleaned,
      config: { ...config, customPresetName: cleaned },
      createdAtEpochMs: Date.now()
    };
    styles.unshift(item);
    this._writeJsonAtomic(this.stylesFile, styles);
    return item;
  }

  deleteCustomStyle(styleId) {
    const styles = this.listCustomStyles().filter((s) => s.id !== styleId);
    this._writeJsonAtomic(this.stylesFile, styles);
    return styles;
  }

  // --- Custom Page Vocabulary ---
  getVocabulary() {
    const data = this._readJsonSafe(this.vocabFile, { terms: [], replacements: [] });
    return {
      terms: Array.isArray(data.terms) ? data.terms : [],
      replacements: Array.isArray(data.replacements) ? data.replacements : []
    };
  }

  saveVocabulary(vocab) {
    const sanitized = {
      terms: Array.from(new Set((vocab.terms || []).map((t) => String(t || '').trim()).filter(Boolean))),
      replacements: (vocab.replacements || [])
        .filter((r) => r && String(r.wrong || '').trim())
        .map((r) => ({ wrong: String(r.wrong).trim(), correct: String(r.correct || '').trim() }))
    };
    this._writeJsonAtomic(this.vocabFile, sanitized);
    return sanitized;
  }

  // --- Custom Imported Fonts ---
  listCustomFonts() {
    try {
      const files = fs.readdirSync(this.paths.userFontsDir)
        .filter((f) => /\.(ttf|otf)$/i.test(f));
      return files.map((fileName) => ({
        id: `custom_${fileName}`,
        displayName: fileName.replace(/\.(ttf|otf)$/i, '').replace(/[_-]+/g, ' '),
        fileName,
        filePath: path.join(this.paths.userFontsDir, fileName)
      }));
    } catch {
      return [];
    }
  }

  importCustomFont(sourcePath) {
    if (!sourcePath || !fs.existsSync(sourcePath)) {
      throw new Error('فایل فونت انتخاب‌شده پیدا نشد.');
    }
    const ext = path.extname(sourcePath).toLowerCase();
    if (ext !== '.ttf' && ext !== '.otf') {
      throw new Error('لطفاً فایل فونت معتبر با پسوند .ttf یا .otf انتخاب کنید.');
    }
    const base = path.basename(sourcePath, ext).replace(/[\\/:*?"<>|]+/g, '_').slice(0, 48) || 'custom_font';
    const destName = `${base}${ext}`;
    const destPath = path.join(this.paths.userFontsDir, destName);
    fs.copyFileSync(sourcePath, destPath);
    return {
      id: `custom_${destName}`,
      displayName: base.replace(/[_-]+/g, ' '),
      fileName: destName,
      filePath: destPath
    };
  }

  deleteCustomFont(filePath) {
    if (filePath && filePath.startsWith(this.paths.userFontsDir) && fs.existsSync(filePath)) {
      fs.unlinkSync(filePath);
    }
    return this.listCustomFonts();
  }

  // --- App Settings ---
  getSettings() {
    return {
      preferredModelId: 'persian_large_v3_turbo_q5_0',
      exportDirectory: this.paths.defaultExportsDir,
      useHardwareEncoding: true,
      useWhisperGpu: true,
      whisperGpuDeviceIndex: 0,
      cpuThreads: 0, // 0 = auto optimal threads
      seenWelcomeTip: false,
      ...this._readJsonSafe(this.settingsFile, {})
    };
  }

  updateSettings(patch) {
    const merged = { ...this.getSettings(), ...(patch || {}) };
    this._writeJsonAtomic(this.settingsFile, merged);
    return merged;
  }
}

module.exports = { StudioStore };
