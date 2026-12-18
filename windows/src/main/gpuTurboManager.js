'use strict';

const fs = require('fs');
const path = require('path');
const http = require('http');
const https = require('https');
const { spawn } = require('child_process');

/**
 * Official ggml-org/whisper.cpp self-contained CUDA x64 packages (b5907):
 * Both include full cuBLAS + cuBLASLt + cudart + ggml-cuda.dll so users do NOT
 * need to install the multi-gigabyte NVIDIA CUDA Toolkit separately — only a
 * standard Windows GeForce / RTX / Quadro driver is required!
 */
const CUDA_ENGINE_VARIANTS = [
  {
    id: 'cuda124',
    title: 'توربو NVIDIA CUDA 12.4 (پیشنهادی)',
    badge: 'جدیدترین و سریع‌ترین',
    description: 'مناسب کارت‌های گرافیک RTX 20xx / 30xx / 40xx / 50xx و GTX 16xx/10xx با درایور ۵۵۰ به بالا',
    version: 'b5907',
    sizeMb: 702,
    expectedSizeBytes: 735_579_000,
    minDriverMajor: 550,
    downloadUrls: [
      'https://github.com/ggml-org/whisper.cpp/releases/download/b5907/whisper-bin-win-cuda-12.4.0-x64.zip'
    ]
  },
  {
    id: 'cuda118',
    title: 'توربو NVIDIA CUDA 11.8 (سازگار با درایور قدیمی‌تر)',
    badge: 'سازگاری بالا',
    description: 'مناسب سیستم‌هایی که درایور قدیمی‌تر NVIDIA (نسخه ۴۵۲ تا ۵۴۹) دارند',
    version: 'b5907',
    sizeMb: 731,
    expectedSizeBytes: 766_160_000,
    minDriverMajor: 452,
    downloadUrls: [
      'https://github.com/ggml-org/whisper.cpp/releases/download/b5907/whisper-bin-win-cuda-11.8.0-x64.zip'
    ]
  }
];

const VCREDIST_DLLS = [
  'msvcp140.dll',
  'vcomp140.dll',
  'vcruntime140.dll',
  'vcruntime140_1.dll'
];

const ESSENTIAL_CUDA_ENTRY_RE = /^(whisper-cli\.exe|whisper\.dll|ggml\.dll|ggml-base\.dll|ggml-cuda\.dll|ggml-cpu-[a-z0-9_]+\.dll|cublas64_\d+\.dll|cublasLt64_\d+\.dll|cudart64_\d+\.dll|nvrtc.*\.dll|nvblas64_\d+\.dll|cuinj64_\d+\.dll)$/i;

/**
 * NVIDIA CUDA Turbo Engine Manager for Whisper Speech-to-Text:
 * - Detects NVIDIA GPUs, VRAM, and exact driver version via nvidia-smi (with NVENC fallback)
 * - Auto-recommends CUDA 12.4 (driver >= 550) or CUDA 11.8 (older driver)
 * - Downloads official ggml-org/whisper.cpp CUDA x64 build with HTTP Range resume & cancel
 * - Selectively extracts only required Whisper + CUDA DLLs into an isolated userData\engines\cuda folder
 * - Copies bundled VC++/OpenMP DLLs and verifies whisper-cli.exe loads cleanly before activation
 * - Supports local official .zip import and clean 1-click uninstall!
 */
class GpuTurboManager {
  constructor(appPaths, ffmpegTools, store) {
    this.paths = appPaths;
    this.ffmpeg = ffmpegTools;
    this.store = store;
    this._hwCache = null;
    this.activeAbortController = null;
    this.downloadState = {
      status: 'idle', // idle | downloading | extracting | verifying | error
      variantId: null,
      downloadedBytes: 0,
      totalBytes: 0,
      speedBytesPerSec: 0,
      detail: '',
      error: null
    };
  }

