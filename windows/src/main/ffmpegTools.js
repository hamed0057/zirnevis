'use strict';

const fs = require('fs');
const path = require('path');
const { spawn } = require('child_process');
const { once } = require('events');
const { computeOutputDimensions, computeSafeOverlayDimensions } = require('../shared/constants');

/**
 * FFmpeg & FFprobe Pro Desktop Media Engine:
 * - Auto-probes Windows hardware encoders (NVIDIA NVENC -> Intel QSV -> AMD AMF -> libx264 CPU)
 * - Accurate ffprobe metadata (including rotation tags, FPS, audio/video streams)
 * - 16kHz Mono Float32 PCM extraction with optional highpass/loudnorm/afftdn voice denoise
 * - High-resolution audio waveform peaks for the 1x-8x zoomable desktop timeline
 * - Instant proxy preview builder for exotic codecs (MKV/AVI/WMV/10-bit HEVC)
 * - Streaming PNG-pipe Export Session supporting:
 *     1) Burned Video MP4 (Original / 4K / 1080p / 720p, 8 Aspect Ratios, Blur BG, Zoom, Mirror, Trim)
 *     2) Transparent Alpha Channel MOV (ProRes 4444 yuva444p10le — Premiere Pro / After Effects / DaVinci!)
 *     3) Transparent Alpha Channel WebM (VP9 yuva420p — CapCut Desktop / OBS!)
 *     4) Green Screen Chroma Key MP4 (#00FF00)
 *     5) Pure Black Overlay MP4 (#000000)
 *     6) Audio-Only & Audiogram MP4 exports!
 */
class FfmpegTools {
  constructor(appPaths) {
    this.paths = appPaths;
    this._hwEncoderCache = null;
  }

  _runProcess(exePath, args, { timeoutMs = 0, signal = null } = {}) {
    return new Promise((resolve, reject) => {
      const proc = spawn(exePath, args, { windowsHide: true });
      let stdout = '';
      let stderr = '';
      let timer = null;
      let settled = false;

      const finish = (err, res) => {
        if (settled) return;
        settled = true;
        if (timer) clearTimeout(timer);
        if (signal && onAbort) signal.removeEventListener('abort', onAbort);
        if (err) reject(err);
        else resolve(res);
      };

      const onAbort = () => {
        try { proc.kill('SIGKILL'); } catch {}
        finish(Object.assign(new Error('عملیات توسط کاربر لغو شد'), { name: 'AbortError' }));
      };
      if (signal) {
        if (signal.aborted) return onAbort();
        signal.addEventListener('abort', onAbort, { once: true });
      }
      if (timeoutMs > 0) {
        timer = setTimeout(() => {
          try { proc.kill('SIGKILL'); } catch {}
          finish(new Error('زمان اجرای پردازش به پایان رسید.'));
        }, timeoutMs);
      }

      proc.stdout.on('data', (d) => { stdout += d.toString('utf8'); });
      proc.stderr.on('data', (d) => { stderr += d.toString('utf8'); });
      proc.on('error', (err) => finish(err));
      proc.on('close', (code) => {
        if (code === 0) finish(null, { stdout, stderr, code });
        else finish(new Error(stderr.slice(-800) || `Process exited with code ${code}`));
      });
    });
  }

  /**
   * Probes whether this Windows PC has a working NVIDIA NVENC, Intel QSV, or AMD AMF H.264 encoder,
   * falling back cleanly to universal libx264 CPU so export NEVER fails on any Windows machine!
   */
  async detectBestH264Encoder() {
    if (this._hwEncoderCache) return this._hwEncoderCache;

    const candidates = [
      { id: 'h264_nvenc', label: 'NVIDIA NVENC (کارت گرافیک)', extraArgs: ['-preset', 'p5', '-cq', '20'] },
      { id: 'h264_qsv', label: 'Intel QuickSync (شتاب‌دهنده اینتل)', extraArgs: ['-global_quality', '21'] },
      { id: 'h264_amf', label: 'AMD AMF (کارت گرافیک AMD)', extraArgs: ['-quality', 'balanced', '-qp_i', '20', '-qp_p', '20'] }
    ];

    for (const c of candidates) {
      try {
        await this._runProcess(
          this.paths.ffmpegPath,
          ['-hide_banner', '-loglevel', 'error', '-f', 'lavfi', '-i', 'color=c=black:s=256x256:d=0.1', '-frames:v', '2', '-c:v', c.id, '-f', 'null', '-'],
          { timeoutMs: 4500 }
        );
        this._hwEncoderCache = c;
        return c;
      } catch {
        // Not available on this PC, test next candidate
      }
    }

    this._hwEncoderCache = {
      id: 'libx264',
      label: 'پردازنده مرکزی (x264 فوق‌سازگار)',
      extraArgs: ['-preset', 'medium', '-crf', '19']
    };
    return this._hwEncoderCache;
  }

