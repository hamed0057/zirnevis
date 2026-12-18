'use strict';

/**
 * 1:1 WYSIWYG Persian Subtitle Canvas 2D Renderer (HarfBuzz + Skia via Chromium)
 * Drives BOTH the 60 FPS Live Video Preview AND the Direct Frame-Piped FFmpeg Exporter
 * so Persian ligatures, ZWNJ, mixed English words, color emojis, neon glow, 3D comic extrusion,
 * glass pills, gradient fire, glitch RGB, karaoke color, and pop-up spring look 100% IDENTICAL!
 */
(function (global) {
  const PERSIAN_DIGITS = ['۰', '۱', '۲', '۳', '۴', '۵', '۶', '۷', '۸', '۹'];

  const KEYWORD_TO_EMOJI = [
    { words: ['پول', 'درآمد', 'دلار', 'تومان', 'سود', 'ثروت', 'فروش', 'میلیون', 'میلیارد', 'money'], emoji: '💰' },
    { words: ['آتیش', 'آتش', 'خفن', 'بمب', 'عالی', 'فوق‌العاده', 'فوقالعاده', 'وایرال', 'ترکوند', 'fire'], emoji: '🔥' },
    { words: ['عشق', 'عاشق', 'قلب', 'دوستت', 'محبت', 'زیبا', 'قشنگ', 'love'], emoji: '❤️' },
    { words: ['خنده', 'خنده‌دار', 'شوخی', 'باحال', 'لبخند', 'بامزه'], emoji: '😂' },
    { words: ['هشدار', 'خطر', 'مراقب', 'اشتباه', 'نکن', 'ممنوع', 'مهم', 'نکته', 'توجه'], emoji: '⚠️' },
    { words: ['سریع', 'زمان', 'ثانیه', 'دقیقه', 'فوری', 'عجله', 'وقت'], emoji: '⏱️' },
    { words: ['سوال', 'سؤال', 'چرا', 'چطور', 'چجوری', 'میدونی', 'می‌دونی', 'میدونستی'], emoji: '🤔' },
    { words: ['برنده', 'موفق', 'موفقیت', 'قهرمان', 'بهترین', 'اول', 'رتبه'], emoji: '🏆' },
    { words: ['ریلز', 'اینستاگرام', 'ویدیو', 'فیلم', 'دوربین', 'تیک‌تاک', 'یوتیوب', 'reels', 'instagram'], emoji: '🎬' },
    { words: ['گوشی', 'موبایل', 'آیفون', 'اندروید', 'اپلیکیشن', 'برنامه', 'اپ', 'ویندوز', 'کامپیوتر'], emoji: '💻' },
    { words: ['ایده', 'هوش', 'مغز', 'ترفند', 'راز', 'هک', 'تکنیک', 'جالب'], emoji: '💡' },
    { words: ['رایگان', 'مجانی', 'هدیه', 'تخفیف', 'جایزه', 'کادو', 'free'], emoji: '🎁' },
    { words: ['رشد', 'صعود', 'افزایش', 'بیشتر', 'پرفروش', 'بورس', 'ترید', 'ارز'], emoji: '📈' },
    { words: ['ورزش', 'باشگاه', 'قوی', 'قدرت', 'بدن', 'انرژی', 'تلاش'], emoji: '💪' },
    { words: ['موسیقی', 'آهنگ', 'موزیک', 'صدا', 'پادکست', 'music'], emoji: '🎵' },
    { words: ['غذا', 'خوشمزه', 'آشپزی', 'قهوه', 'چای', 'رستوران'], emoji: '😋' },
    { words: ['سفر', 'مسافرت', 'پرواز', 'هواپیما', 'خارج', 'تعطیلات'], emoji: '✈️' },
    { words: ['سلام', 'بچه‌ها', 'دوستان', 'رفقا', 'خوش'], emoji: '👋' },
    { words: ['آموزش', 'یاد', 'درس', 'کتاب', 'دانش', 'دوره'], emoji: '🎓' },
    { words: ['هوش‌مصنوعی', 'مصنوعی', 'ربات', 'chatgpt', 'ai', 'gemini'], emoji: '🤖' },
    { words: ['تایید', 'تأیید', 'درست', 'آماده', 'انجام', 'اوکی', 'حتماً'], emoji: '✅' },
    { words: ['ستاره', 'درخشان', 'جدید', 'جادویی', 'شگفت'], emoji: '✨' }
  ];

  const HORMOZI_CYCLE = ['#FFE135', '#22C55E', '#38BDF8', '#FF3B5C'];

  function toPersianDigits(text) {
    return String(text || '').replace(/[0-9]/g, (d) => PERSIAN_DIGITS[Number(d)]);
  }

  function emojiForCueWords(words) {
    for (const w of words || []) {
      const clean = String(w.text || '').toLowerCase().replace(/[.,،؛:!؟?«»"'()[\]{}…\-]/g, '').trim();
      if (clean.length < 2) continue;
      for (const entry of KEYWORD_TO_EMOJI) {
        if (entry.words.some((k) => clean === k || (clean.length >= 4 && k.length >= 4 && clean.startsWith(k)))) {
          return entry.emoji;
        }
      }
    }
    return null;
  }

  function hexToRgba(hex, alpha = 1) {
    const clean = String(hex || '#000000').replace('#', '');
    let r = 0, g = 0, b = 0;
    if (clean.length === 8) {
      // AARRGGBB
      r = parseInt(clean.slice(2, 4), 16);
      g = parseInt(clean.slice(4, 6), 16);
      b = parseInt(clean.slice(6, 8), 16);
    } else if (clean.length === 6) {
      r = parseInt(clean.slice(0, 2), 16);
      g = parseInt(clean.slice(2, 4), 16);
      b = parseInt(clean.slice(4, 6), 16);
    }
    return `rgba(${r},${g},${b},${Math.max(0, Math.min(1, alpha))})`;
  }

  function normalizeColor(col) {
    if (!col) return '#FFFFFF';
    if (col.startsWith('rgba') || col.startsWith('rgb')) return col;
    const clean = col.replace('#', '');
    if (clean.length === 8) {
      const a = parseInt(clean.slice(0, 2), 16) / 255;
      const r = parseInt(clean.slice(2, 4), 16);
      const g = parseInt(clean.slice(4, 6), 16);
      const b = parseInt(clean.slice(6, 8), 16);
      return `rgba(${r},${g},${b},${a.toFixed(3)})`;
    }
    return col;
  }

  function isRtlString(text) {
    return /[\u0600-\u06FF\u0750-\u077F\u08A0-\u08FF\uFB50-\uFDFF\uFE70-\uFEFF]/.test(text || '');
  }

  function findActiveCue(cues, timeMs) {
    if (!cues || cues.length === 0) return null;
    for (let i = cues.length - 1; i >= 0; i--) {
      const c = cues[i];
      if (timeMs >= c.startMs && timeMs <= c.endMs) return c;
    }
    return null;
  }

  function findNearestCue(cues, timeMs) {
    if (!cues || cues.length === 0) return null;
    const active = findActiveCue(cues, timeMs);
    if (active) return active;
    let best = cues[0];
    let bestDist = Infinity;
    for (const c of cues) {
      const d = timeMs < c.startMs ? c.startMs - timeMs : timeMs - c.endMs;
      if (d < bestDist) {
        bestDist = d;
        best = c;
      }
    }
    return best;
  }

  function roundRectPath(ctx, x, y, w, h, r) {
    const rad = Math.min(r, w / 2, h / 2);
    ctx.beginPath();
    ctx.moveTo(x + rad, y);
    ctx.arcTo(x + w, y, x + w, y + h, rad);
    ctx.arcTo(x + w, y + h, x, y + h, rad);
    ctx.arcTo(x, y + h, x, y, rad);
    ctx.arcTo(x, y, x + w, y, rad);
    ctx.closePath();
  }

  function fontCssName(style) {
    if (style.customFontPath) {
      const fileName = style.customFontPath.split(/[\\/]/).pop() || '';
      return `"ZirnevisUser_${fileName}", "Zirnevis_VAZIRMATN_BLACK", sans-serif`;
    }
    return `"Zirnevis_${style.font || 'VAZIRMATN_BLACK'}", "Zirnevis_VAZIRMATN_BLACK", sans-serif`;
  }

  function findActiveWordIndex(words, timeMs) {
    if (!words || words.length === 0) return -1;
    for (let i = 0; i < words.length; i++) {
      if (timeMs >= words[i].startMs && timeMs <= words[i].endMs) return i;
    }
    // Keep the most recently spoken word active across short inter-word pauses so
    // highlight pills and active colors never flicker off between consecutive words!
    let lastStarted = 0;
    for (let i = 0; i < words.length; i++) {
      if (timeMs >= words[i].startMs) lastStarted = i;
    }
    return lastStarted;
  }

  function easeOutCubic(t) {
    const inv = 1 - Math.max(0, Math.min(1, t));
    return 1 - inv * inv * inv;
  }

  /**
   * Computes a lightweight state signature for any timestamp so the Exporter can skip
   * redrawing & PNG-encoding identical consecutive frames (5x-10x faster exports!).
   */
  function computeFrameSignature(timeMs, cues, style, solidBg) {
    const cue = findActiveCue(cues, timeMs);
    if (!cue) {
      return `EMPTY|${solidBg || 'T'}|${style.watermarkText || ''}|${style.watermarkPosition || ''}`;
    }
    const elapsed = timeMs - cue.startMs;
    const remaining = cue.endMs - timeMs;
    const animActive = style.animation !== 'NONE' && (elapsed < 180 || remaining < 120);
    const activeWordIdx = findActiveWordIndex(cue.words, timeMs);
    const activeWord = activeWordIdx >= 0 ? cue.words[activeWordIdx] : null;
    const wordElapsed = activeWord ? Math.max(0, timeMs - activeWord.startMs) : 9999;

    const preset = style.preset || 'INSTAGRAM';
    const wordSlideActive = (preset === 'HIGHLIGHT' || preset === 'UNDERLINE') && wordElapsed < 110;
    const wordPopActive = (preset === 'POPUP' || preset === 'HORMOZI' || preset === 'INSTAGRAM') && wordElapsed < 160;

    if (animActive || wordSlideActive || wordPopActive || preset === 'TYPEWRITER' || preset === 'GLITCH_RGB') {
      // Quantize active animations cleanly at 30fps precision (every 33ms)
      return `ANIM|${cue.id}|${Math.floor(timeMs / 33)}|${activeWordIdx}`;
    }
    // Static / Karaoke / Highlight / Classic frame only changes when active word index changes!
    return `STATIC|${cue.id}|${activeWordIdx}`;
  }

  function drawWatermark(ctx, w, h, style) {
    const text = String(style.watermarkText || '').trim();
    if (!text) return;
    const shortSide = Math.min(w, h);
    const fontSize = Math.max(13, Math.round(shortSide * 0.032));
    ctx.save();
    ctx.font = `700 ${fontSize}px "Zirnevis_VAZIRMATN_BOLD", sans-serif`;
    ctx.direction = isRtlString(text) ? 'rtl' : 'ltr';
    ctx.textBaseline = 'middle';
    ctx.textAlign = 'center';
    const metrics = ctx.measureText(text);
    const padX = fontSize * 0.65;
    const padY = fontSize * 0.38;
    const pillW = metrics.width + padX * 2;
    const pillH = fontSize + padY * 2;
    const margin = shortSide * 0.04;

    let cx = margin + pillW / 2;
    let cy = margin + pillH / 2;
    switch (style.watermarkPosition) {
      case 'TOP_RIGHT':
        cx = w - margin - pillW / 2;
        cy = margin + pillH / 2;
        break;
      case 'TOP_CENTER':
        cx = w / 2;
        cy = margin + pillH / 2;
        break;
      case 'BOTTOM_LEFT':
        cx = margin + pillW / 2;
        cy = h - margin - pillH / 2;
        break;
      case 'BOTTOM_RIGHT':
        cx = w - margin - pillW / 2;
        cy = h - margin - pillH / 2;
        break;
      default:
        cx = margin + pillW / 2;
        cy = margin + pillH / 2;
    }

    roundRectPath(ctx, cx - pillW / 2, cy - pillH / 2, pillW, pillH, pillH / 2);
    ctx.fillStyle = 'rgba(10, 12, 20, 0.56)';
    ctx.fill();
    ctx.lineWidth = Math.max(1, shortSide * 0.002);
    ctx.strokeStyle = 'rgba(255, 255, 255, 0.20)';
    ctx.stroke();

    ctx.fillStyle = 'rgba(255, 255, 255, 0.90)';
    ctx.fillText(text, cx, cy + 1);
    ctx.restore();
  }

  let fadeScratchCanvas = null;
  let fadeScratchCtx = null;

  function getFadeScratchCtx(w, h) {
    if (!fadeScratchCanvas) {
      fadeScratchCanvas = document.createElement('canvas');
      fadeScratchCtx = fadeScratchCanvas.getContext('2d');
    }
    if (fadeScratchCanvas.width !== w || fadeScratchCanvas.height !== h) {
      fadeScratchCanvas.width = w;
      fadeScratchCanvas.height = h;
    }
    fadeScratchCtx.clearRect(0, 0, w, h);
    return fadeScratchCtx;
  }

  /**
   * Draws a single subtitle frame onto `ctx` (dimensions `w` x `h`).
   * Returns `{ cue, bounds: { left, top, right, bottom } }` when a cue is rendered (for interactive click/drag), or `null`.
   */
  function drawSubtitleFrame(ctx, w, h, timeMs, cues, style, { previewFallbackCue = null, solidBgColor = null } = {}) {
    ctx.clearRect(0, 0, w, h);
    if (solidBgColor) {
      ctx.fillStyle = solidBgColor;
      ctx.fillRect(0, 0, w, h);
    }

    drawWatermark(ctx, w, h, style);

    const cue = findActiveCue(cues, timeMs) || previewFallbackCue;
    if (!cue || !cue.words || cue.words.length === 0) return null;

    const shortSide = Math.min(w, h);
    const scaleFactor = shortSide / 520;
    const fontSizePx = Math.max(14, (style.fontSizeSp || 38) * scaleFactor);
    const fontFamily = fontCssName(style);
    const preset = style.preset || 'INSTAGRAM';

    // Determine visible words (Typewriter reveals progressively; Single Word shows active word)
    let displayWords = cue.words.map((word, idx) => ({
      ...word,
      index: idx,
      displayText: style.persianDigitsInSubtitles ? toPersianDigits(word.text) : word.text
    }));

    if (preset === 'TYPEWRITER') {
      const revealed = displayWords.filter((wd, i) => i === 0 || timeMs >= wd.startMs - 30);
      displayWords = revealed.length > 0 ? revealed : [displayWords[0]];
    }

    // Entry/exit animation envelope
    const elapsed = Math.max(0, timeMs - cue.startMs);
    const remaining = Math.max(0, cue.endMs - timeMs);
    let animAlpha = 1;
    let animScale = 1;
    let animOffsetY = 0;

    if (previewFallbackCue && cue === previewFallbackCue && (timeMs < cue.startMs || timeMs > cue.endMs)) {
      animAlpha = 1;
    } else {
      const anim = style.animation || 'NONE';
      if (anim === 'FADE') {
        if (elapsed < 120) animAlpha = elapsed / 120;
        else if (remaining < 90) animAlpha = remaining / 90;
      } else if (anim === 'POP_SPRING') {
        if (elapsed < 150) {
          const t = elapsed / 150;
          animScale = t < 0.65 ? 0.72 + (t / 0.65) * 0.36 : 1.08 - ((t - 0.65) / 0.35) * 0.08;
          animAlpha = Math.min(1, t * 2.2);
        }
      } else if (anim === 'SLIDE_UP') {
        if (elapsed < 160) {
          const t = 1 - Math.pow(1 - elapsed / 160, 3);
          animOffsetY = (1 - t) * fontSizePx * 0.65;
          animAlpha = t;
        }
      } else if (anim === 'ZOOM') {
        if (elapsed < 150) {
          const t = 1 - Math.pow(1 - elapsed / 150, 2);
          animScale = 0.65 + t * 0.35;
          animAlpha = t;
        }
      }
    }

    const clampedAlpha = Math.max(0, Math.min(1, animAlpha));
    if (clampedAlpha <= 0.01) return null;

    const posX = (cue.customPositionX != null ? cue.customPositionX : (style.positionX ?? 0.5)) * w;
    const posY = (cue.customPositionY != null ? cue.customPositionY : (style.positionY ?? 0.76)) * h + animOffsetY;

    // Composite into an offscreen scratch canvas when fading so stroke never bleeds through translucent fill
    const useOffscreenFade = clampedAlpha < 0.995 && typeof document !== 'undefined';
    const targetCtx = ctx;
    const drawCtx = useOffscreenFade ? getFadeScratchCtx(w, h) : ctx;
    ctx = drawCtx;

    ctx.save();
    ctx.globalAlpha = 1;
    ctx.translate(posX, posY);
    if (Math.abs(style.rotationDegrees || 0) > 0.1) {
      ctx.rotate(((style.rotationDegrees || 0) * Math.PI) / 180);
    }
    if (Math.abs(animScale - 1) > 0.002) {
      ctx.scale(animScale, animScale);
    }

    const fullText = displayWords.map((d) => d.displayText).join(' ');
    const rtl = isRtlString(fullText);

    ctx.font = `800 ${fontSizePx}px ${fontFamily}`;
    ctx.direction = rtl ? 'rtl' : 'ltr';
    ctx.textBaseline = 'middle';
    ctx.textAlign = 'center';
    ctx.lineJoin = 'round';
    ctx.miterLimit = 2;

    const spaceW = Math.max(fontSizePx * 0.36, ctx.measureText(' ').width * 1.15);
    const maxLineW = w * 0.86;

    // Wrap words into clean balanced lines
    const lines = [];
    let currentLine = [];
    let currentW = 0;

    for (const wd of displayWords) {
      const wScale = wd.emphasisScale && wd.emphasisScale > 1.02 ? wd.emphasisScale : 1;
      const wordW = ctx.measureText(wd.displayText).width * wScale;
      const addedW = currentLine.length > 0 ? spaceW + wordW : wordW;
      if (currentLine.length > 0 && currentW + addedW > maxLineW) {
        lines.push({ words: currentLine, width: currentW });
        currentLine = [{ ...wd, width: wordW }];
        currentW = wordW;
      } else {
        currentLine.push({ ...wd, width: wordW });
        currentW += addedW;
      }
    }
    if (currentLine.length > 0) lines.push({ words: currentLine, width: currentW });

    const lineHeight = fontSizePx * (style.lineSpacingMultiplier || 1.25);
    const emoji = style.autoEmojiEnabled ? emojiForCueWords(cue.words) : null;
    const secText = String(cue.secondaryText || '').trim();
    const secFontSize = Math.max(12, fontSizePx * 0.56);

    const emojiH = emoji ? fontSizePx * 1.1 : 0;
    const textBlockH = lines.length * lineHeight;
    const secH = secText ? secFontSize * 1.4 : 0;
    const totalContentH = textBlockH + secH;
    const maxActualLineW = Math.max(
      ...lines.map((l) => l.width),
      secText ? ctx.measureText(secText).width * 0.6 : 0
    );

    const padX = fontSizePx * 0.55;
    const padY = fontSizePx * 0.34;
    const boxW = maxActualLineW + padX * 2;
    const boxH = totalContentH + padY * 2;
    const boxLeft = -boxW / 2;
    const boxTop = -boxH / 2;

    // 1. Optional Background Box (Glass Pill / Full Box / Cinematic / News Bar / Custom alpha)
    const bgAlpha = Number(style.backgroundAlpha || 0);
    if (bgAlpha > 0.02 || preset === 'GLASS_PILL' || preset === 'FULL_BOX' || preset === 'NEWS_BAR') {
      const effAlpha = bgAlpha > 0.02 ? bgAlpha : 0.78;
      const cornerR = (style.backgroundCornerRadiusPx || 18) * scaleFactor;
      roundRectPath(ctx, boxLeft, boxTop, boxW, boxH, cornerR);
      ctx.fillStyle = hexToRgba(style.backgroundColor || '#0E111B', effAlpha);
      ctx.fill();

      if (preset === 'GLASS_PILL') {
        ctx.lineWidth = Math.max(1.5, 1.5 * scaleFactor);
        ctx.strokeStyle = 'rgba(255,255,255,0.28)';
        ctx.stroke();
      } else if (preset === 'NEWS_BAR') {
        // Vibrant RTL right accent stripe
        const stripeW = Math.max(5, 6 * scaleFactor);
        roundRectPath(ctx, boxLeft + boxW - stripeW, boxTop + 4, stripeW, boxH - 8, stripeW / 2);
        ctx.fillStyle = normalizeColor(style.activeWordColor || '#FF5733');
        ctx.fill();
      }
    }

    // 2. Optional Smart Auto-Emoji Floating Above Subtitle
    if (emoji) {
      ctx.save();
      ctx.font = `400 ${Math.round(fontSizePx * 0.95)}px "Segoe UI Emoji", "Apple Color Emoji", sans-serif`;
      ctx.fillText(emoji, 0, boxTop - emojiH * 0.52);
      ctx.restore();
    }

    // 3. Pre-layout all word coordinates so Pass 1 (Highlight Pill / Underline) draws BEHIND all text
    //    and Pass 2 (Strokes & Fills) draws cleanly ON TOP with zero overlap!
    const activeWordIdx = findActiveWordIndex(cue.words, timeMs);
    const strokeW = Math.max(0, (style.strokeWidthPx || 0) * scaleFactor);
    const shadowR = Math.max(0, (style.shadowRadiusPx || 0) * scaleFactor);

    const laidOut = [];
    let lineY = boxTop + padY + lineHeight * 0.5;
    lines.forEach((line, lineIdx) => {
      let cursorX = rtl ? line.width / 2 : -line.width / 2;
      for (const wd of line.words) {
        const wordCenterX = rtl ? cursorX - wd.width / 2 : cursorX + wd.width / 2;
        laidOut.push({
          wd,
          lineIdx,
          centerX: wordCenterX,
          centerY: lineY,
          left: wordCenterX - wd.width / 2,
          right: wordCenterX + wd.width / 2,
          width: wd.width
        });
        cursorX = rtl ? (cursorX - wd.width - spaceW) : (cursorX + wd.width + spaceW);
      }
      lineY += lineHeight;
    });

    // Pass 1: Smooth sliding Highlight Pill or Underline Sweep BEHIND all word texts
    const activeItemIdx = laidOut.findIndex((it) => it.wd.index === activeWordIdx);
    if (activeItemIdx >= 0 && (preset === 'HIGHLIGHT' || preset === 'UNDERLINE')) {
      const cur = laidOut[activeItemIdx];
      let targetLeft = cur.left;
      let targetRight = cur.right;
      if (activeItemIdx > 0) {
        const prev = laidOut[activeItemIdx - 1];
        const wElapsed = Math.max(0, timeMs - cur.wd.startMs);
        if (prev.lineIdx === cur.lineIdx && wElapsed < 95) {
          const t = easeOutCubic(wElapsed / 95);
          targetLeft = prev.left + (cur.left - prev.left) * t;
          targetRight = prev.right + (cur.right - prev.right) * t;
        }
      }

      if (preset === 'HIGHLIGHT') {
        const hpPadX = fontSizePx * 0.18;
        const hpPadY = fontSizePx * 0.13;
        const hpX = targetLeft - hpPadX;
        const hpY = cur.centerY - (fontSizePx * 1.10) / 2 - hpPadY;
        const hpW = (targetRight - targetLeft) + hpPadX * 2;
        const hpH = fontSizePx * 1.10 + hpPadY * 2;
        ctx.save();
        roundRectPath(ctx, hpX, hpY, hpW, hpH, fontSizePx * 0.28);
        ctx.fillStyle = normalizeColor(style.highlightPillColor || '#FF3B5C');
        ctx.fill();
        ctx.restore();
      } else if (preset === 'UNDERLINE') {
        const uH = Math.max(4, fontSizePx * 0.12);
        const uY = cur.centerY + fontSizePx * 0.54;
        ctx.save();
        ctx.shadowColor = normalizeColor(style.activeWordColor || '#FF5733');
        ctx.shadowBlur = 14 * scaleFactor;
        roundRectPath(ctx, targetLeft - 3 * scaleFactor, uY, (targetRight - targetLeft) + 6 * scaleFactor, uH, uH / 2);
        ctx.fillStyle = normalizeColor(style.activeWordColor || '#FF5733');
        ctx.fill();
        ctx.restore();
      }
    }

    // Pass 2: Draw all words ON TOP of pills/underlines (draw active popped word last so it sits on top)
    const drawOrder = (preset === 'POPUP' || preset === 'HORMOZI' || preset === 'INSTAGRAM')
      ? [...laidOut].sort((a, b) => (a.wd.index === activeWordIdx ? 1 : 0) - (b.wd.index === activeWordIdx ? 1 : 0))
      : laidOut;

    for (const item of drawOrder) {
      const wd = item.wd;
      const isActive = wd.index === activeWordIdx;
      const isSpoken = wd.index < activeWordIdx;

      // Per-word pop scale
      let wordScale = wd.emphasisScale && wd.emphasisScale > 1.02 ? wd.emphasisScale : 1;
      if (isActive && (preset === 'POPUP' || preset === 'HORMOZI' || preset === 'INSTAGRAM')) {
        const wElapsed = Math.max(0, timeMs - wd.startMs);
        const pop = wElapsed < 140 ? 1 + Math.sin((wElapsed / 140) * Math.PI) * 0.16 : 1.06;
        wordScale *= pop;
      }

      // Choose exact word fill color
      let fillColor = normalizeColor(style.textColor || '#FFFFFF');
      if (wd.emphasisColor) {
        fillColor = normalizeColor(wd.emphasisColor);
      } else if (preset === 'HORMOZI') {
        fillColor = isActive ? HORMOZI_CYCLE[wd.index % HORMOZI_CYCLE.length] : normalizeColor(style.textColor || '#FFFFFF');
      } else if (preset === 'KARAOKE') {
        fillColor = (isActive || isSpoken) ? normalizeColor(style.activeWordColor || '#FFD43B') : normalizeColor(style.textColor || '#FFFFFF');
      } else if (isActive && preset !== 'CLASSIC' && preset !== 'MINIMAL' && preset !== 'SINGLE_WORD') {
        fillColor = normalizeColor(style.activeWordColor || '#FFD43B');
      }

      ctx.save();
      ctx.translate(item.centerX, item.centerY);
      if (Math.abs(wordScale - 1) > 0.005) {
        ctx.scale(wordScale, wordScale);
      }
      ctx.font = `800 ${fontSizePx}px ${fontFamily}`;
      ctx.direction = rtl ? 'rtl' : 'ltr';

      // Special Preset Effects: 3D Comic Extrusion / Glitch RGB / Neon Multi-Glow / Fire Gradient
      if (preset === 'COMIC_3D') {
        const depth = Math.max(4, Math.round(6 * scaleFactor));
        ctx.fillStyle = '#000000';
        for (let d = depth; d >= 1; d--) {
          ctx.fillText(wd.displayText, d * 0.9, d * 1.15);
        }
      } else if (preset === 'GLITCH_RGB') {
        const jitter = isActive ? Math.max(3, 4.5 * scaleFactor) : Math.max(2, 2.5 * scaleFactor);
        ctx.fillStyle = 'rgba(255, 42, 95, 0.85)';
        ctx.fillText(wd.displayText, -jitter, -jitter * 0.25);
        ctx.fillStyle = 'rgba(0, 240, 255, 0.85)';
        ctx.fillText(wd.displayText, jitter, jitter * 0.25);
      } else if (preset === 'NEON') {
        ctx.save();
        ctx.shadowColor = normalizeColor(isActive ? (style.activeWordColor || '#7DF9FF') : (style.neonGlowColor || '#FF2E93'));
        ctx.shadowBlur = Math.max(14, shadowR * 1.35);
        ctx.fillStyle = fillColor;
        ctx.fillText(wd.displayText, 0, 0);
        ctx.restore();
      }

      // Drop Shadow
      if (shadowR > 0 && preset !== 'COMIC_3D' && preset !== 'NEON') {
        ctx.shadowColor = style.shadowColor || 'rgba(0,0,0,0.82)';
        ctx.shadowBlur = shadowR;
        ctx.shadowOffsetX = 0;
        ctx.shadowOffsetY = Math.max(1.5, 2.5 * scaleFactor);
      }

      // Stroke Outline
      if (strokeW > 0.3) {
        ctx.lineWidth = strokeW;
        ctx.strokeStyle = normalizeColor(style.strokeColor || '#000000');
        ctx.strokeText(wd.displayText, 0, 0);
      }

      // Fill (Fire Gradient or Solid)
      ctx.shadowBlur = 0;
      ctx.shadowOffsetY = 0;
      if (preset === 'GRADIENT_FIRE' && !wd.emphasisColor) {
        const grad = ctx.createLinearGradient(0, -fontSizePx * 0.55, 0, fontSizePx * 0.55);
        if (isActive) {
          grad.addColorStop(0, '#FFF59D');
          grad.addColorStop(0.5, '#FF8F00');
          grad.addColorStop(1, '#FF2E7E');
        } else {
          grad.addColorStop(0, '#FFFDE7');
          grad.addColorStop(1, '#FFD43B');
        }
        ctx.fillStyle = grad;
      } else {
        ctx.fillStyle = fillColor;
      }
      ctx.fillText(wd.displayText, 0, 0);
      ctx.restore();
    }

    // 4. Optional Bilingual 2nd Line
    if (secText) {
      ctx.save();
      ctx.font = `700 ${secFontSize}px "Zirnevis_VAZIRMATN_BOLD", sans-serif`;
      ctx.direction = isRtlString(secText) ? 'rtl' : 'ltr';
      const secY = boxTop + padY + textBlockH + secH * 0.5;
      if (strokeW > 0.3) {
        ctx.lineWidth = Math.max(2, strokeW * 0.6);
        ctx.strokeStyle = 'rgba(0,0,0,0.88)';
        ctx.strokeText(secText, 0, secY);
      }
      ctx.fillStyle = '#E2E8F0';
      ctx.fillText(secText, 0, secY);
      ctx.restore();
    }

    ctx.restore();

    if (useOffscreenFade) {
      targetCtx.save();
      targetCtx.globalAlpha = clampedAlpha;
      targetCtx.drawImage(fadeScratchCanvas, 0, 0);
      targetCtx.restore();
    }

    return {
      cue,
      bounds: {
        left: posX + boxLeft,
        top: posY + boxTop - emojiH,
        right: posX + boxLeft + boxW,
        bottom: posY + boxTop + boxH
      }
    };
  }

  global.ZirnevisRenderer = {
    drawSubtitleFrame,
    computeFrameSignature,
    findActiveCue,
    findNearestCue,
    toPersianDigits,
    emojiForCueWords
  };
})(window);