  _runProcess(exePath, args, { cwd = undefined, timeoutMs = 8000 } = {}) {
    return new Promise((resolve, reject) => {
      const proc = spawn(exePath, args, { cwd, windowsHide: true });
      let stdout = '';
      let stderr = '';
      let settled = false;
      let timer = null;

      const finish = (err, res) => {
        if (settled) return;
        settled = true;
        if (timer) clearTimeout(timer);
        if (err) reject(err);
        else resolve(res);
      };

      if (timeoutMs > 0) {
        timer = setTimeout(() => {
          try { proc.kill('SIGKILL'); } catch {}
          finish(new Error('Process timed out'));
        }, timeoutMs);
      }

      proc.stdout.on('data', (d) => { stdout += d.toString('utf8'); });
      proc.stderr.on('data', (d) => { stderr += d.toString('utf8'); });
      proc.on('error', (err) => finish(err));
      proc.on('close', (code) => finish(null, { code, stdout, stderr }));
    });
  }

  _findNvidiaSmiExe() {
    const candidates = [
      path.join(process.env.SystemRoot || 'C:\\Windows', 'System32', 'nvidia-smi.exe'),
      'C:\\Program Files\\NVIDIA Corporation\\NVSMI\\nvidia-smi.exe',
      'nvidia-smi'
    ];
    for (const c of candidates) {
      if (c === 'nvidia-smi' || fs.existsSync(c)) return c;
    }
    return null;
  }

  async detectNvidiaHardware(forceRefresh = false) {
    if (this._hwCache && !forceRefresh) return this._hwCache;

    const gpus = [];
    const smiExe = this._findNvidiaSmiExe();
    if (smiExe) {
      try {
        const res = await this._runProcess(
          smiExe,
          ['--query-gpu=index,name,driver_version,memory.total', '--format=csv,noheader,nounits'],
          { timeoutMs: 4500 }
        );
        if (res.code === 0 && res.stdout) {
          for (const rawLine of res.stdout.split(/\r?\n/)) {
            const line = rawLine.trim();
            if (!line) continue;
            const parts = line.split(',').map((s) => s.trim());
            if (parts.length >= 2) {
              const index = Number.parseInt(parts[0], 10) || 0;
              const name = parts[1] || 'NVIDIA GPU';
              const driverVersion = parts[2] || '';
              const driverMajor = Number.parseInt((driverVersion.split('.')[0] || '0'), 10) || 0;
              const vramMb = Number.parseInt(parts[3] || '0', 10) || 0;
              gpus.push({ index, name, driverVersion, driverMajor, vramMb });
            }
          }
        }
      } catch {
        // nvidia-smi unavailable or failed; fall back to NVENC probe below
      }
    }

    let hwEncoder = null;
    try {
      hwEncoder = await this.ffmpeg.detectBestH264Encoder();
    } catch {
      hwEncoder = { id: 'libx264', label: 'x264 CPU' };
    }

    if (gpus.length === 0 && hwEncoder && hwEncoder.id === 'h264_nvenc') {
      gpus.push({
        index: 0,
        name: 'NVIDIA GeForce / Quadro GPU',
        driverVersion: '',
        driverMajor: 0,
        vramMb: 0
      });
    }

    const hasNvidia = gpus.length > 0;
    const primary = hasNvidia ? gpus[0] : null;
    let recommendedVariant = null;
    if (hasNvidia) {
      if (primary.driverMajor > 0 && primary.driverMajor < 550) {
        recommendedVariant = 'cuda118';
      } else {
        recommendedVariant = 'cuda124';
      }
    }

    this._hwCache = {
      hasNvidia,
      gpus,
      primaryGpu: primary,
      hwEncoder,
      recommendedVariant
    };
    return this._hwCache;
  }

  _readManifest() {
    try {
      const mp = path.join(this.paths.cudaEngineDir, 'manifest.json');
      if (!fs.existsSync(mp)) return null;
      return JSON.parse(fs.readFileSync(mp, 'utf8'));
    } catch {
      return null;
    }
  }

  isCudaEngineInstalled() {
    const dir = this.paths.cudaEngineDir;
    if (!dir || !fs.existsSync(dir)) return false;
    const required = ['whisper-cli.exe', 'whisper.dll', 'ggml.dll', 'ggml-base.dll', 'ggml-cuda.dll'];
    for (const f of required) {
      if (!fs.existsSync(path.join(dir, f))) return false;
    }
    try {
      const files = fs.readdirSync(dir);
      return files.some((f) => /^cublas64_\d+\.dll$/i.test(f));
    } catch {
      return false;
    }
  }