  async probeMedia(filePath) {
    if (!filePath || !fs.existsSync(filePath)) {
      throw new Error('فایل انتخاب‌شده در سیستم یافت نشد.');
    }
    const { stdout } = await this._runProcess(this.paths.ffprobePath, [
      '-v', 'quiet',
      '-print_format', 'json',
      '-show_format',
      '-show_streams',
      filePath
    ], { timeoutMs: 20000 });

    const info = JSON.parse(stdout || '{}');
    const streams = Array.isArray(info.streams) ? info.streams : [];
    const format = info.format || {};

    const videoStream = streams.find((s) => s.codec_type === 'video' && (!s.disposition || !s.disposition.attached_pic));
    const audioStream = streams.find((s) => s.codec_type === 'audio');

    if (!videoStream && !audioStream) {
      throw new Error('فایل انتخاب‌شده فاقد ترک ویدیو یا صوتی معتبر است.');
    }

    const hasVideo = Boolean(videoStream);
    const hasAudio = Boolean(audioStream);

    let rotation = 0;
    if (videoStream) {
      if (videoStream.tags && videoStream.tags.rotate) {
        rotation = Number(videoStream.tags.rotate) || 0;
      } else if (Array.isArray(videoStream.side_data_list)) {
        const rotData = videoStream.side_data_list.find((sd) => typeof sd.rotation === 'number');
        if (rotData) rotation = Math.abs(Math.round(rotData.rotation));
      }
    }
    rotation = ((rotation % 360) + 360) % 360;
    const isSwapped = rotation === 90 || rotation === 270;

    const rawW = videoStream ? Number(videoStream.width) || 1080 : 1080;
    const rawH = videoStream ? Number(videoStream.height) || 1920 : 1920;
    const displayWidth = isSwapped ? rawH : rawW;
    const displayHeight = isSwapped ? rawW : rawH;

    let fps = 30;
    if (videoStream && videoStream.avg_frame_rate && videoStream.avg_frame_rate !== '0/0') {
      const [num, den] = videoStream.avg_frame_rate.split('/').map(Number);
      if (num > 0 && den > 0) fps = Math.max(15, Math.min(60, Math.round((num / den) * 100) / 100));
    }

    const durSec = Number(format.duration)
      || Number(videoStream && videoStream.duration)
      || Number(audioStream && audioStream.duration)
      || 0;
    const durationMs = Math.max(500, Math.round(durSec * 1000));

    return {
      filePath,
      fileName: path.basename(filePath),
      title: path.basename(filePath, path.extname(filePath)) || 'پروژه جدید',
      hasVideo,
      hasAudio,
      isAudioOnly: !hasVideo && hasAudio,
      videoCodec: videoStream ? videoStream.codec_name : null,
      audioCodec: audioStream ? audioStream.codec_name : null,
      width: displayWidth,
      height: displayHeight,
      rotationDegrees: rotation,
      fps,
      durationMs
    };
  }