  _getInstalledSizeBytes() {
    try {
      if (!fs.existsSync(this.paths.cudaEngineDir)) return 0;
      let total = 0;
      for (const f of fs.readdirSync(this.paths.cudaEngineDir)) {
        const st = fs.statSync(path.join(this.paths.cudaEngineDir, f));
        if (st.isFile()) total += st.size;
      }
      return total;
    } catch {
      return 0;
    }
  }

  async getStatus(forceRefresh = false) {
    const hw = await this.detectNvidiaHardware(forceRefresh);
    const settings = this.store.getSettings();
    const installed = this.isCudaEngineInstalled();
    const manifest = installed ? this._readManifest() : null;
    const active = Boolean(installed && hw.hasNvidia && settings.useWhisperGpu !== false);

    return {
      hasNvidia: hw.hasNvidia,
      gpus: hw.gpus,
      primaryGpu: hw.primaryGpu,
      hwEncoder: hw.hwEncoder,
      recommendedVariant: hw.recommendedVariant,
      installed,
      enabledInSettings: settings.useWhisperGpu !== false,
      deviceIndex: Number(settings.whisperGpuDeviceIndex || 0),
      active,
      installedVariant: manifest ? manifest.variantId : null,
      installedVersion: manifest ? manifest.version : null,
      installedSizeBytes: installed ? this._getInstalledSizeBytes() : 0,
      cudaEngineDir: this.paths.cudaEngineDir,
      variants: CUDA_ENGINE_VARIANTS,
      downloadState: { ...this.downloadState }
    };
  }

  /**
   * Resolves whether Whisper should run on NVIDIA CUDA GPU or bundled OpenBLAS CPU.
   */
  async resolveWhisperRuntime(options = {}) {
    const settings = this.store.getSettings();
    const wantGpu = options.useWhisperGpu !== undefined
      ? Boolean(options.useWhisperGpu)
      : settings.useWhisperGpu !== false;

    const installed = this.isCudaEngineInstalled();
    const hw = await this.detectNvidiaHardware();

    if (wantGpu && installed && hw.hasNvidia) {
      const devIdx = Math.max(0, Math.min(Math.max(0, hw.gpus.length - 1), Number(settings.whisperGpuDeviceIndex || 0)));
      const gpuName = (hw.gpus[devIdx] && hw.gpus[devIdx].name) || 'NVIDIA CUDA GPU';
      return {
        useGpu: true,
        exePath: path.join(this.paths.cudaEngineDir, 'whisper-cli.exe'),
        binDir: this.paths.cudaEngineDir,
        deviceIndex: devIdx,
        gpuName,
        engineLabel: `NVIDIA CUDA (${gpuName})`
      };
    }

    return {
      useGpu: false,
      exePath: this.paths.whisperCliPath,
      binDir: this.paths.binDir,
      deviceIndex: 0,
      gpuName: null,
      engineLabel: 'CPU OpenBLAS'
    };
  }

  cancelDownload() {
    if (this.activeAbortController) {
      this.activeAbortController.abort();
      this.activeAbortController = null;
    }
    this.downloadState = {
      status: 'idle',
      variantId: null,
      downloadedBytes: 0,
      totalBytes: 0,
      speedBytesPerSec: 0,
      detail: '',
      error: null
    };
  }

  async installVariant(variantId, onProgress) {
    const variant = CUDA_ENGINE_VARIANTS.find((v) => v.id === variantId) || CUDA_ENGINE_VARIANTS[0];
    this.cancelDownload();

    const controller = new AbortController();
    this.activeAbortController = controller;

    const partPath = path.join(this.paths.cacheDir, `whisper_${variant.id}_${variant.version}.zip.part`);
    const zipPath = path.join(this.paths.cacheDir, `whisper_${variant.id}_${variant.version}.zip`);

    let lastErr = null;
    for (const url of variant.downloadUrls) {
      if (controller.signal.aborted) break;
      try {
        await this._downloadWithResume(url, partPath, variant, controller.signal, onProgress);

        if (fs.existsSync(zipPath)) fs.unlinkSync(zipPath);
        fs.renameSync(partPath, zipPath);

        await this._extractAndActivateZip(zipPath, variant.id, variant.version, onProgress);
        try { fs.unlinkSync(zipPath); } catch {}

        this.store.updateSettings({ useWhisperGpu: true });
        this.downloadState = {
          status: 'idle',
          variantId: null,
          downloadedBytes: 0,
          totalBytes: 0,
          speedBytesPerSec: 0,
          detail: '',
          error: null
        };
        this.activeAbortController = null;
        onProgress && onProgress({ ...this.downloadState });
        return await this.getStatus(true);
      } catch (err) {
        if (controller.signal.aborted || err.name === 'AbortError') {
          this.downloadState = {
            status: 'idle',
            variantId: null,
            downloadedBytes: 0,
            totalBytes: 0,
            speedBytesPerSec: 0,
            detail: '',
            error: null
          };
          this.activeAbortController = null;
          onProgress && onProgress({ ...this.downloadState });
          throw new Error('دانلود موتور توربو CUDA متوقف شد.');
        }
        lastErr = err;
      }
    }

    const msg = (lastErr && lastErr.message) || 'خطا در دانلود موتور NVIDIA CUDA. لطفاً اتصال اینترنت را بررسی کنید.';
    this.downloadState = {
      status: 'error',
      variantId: variant.id,
      downloadedBytes: 0,
      totalBytes: variant.expectedSizeBytes,
      speedBytesPerSec: 0,
      detail: msg,
      error: msg
    };
    this.activeAbortController = null;
    onProgress && onProgress({ ...this.downloadState });
    throw new Error(msg);
  }

  async importLocalZip(zipFilePath, onProgress) {
    if (!zipFilePath || !fs.existsSync(zipFilePath)) {
      throw new Error('فایل فشرده انتخاب‌شده پیدا نشد.');
    }
    const lower = path.basename(zipFilePath).toLowerCase();
    const guessedVariant = lower.includes('11.8') ? 'cuda118' : 'cuda124';
    try {
      await this._extractAndActivateZip(zipFilePath, guessedVariant, 'local-import', onProgress);
      this.store.updateSettings({ useWhisperGpu: true });
      this.downloadState = {
        status: 'idle',
        variantId: null,
        downloadedBytes: 0,
        totalBytes: 0,
        speedBytesPerSec: 0,
        detail: '',
        error: null
      };
      onProgress && onProgress({ ...this.downloadState });
      return await this.getStatus(true);
    } catch (err) {
      this.downloadState = {
        status: 'error',
        variantId: guessedVariant,
        downloadedBytes: 0,
        totalBytes: 0,
        speedBytesPerSec: 0,
        detail: err.message,
        error: err.message
      };
      onProgress && onProgress({ ...this.downloadState });
      throw err;
    }
  }

  async uninstallCudaEngine() {
    this.cancelDownload();
    try {
      if (fs.existsSync(this.paths.cudaEngineDir)) {
        fs.rmSync(this.paths.cudaEngineDir, { recursive: true, force: true });
      }
      // Clean any leftover .part downloads
      for (const f of fs.readdirSync(this.paths.cacheDir)) {
        if (/^whisper_cuda.*\.zip(\.part)?$/i.test(f)) {
          try { fs.unlinkSync(path.join(this.paths.cacheDir, f)); } catch {}
        }
      }
    } catch {
      // ignore cleanup issues
    }
    return await this.getStatus(true);
  }