  /**
   * Extracts 16kHz Mono Float32 PCM samples + writes clean 16-bit 16kHz mono WAV slices
   * with studio highpass (65Hz rumble removal), optional spectral denoise (afftdn), and loudness normalization!
   */
  async extract16kMonoFloat32(filePath, { enableDenoiser = false, signal = null } = {}) {
    const filters = ['highpass=f=65'];
    if (enableDenoiser) {
      filters.push('afftdn=nf=-24');
    }
    filters.push('dynaudnorm=f=150:g=11:p=0.92');

    return new Promise((resolve, reject) => {
      const args = [
        '-hide_banner', '-loglevel', 'error',
        '-i', filePath,
        '-vn',
        '-af', filters.join(','),
        '-ac', '1',
        '-ar', '16000',
        '-f', 'f32le',
        'pipe:1'
      ];
      const proc = spawn(this.paths.ffmpegPath, args, { windowsHide: true });
      const chunks = [];
      let stderr = '';
      let settled = false;

      const finish = (err, data) => {
        if (settled) return;
        settled = true;
        if (signal && onAbort) signal.removeEventListener('abort', onAbort);
        if (err) reject(err);
        else resolve(data);
      };

      const onAbort = () => {
        try { proc.kill('SIGKILL'); } catch {}
        finish(Object.assign(new Error('استخراج صدا لغو شد'), { name: 'AbortError' }));
      };
      if (signal) {
        if (signal.aborted) return onAbort();
        signal.addEventListener('abort', onAbort, { once: true });
      }

      proc.stdout.on('data', (d) => chunks.push(d));
      proc.stderr.on('data', (d) => { stderr += d.toString('utf8'); });
      proc.on('error', (e) => finish(e));
      proc.on('close', (code) => {
        if (code !== 0) {
          return finish(new Error(stderr || 'خطا در استخراج صدای فایل رسانه‌ای'));
        }
        const totalBuf = Buffer.concat(chunks);
        const sampleCount = Math.floor(totalBuf.byteLength / 4);
        if (sampleCount === 0) {
          return finish(new Error('صدایی در این فایل یافت نشد.'));
        }
        const floats = new Float32Array(sampleCount);
        for (let i = 0; i < sampleCount; i++) {
          floats[i] = totalBuf.readFloatLE(i * 4);
        }
        finish(null, floats);
      });
    });
  }

  /**
   * Writes a slice of 16kHz Mono Float32Array into a standard 16-bit PCM WAV file for whisper-cli.exe.
   */
  writeFloat32SliceToWav(samples, startSample, endSample, wavPath) {
    const count = Math.max(0, endSample - startSample);
    const dataBytes = count * 2;
    const buf = Buffer.allocUnsafe(44 + dataBytes);

    buf.write('RIFF', 0, 4, 'ascii');
    buf.writeUInt32LE(36 + dataBytes, 4);
    buf.write('WAVE', 8, 4, 'ascii');
    buf.write('fmt ', 12, 4, 'ascii');
    buf.writeUInt32LE(16, 16); // PCM chunk size
    buf.writeUInt16LE(1, 20);  // PCM format
    buf.writeUInt16LE(1, 22);  // Mono
    buf.writeUInt32LE(16000, 24);
    buf.writeUInt32LE(32000, 28); // byte rate
    buf.writeUInt16LE(2, 32);  // block align
    buf.writeUInt16LE(16, 34); // bits per sample
    buf.write('data', 36, 4, 'ascii');
    buf.writeUInt32LE(dataBytes, 40);

    let offset = 44;
    for (let i = startSample; i < endSample; i++) {
      const clamped = Math.max(-1, Math.min(1, samples[i]));
      const int16 = clamped < 0 ? Math.round(clamped * 32768) : Math.round(clamped * 32767);
      buf.writeInt16LE(Math.max(-32768, Math.min(32767, int16)), offset);
      offset += 2;
    }
    fs.writeFileSync(wavPath, buf);
  }

  /**
   * Computes normalized waveform peaks (e.g. 320 bars) from any video/audio file for the timeline.
   */
  async extractWaveformPeaks(filePath, barCount = 320) {
    const samples = await this.extract16kMonoFloat32(filePath, { enableDenoiser: false });
    const count = Math.max(32, Math.min(1000, barCount));
    const step = Math.max(1, Math.floor(samples.length / count));
    const peaks = new Array(count);
    let maxRms = 0.01;

    for (let b = 0; b < count; b++) {
      const start = b * step;
      const end = Math.min(samples.length, start + step);
      let sumSq = 0;
      for (let i = start; i < end; i++) {
        sumSq += samples[i] * samples[i];
      }
      const rms = Math.sqrt(sumSq / Math.max(1, end - start));
      peaks[b] = rms;
      if (rms > maxRms) maxRms = rms;
    }

    for (let b = 0; b < count; b++) {
      peaks[b] = Math.max(0.06, Math.min(1, peaks[b] / maxRms));
    }
    return peaks;
  }

  /**
   * Extracts a lightweight JPG thumbnail for project cards and Blur BG live preview.
   */
  async extractThumbnail(videoPath, outJpgPath) {
    await this._runProcess(this.paths.ffmpegPath, [
      '-hide_banner', '-loglevel', 'error', '-y',
      '-ss', '0.5',
      '-i', videoPath,
      '-frames:v', '1',
      '-vf', 'scale=480:-2',
      '-q:v', '4',
      outJpgPath
    ], { timeoutMs: 15000 });
    return outJpgPath;
  }