  async _extractAndActivateZip(zipPath, variantId, version, onProgress) {
    const stagingDir = path.join(this.paths.userEnginesDir, `cuda_staging_${Date.now()}`);
    fs.mkdirSync(stagingDir, { recursive: true });

    try {
      this.downloadState = {
        status: 'extracting',
        variantId,
        downloadedBytes: 1,
        totalBytes: 1,
        speedBytesPerSec: 0,
        detail: 'در حال استخراج فایل‌های موتور CUDA (لطفاً چند ثانیه صبر کنید)...',
        error: null
      };
      onProgress && onProgress({ ...this.downloadState });

      await this._extractEssentialCudaFiles(zipPath, stagingDir);

      this.downloadState = {
        status: 'verifying',
        variantId,
        downloadedBytes: 1,
        totalBytes: 1,
        speedBytesPerSec: 0,
        detail: 'در حال بررسی سلامت فایل‌های CUDA و آماده‌سازی کتابخانه‌های ویندوز...',
        error: null
      };
      onProgress && onProgress({ ...this.downloadState });

      // Copy bundled VC++/OpenMP runtimes so bare Windows 10/11 machines never miss VCRUNTIME140.dll
      for (const dll of VCREDIST_DLLS) {
        const src = path.join(this.paths.binDir, dll);
        const dst = path.join(stagingDir, dll);
        if (fs.existsSync(src) && !fs.existsSync(dst)) {
          fs.copyFileSync(src, dst);
        }
      }

      const extracted = fs.readdirSync(stagingDir);
      const hasCore = ['whisper-cli.exe', 'whisper.dll', 'ggml.dll', 'ggml-base.dll', 'ggml-cuda.dll']
        .every((f) => fs.existsSync(path.join(stagingDir, f)));
      const hasCublas = extracted.some((f) => /^cublas64_\d+\.dll$/i.test(f));

      if (!hasCore || !hasCublas) {
        throw new Error('فایل ZIP فاقد کتابخانه‌های کامل CUDA (ggml-cuda.dll و cublas64) است. لطفاً بسته رسمی whisper.cpp CUDA را استفاده کنید.');
      }

      // Quick loader sanity check: ensure whisper-cli.exe starts cleanly with all DLL dependencies satisfied
      const probe = await this._runProcess(path.join(stagingDir, 'whisper-cli.exe'), ['--help'], {
        cwd: stagingDir,
        timeoutMs: 12000
      });
      if (probe.code !== 0 && !/usage:|whisper/i.test((probe.stdout || '') + (probe.stderr || ''))) {
        throw new Error(`خطا در بررسی اجرای موتور CUDA (کد ${probe.code}). لطفاً درایور کارت گرافیک NVIDIA را بررسی کنید.`);
      }

      // Atomic directory swap
      const backupDir = `${this.paths.cudaEngineDir}_old_${Date.now()}`;
      if (fs.existsSync(this.paths.cudaEngineDir)) {
        fs.renameSync(this.paths.cudaEngineDir, backupDir);
      }
      fs.renameSync(stagingDir, this.paths.cudaEngineDir);
      try {
        if (fs.existsSync(backupDir)) fs.rmSync(backupDir, { recursive: true, force: true });
      } catch {}

      fs.writeFileSync(
        path.join(this.paths.cudaEngineDir, 'manifest.json'),
        JSON.stringify({
          variantId,
          version,
          installedAt: new Date().toISOString(),
          files: fs.readdirSync(this.paths.cudaEngineDir)
        }, null, 2),
        'utf8'
      );
    } catch (err) {
      try { fs.rmSync(stagingDir, { recursive: true, force: true }); } catch {}
      throw err;
    }
  }

  _extractEssentialCudaFiles(zipPath, destDir) {
    return new Promise((resolve, reject) => {
      // Selective extraction using Windows built-in .NET ZipFile (supports >4GB ZIP64, zero external deps!)
      const psScript = [
        '$ErrorActionPreference = "Stop"',
        'Add-Type -AssemblyName System.IO.Compression.FileSystem',
        '$zip = [System.IO.Compression.ZipFile]::OpenRead($env:ZIRNEVIS_ZIP_SRC)',
        'try {',
        '  $re = [regex]::new($env:ZIRNEVIS_ZIP_REGEX, [System.Text.RegularExpressions.RegexOptions]::IgnoreCase)',
        '  $count = 0',
        '  foreach ($entry in $zip.Entries) {',
        '    if ([string]::IsNullOrEmpty($entry.Name)) { continue }',
        '    if ($re.IsMatch($entry.Name)) {',
        '      $outPath = Join-Path $env:ZIRNEVIS_ZIP_DST $entry.Name',
        '      [System.IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $outPath, $true)',
        '      $count++',
        '    }',
        '  }',
        '  Write-Output "EXTRACTED_COUNT=$count"',
        '} finally {',
        '  $zip.Dispose()',
        '}'
      ].join('; ');

      const proc = spawn('powershell.exe', ['-NoProfile', '-NonInteractive', '-Command', psScript], {
        windowsHide: true,
        env: {
          ...process.env,
          ZIRNEVIS_ZIP_SRC: zipPath,
          ZIRNEVIS_ZIP_DST: destDir,
          ZIRNEVIS_ZIP_REGEX: ESSENTIAL_CUDA_ENTRY_RE.source
        }
      });

      let stdout = '';
      let stderr = '';
      proc.stdout.on('data', (d) => { stdout += d.toString('utf8'); });
      proc.stderr.on('data', (d) => { stderr += d.toString('utf8'); });
      proc.on('error', reject);
      proc.on('close', (code) => {
        if (code === 0) {
          const m = stdout.match(/EXTRACTED_COUNT=(\d+)/);
          const count = m ? Number(m[1]) : 0;
          if (count < 5) {
            return reject(new Error('فایل‌های موتور CUDA درون آرشیو ZIP یافت نشدند.'));
          }
          resolve(count);
        } else {
          reject(new Error(`خطا در استخراج فایل ZIP موتور CUDA: ${stderr.slice(-500) || `کد ${code}`}`));
        }
      });
    });
  }

  _downloadWithResume(initialUrl, partPath, variant, signal, onProgress) {
    return new Promise((resolve, reject) => {
      let existingBytes = fs.existsSync(partPath) ? fs.statSync(partPath).size : 0;
      if (existingBytes > variant.expectedSizeBytes * 1.15) {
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

        const req = mod.get(parsed, { headers, timeout: 35000 }, (res) => {
          if ([301, 302, 303, 307, 308].includes(res.statusCode) && res.headers.location) {
            res.resume();
            return fetchRedirect(new URL(res.headers.location, targetUrl).toString(), depth + 1);
          }

          const isPartial = res.statusCode === 206;
          if (res.statusCode !== 200 && !isPartial) {
            res.resume();
            return reject(new Error(`خطای سرور هنگام دانلود موتور CUDA (کد ${res.statusCode})`));
          }

          if (!isPartial && existingBytes > 0) {
            try { fs.unlinkSync(partPath); } catch {}
            existingBytes = 0;
          }

          const contentLen = Number(res.headers['content-length'] || 0);
          const totalBytes = contentLen > 0
            ? (isPartial ? existingBytes + contentLen : contentLen)
            : variant.expectedSizeBytes;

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

          res.on('data', (chunk) => {
            downloaded += chunk.length;
            bytesSinceTick += chunk.length;
            const now = Date.now();
            if (now - lastTick >= 250) {
              const dt = Math.max(0.05, (now - lastTick) / 1000);
              const speed = Math.round(bytesSinceTick / dt);
              this.downloadState = {
                status: 'downloading',
                variantId: variant.id,
                downloadedBytes: downloaded,
                totalBytes,
                speedBytesPerSec: speed,
                detail: 'در حال دانلود بسته رسمی NVIDIA CUDA...',
                error: null
              };
              onProgress && onProgress({ ...this.downloadState });
              lastTick = now;
              bytesSinceTick = 0;
            }
          });

          res.pipe(out);

          out.on('finish', () => {
            signal.removeEventListener('abort', onAbort);
            resolve();
          });
          out.on('error', (err) => {
            signal.removeEventListener('abort', onAbort);
            reject(err);
          });
          res.on('error', (err) => {
            signal.removeEventListener('abort', onAbort);
            out.destroy();
            reject(err);
          });
        });

        req.on('timeout', () => {
          req.destroy(new Error('مهلت اتصال به سرور دانلود به پایان رسید.'));
        });
        req.on('error', reject);
      };

      fetchRedirect(initialUrl, 0);
    });
  }
}

module.exports = { GpuTurboManager, CUDA_ENGINE_VARIANTS, ESSENTIAL_CUDA_ENTRY_RE };