  /**
   * Builds a lightweight H.264/AAC browser-compatible preview proxy if the source video uses
   * an exotic codec (e.g., MKV/AVI/WMV/10-bit HEVC/ProRes) that Chromium cannot play natively.
   */
  async buildPreviewProxy(videoPath, outMp4Path) {
    if (fs.existsSync(outMp4Path) && fs.statSync(outMp4Path).size > 1024) {
      return outMp4Path;
    }
    await this._runProcess(this.paths.ffmpegPath, [
      '-hide_banner', '-loglevel', 'error', '-y',
      '-i', videoPath,
      '-vf', 'scale=\'min(1280,iw)\':-2',
      '-c:v', 'libx264', '-preset', 'ultrafast', '-crf', '24', '-pix_fmt', 'yuv420p',
      '-c:a', 'aac', '-b:a', '128k',
      '-movflags', '+faststart',
      outMp4Path
    ], { timeoutMs: 180000 });
    return outMp4Path;
  }

  /**
   * Opens a high-speed FFmpeg export session that reads PNG overlay frames from stdin
   * (with instant cached-buffer reuse for static/silent frames!) and produces:
   * - BURNED_VIDEO (MP4 H.264 with auto GPU/CPU, 8 aspect ratios, Blur BG, Zoom, Mirror, Trim)
   * - ALPHA_MOV (Apple ProRes 4444 with REAL Alpha Channel for Premiere Pro / After Effects / DaVinci!)
   * - ALPHA_WEBM (WebM VP9 with REAL Alpha Channel for CapCut Desktop / OBS!)
   * - GREEN_SCREEN (MP4 H.264 with #00FF00 Chroma Key background)
   * - BLACK_SCREEN (MP4 H.264 with #000000 Overlay background)
   */
  async createStreamingExportSession({
    project,
    qualityId,
    exportMode,
    fpsChoice,
    bitrateQuality,
    outputPath,
    useHardwareEncoding = true,
    forceCpuX264 = false,
    onProgress
  }) {
    const srcW = project.videoWidth || 1080;
    const srcH = project.videoHeight || 1920;
    const { width: outW, height: outH } = computeOutputDimensions(srcW, srcH, project.aspectRatio || 'ORIGINAL', qualityId || 'FULL_HD_1080P');
    const { width: ovW, height: ovH } = computeSafeOverlayDimensions(outW, outH);

    const durMs = Math.max(1000, project.durationMs || 1000);
    const trimStartMs = Math.max(0, project.trimStartMs || 0);
    const trimEndMs = project.trimEndMs > trimStartMs && project.trimEndMs <= Math.max(durMs, project.trimEndMs)
      ? project.trimEndMs
      : durMs;
    const exportDurationMs = Math.max(500, trimEndMs - trimStartMs);
    const exportDurSec = exportDurationMs / 1000;

    const rawFps = Number(project.fps || 30);
    const fps = fpsChoice === '60'
      ? 60
      : fpsChoice === '30'
        ? 30
        : (rawFps < 20 ? 30 : Math.max(24, Math.min(60, Math.round(rawFps))));
    const totalFrames = Math.max(1, Math.ceil(exportDurSec * fps));

    const hwEnc = useHardwareEncoding ? await this.detectBestH264Encoder() : {
      id: 'libx264',
      label: 'پردازنده مرکزی (x264)',
      extraArgs: ['-preset', 'medium', '-crf', '19']
    };

    const crfVal = bitrateQuality === 'HIGH' ? '16' : bitrateQuality === 'SMALL' ? '24' : '19';
    const encoderArgs = hwEnc.id === 'libx264'
      ? ['-c:v', 'libx264', '-preset', 'medium', '-crf', crfVal, '-pix_fmt', 'yuv420p']
      : ['-c:v', hwEnc.id, ...hwEnc.extraArgs, '-pix_fmt', 'yuv420p'];

    const isTransparentAlpha = exportMode === 'ALPHA_MOV' || exportMode === 'ALPHA_WEBM';
    const isSolidOverlay = exportMode === 'GREEN_SCREEN' || exportMode === 'BLACK_SCREEN';
    const isAudioOnlyOverlay = Boolean(project.isAudioOnly) || isTransparentAlpha || isSolidOverlay;

    const buildArgs = (forceCpuX264) => {
      const vEnc = forceCpuX264
        ? ['-c:v', 'libx264', '-preset', 'medium', '-crf', crfVal, '-pix_fmt', 'yuv420p']
        : encoderArgs;

      const args = ['-hide_banner', '-loglevel', 'error', '-y'];

      if (isAudioOnlyOverlay) {
        // Input 0: PNG overlay pipe (with transparent, green, or black background rendered by Canvas!)
        args.push('-f', 'image2pipe', '-vcodec', 'png', '-framerate', String(fps), '-i', 'pipe:0');

        // Input 1: Audio from source file (trimmed cleanly)
        if (project.videoPath && fs.existsSync(project.videoPath)) {
          if (trimStartMs > 50) args.push('-ss', (trimStartMs / 1000).toFixed(3));
          args.push('-t', exportDurSec.toFixed(3));
          args.push('-i', project.videoPath);
        }

        const fmtSuffix = exportMode === 'ALPHA_MOV'
          ? ',format=yuva444p10le'
          : exportMode === 'ALPHA_WEBM'
            ? ',format=yuva420p'
            : '';
        const scaleOverlay = ovW !== outW || ovH !== outH
          ? `[0:v]scale=${outW}:${outH}:flags=lanczos${fmtSuffix}[vout]`
          : (fmtSuffix ? `[0:v]${fmtSuffix.slice(1)}[vout]` : `[0:v]null[vout]`);
        args.push('-filter_complex', scaleOverlay, '-map', '[vout]');

        if (project.videoPath && fs.existsSync(project.videoPath)) {
          args.push('-map', '1:a?');
        }

        if (exportMode === 'ALPHA_MOV') {
          args.push('-c:v', 'prores_ks', '-profile:v', '4444', '-alpha_bits', '16', '-vendor', 'apl0', '-bits_per_mb', '8000', '-pix_fmt', 'yuva444p10le');
          args.push('-c:a', 'pcm_s16le');
        } else if (exportMode === 'ALPHA_WEBM') {
          args.push('-c:v', 'libvpx-vp9', '-crf', '22', '-b:v', '0', '-pix_fmt', 'yuva420p', '-auto-alt-ref', '0', '-deadline', 'good', '-cpu-used', '4');
          args.push('-c:a', 'libopus', '-b:a', '160k');
        } else {
          args.push(...vEnc, '-c:a', 'aac', '-b:a', '192k', '-movflags', '+faststart');
        }
        args.push('-shortest', outputPath);
        return args;
      }

      // BURNED_VIDEO mode: Input 0 = source video (trimmed), Input 1 = PNG transparent subtitle overlay pipe!
      if (trimStartMs > 50) args.push('-ss', (trimStartMs / 1000).toFixed(3));
      args.push('-t', exportDurSec.toFixed(3));
      args.push('-i', project.videoPath);
      args.push('-f', 'image2pipe', '-vcodec', 'png', '-framerate', String(fps), '-i', 'pipe:0');

      const zoom = Math.max(1.0, Math.min(1.8, Number(project.videoZoom || 1)));
      const mirror = Boolean(project.mirrorVideoHorizontally);
      const fitMode = project.frameFitMode || 'FIT';
      const aspectRatio = project.aspectRatio || 'ORIGINAL';
      const blurRadius = Math.max(8, Math.min(36, Number(project.blurBgRadius || 22)));

      const preOps = [];
      if (mirror) preOps.push('hflip');
      if (zoom > 1.01) {
        preOps.push(`crop=iw/${zoom.toFixed(4)}:ih/${zoom.toFixed(4)}:(iw-iw/${zoom.toFixed(4)})/2:(ih-ih/${zoom.toFixed(4)})/2`);
      }
      const preChain = preOps.length > 0 ? preOps.join(',') + ',' : '';

      let videoStageFilter;
      if (aspectRatio !== 'ORIGINAL' && fitMode === 'BLUR_BG') {
        const sigma = Math.round(blurRadius * 0.9);
        videoStageFilter = [
          `[0:v]fps=${fps},split=2[vbg_raw][vfg_raw]`,
          `[vbg_raw]scale=${outW}:${outH}:force_original_aspect_ratio=increase,crop=${outW}:${outH},gblur=sigma=${sigma}:steps=2[vbg]`,
          `[vfg_raw]${preChain}scale=${outW}:${outH}:force_original_aspect_ratio=decrease[vfg]`,
          `[vbg][vfg]overlay=(W-w)/2:(H-h)/2[vbase]`
        ].join(';');
      } else if (aspectRatio !== 'ORIGINAL' && fitMode === 'CROP_FILL') {
        videoStageFilter = `[0:v]fps=${fps},${preChain}scale=${outW}:${outH}:force_original_aspect_ratio=increase,crop=${outW}:${outH}[vbase]`;
      } else {
        videoStageFilter = `[0:v]fps=${fps},${preChain}scale=${outW}:${outH}:force_original_aspect_ratio=decrease,pad=${outW}:${outH}:(ow-iw)/2:(oh-ih)/2:color=black[vbase]`;
      }

      const ovChain = ovW !== outW || ovH !== outH
        ? `[1:v]scale=${outW}:${outH}:flags=lanczos[vov]`
        : `[1:v]null[vov]`;

      const filterComplex = `${videoStageFilter};${ovChain};[vbase][vov]overlay=0:0:shortest=1:format=auto[vout]`;
      args.push('-filter_complex', filterComplex, '-map', '[vout]', '-map', '0:a?');
      args.push(...vEnc, '-c:a', 'aac', '-b:a', '192k', '-movflags', '+faststart', '-shortest', outputPath);
      return args;
    };

    // Always try chosen encoder first (if HW encoder fails on exotic frame dimensions, caller can retry with forceCpuX264=true)
    const args = buildArgs(Boolean(forceCpuX264));
    const proc = spawn(this.paths.ffmpegPath, args, { windowsHide: true });

    let stderr = '';
    let lastPngBuffer = null;
    let framesWritten = 0;
    let cancelled = false;

    const donePromise = new Promise((resolve, reject) => {
      proc.stderr.on('data', (d) => { stderr += d.toString('utf8'); });
      proc.on('error', reject);
      proc.on('close', (code) => {
        if (cancelled) {
          try { if (fs.existsSync(outputPath)) fs.unlinkSync(outputPath); } catch {}
          return reject(Object.assign(new Error('خروجی توسط کاربر لغو شد'), { name: 'AbortError' }));
        }
        if (code === 0 && fs.existsSync(outputPath)) {
          resolve({
            outputPath,
            width: outW,
            height: outH,
            fps,
            encoderLabel: isTransparentAlpha ? (exportMode === 'ALPHA_MOV' ? 'ProRes 4444 Alpha' : 'VP9 Alpha') : hwEnc.label,
            sizeBytes: fs.statSync(outputPath).size
          });
        } else {
          try { if (fs.existsSync(outputPath)) fs.unlinkSync(outputPath); } catch {}
          reject(new Error(stderr.slice(-900) || `FFmpeg exited with code ${code}`));
        }
      });
    });

    // Swallow EPIPE if ffmpeg terminates early; donePromise will report the real error
    proc.stdin.on('error', () => {});

    return {
      meta: { outW, outH, ovW, ovH, fps, totalFrames, trimStartMs, exportDurationMs, encoderLabel: hwEnc.label },
      async pushFrame(pngUint8ArrayOrNull, repeatCount = 1) {
        if (cancelled) throw Object.assign(new Error('لغو شد'), { name: 'AbortError' });
        const buf = pngUint8ArrayOrNull ? Buffer.from(pngUint8ArrayOrNull) : lastPngBuffer;
        if (!buf) throw new Error('Initial PNG frame buffer missing');
        lastPngBuffer = buf;

        for (let r = 0; r < repeatCount; r++) {
          if (cancelled || proc.exitCode !== null) break;
          const ok = proc.stdin.write(buf);
          if (!ok) {
            await once(proc.stdin, 'drain');
          }
          framesWritten++;
        }
        if (onProgress) {
          onProgress(Math.min(0.98, framesWritten / totalFrames));
        }
      },
      async finish() {
        try { proc.stdin.end(); } catch {}
        const res = await donePromise;
        if (onProgress) onProgress(1);
        return res;
      },
      cancel() {
        cancelled = true;
        try { proc.stdin.destroy(); } catch {}
        try { proc.kill('SIGKILL'); } catch {}
      }
    };
  }
}

module.exports = { FfmpegTools };
