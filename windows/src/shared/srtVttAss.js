'use strict';

const { genId, normalizePersianCharacters } = require('./persianNlp');

function pad2(n) {
  return String(Math.floor(n)).padStart(2, '0');
}
function pad3(n) {
  return String(Math.floor(n)).padStart(3, '0');
}

function formatSrtTime(ms) {
  const safe = Math.max(0, Math.round(ms));
  const h = Math.floor(safe / 3600000);
  const m = Math.floor((safe % 3600000) / 60000);
  const s = Math.floor((safe % 60000) / 1000);
  const rem = safe % 1000;
  return `${pad2(h)}:${pad2(m)}:${pad2(s)},${pad3(rem)}`;
}

function formatVttTime(ms) {
  return formatSrtTime(ms).replace(',', '.');
}

function formatAssTime(ms) {
  const safe = Math.max(0, Math.round(ms));
  const h = Math.floor(safe / 3600000);
  const m = Math.floor((safe % 3600000) / 60000);
  const s = Math.floor((safe % 60000) / 1000);
  const cs = Math.floor((safe % 1000) / 10);
  return `${h}:${pad2(m)}:${pad2(s)}.${pad2(cs)}`;
}

function formatCompactTime(ms) {
  const safe = Math.max(0, Math.round(ms));
  const totalSec = Math.floor(safe / 1000);
  const m = Math.floor(totalSec / 60);
  const s = totalSec % 60;
  const tenths = Math.floor((safe % 1000) / 100);
  return `${pad2(m)}:${pad2(s)}.${tenths}`;
}

function cueFullText(cue) {
  return (cue.words || []).map((w) => w.text).join(' ').trim();
}

function toSrt(cues) {
  return (cues || [])
    .map((cue, idx) => {
      const main = cueFullText(cue);
      const sec = (cue.secondaryText || '').trim();
      const body = sec ? `${main}\n${sec}` : main;
      return `${idx + 1}\n${formatSrtTime(cue.startMs)} --> ${formatSrtTime(cue.endMs)}\n${body}\n`;
    })
    .join('\n');
}

function toWebVtt(cues) {
  const blocks = (cues || []).map((cue) => {
    const main = cueFullText(cue);
    const sec = (cue.secondaryText || '').trim();
    const body = sec ? `${main}\n${sec}` : main;
    return `${formatVttTime(cue.startMs)} --> ${formatVttTime(cue.endMs)}\n${body}\n`;
  });
  return `WEBVTT\n\n${blocks.join('\n')}`;
}

function hexToAssBgr(hex, alphaByte = 0) {
  const clean = String(hex || '#FFFFFF').replace('#', '');
  const r = clean.length >= 6 ? clean.slice(clean.length - 6, clean.length - 4) : 'FF';
  const g = clean.length >= 6 ? clean.slice(clean.length - 4, clean.length - 2) : 'FF';
  const b = clean.length >= 6 ? clean.slice(clean.length - 2) : 'FF';
  const a = Math.max(0, Math.min(255, Math.round(alphaByte))).toString(16).padStart(2, '0').toUpperCase();
  return `&H${a}${b.toUpperCase()}${g.toUpperCase()}${r.toUpperCase()}`;
}

/**
 * Generates a styled Advanced SubStation Alpha (.ass) subtitle file compatible with
 * Premiere Pro, Aegisub, VLC, MPV, and FFmpeg — preserving colors, font size, outline, and position!
 */
function toAss(cues, style = {}, width = 1080, height = 1920) {
  const primary = hexToAssBgr(style.textColor || '#FFFFFF', 0);
  const secondary = hexToAssBgr(style.activeWordColor || '#FFD43B', 0);
  const outline = hexToAssBgr(style.strokeColor || '#000000', 0);
  const bgAlpha = Math.round((1 - (style.backgroundAlpha || 0)) * 255);
  const back = hexToAssBgr(style.backgroundColor || '#000000', bgAlpha);
  const fontSize = Math.round((style.fontSizeSp || 38) * (Math.min(width, height) / 480));
  const outlinePx = Math.max(0, Math.round((style.strokeWidthPx || 4) * 0.7));
  const marginV = Math.round((1 - (style.positionY || 0.76)) * height);

  const header = [
    '[Script Info]',
    'Title: Zirnevis Studio Subtitles',
    'ScriptType: v4.00+',
    `PlayResX: ${width}`,
    `PlayResY: ${height}`,
    'ScaledBorderAndShadow: yes',
    '',
    '[V4+ Styles]',
    'Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding',
    `Style: Default,Vazirmatn,${fontSize},${primary},${secondary},${outline},${back},-1,0,0,0,100,100,0,0,${(style.backgroundAlpha || 0) > 0.1 ? 3 : 1},${outlinePx},2,2,40,40,${marginV},178`,
    '',
    '[Events]',
    'Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text'
  ];

  const lines = (cues || []).map((cue) => {
    const start = formatAssTime(cue.startMs);
    const end = formatAssTime(cue.endMs);
    const kWords = (cue.words || []).map((w) => {
      const durCs = Math.max(5, Math.round((w.endMs - w.startMs) / 10));
      return `{\\kf${durCs}}${w.text}`;
    }).join(' ');
    const sec = (cue.secondaryText || '').trim();
    const text = sec ? `${kWords}\\N{\\fs${Math.round(fontSize * 0.65)}}${sec}` : kWords;
    return `Dialogue: 0,${start},${end},Default,,0,0,0,,${text}`;
  });

  return `${header.join('\n')}\n${lines.join('\n')}\n`;
}

function toPlainText(cues) {
  return (cues || []).map((c) => cueFullText(c)).filter(Boolean).join(' ').trim();
}

function toWordJson(project) {
  return JSON.stringify(
    {
      title: project.title,
      durationMs: project.durationMs,
      cues: (project.cues || []).map((c) => ({
        startMs: c.startMs,
        endMs: c.endMs,
        text: cueFullText(c),
        secondaryText: c.secondaryText || null,
        words: (c.words || []).map((w) => ({
          text: w.text,
          startMs: w.startMs,
          endMs: w.endMs
        }))
      }))
    },
    null,
    2
  );
}

function parseTimestampMs(raw) {
  const m = String(raw || '').trim().match(/^(?:(\d{1,2}):)?(\d{1,2}):(\d{1,2})[.,](\d{1,3})$/);
  if (!m) return null;
  const h = m[1] ? Number(m[1]) : 0;
  const min = Number(m[2]);
  const sec = Number(m[3]);
  const frac = Number(m[4].padEnd(3, '0'));
  return h * 3600000 + min * 60000 + sec * 1000 + frac;
}

function parseSrtOrVtt(rawContent) {
  const cleaned = String(rawContent || '').replace(/^\uFEFF/, '').replace(/\r\n/g, '\n').replace(/\r/g, '\n');
  const blocks = cleaned.split(/\n{2,}/);
  const cues = [];

  for (const block of blocks) {
    const lines = block.split('\n').map((l) => l.trim()).filter(Boolean);
    if (lines.length === 0) continue;
    if (lines[0].startsWith('WEBVTT') || lines[0].startsWith('NOTE')) continue;

    const tsLineIdx = lines.findIndex((l) => l.includes('-->'));
    if (tsLineIdx < 0) continue;
    const parts = lines[tsLineIdx].split('-->');
    if (parts.length < 2) continue;

    const startMs = parseTimestampMs(parts[0].trim());
    const endMs = parseTimestampMs(parts[1].trim().split(/\s+/)[0]);
    if (startMs === null || endMs === null || endMs <= startMs) continue;

    const textLines = lines
      .slice(tsLineIdx + 1)
      .map((l) => normalizePersianCharacters(l.replace(/<[^>]+>/g, '').trim()))
      .filter(Boolean);
    if (textLines.length === 0) continue;

    const mainText = textLines[0];
    const secondaryText = textLines.length > 1 ? textLines.slice(1).join(' ') : null;
    const tokens = mainText.split(/\s+/).filter(Boolean);
    if (tokens.length === 0) continue;

    const span = Math.max(100, endMs - startMs);
    const weights = tokens.map((t) => Math.max(2, t.length));
    const totalW = weights.reduce((a, b) => a + b, 0);
    let acc = 0;
    let prev = startMs;
    const words = tokens.map((tok, idx) => {
      const ws = idx === 0 ? startMs : prev;
      acc += weights[idx];
      const we = idx === tokens.length - 1 ? endMs : Math.max(ws + 40, Math.round(startMs + (acc / totalW) * span));
      prev = we;
      return { id: genId(), text: tok, startMs: ws, endMs: we, confidence: 1, isFiller: false, emphasisColor: null, emphasisScale: 1 };
    });

    cues.push({
      id: genId(),
      words,
      startMs: words[0].startMs,
      endMs: words[words.length - 1].endMs,
      secondaryText,
      customPositionX: null,
      customPositionY: null
    });
  }

  return cues.sort((a, b) => a.startMs - b.startMs);
}

module.exports = {
  formatSrtTime,
  formatVttTime,
  formatAssTime,
  formatCompactTime,
  cueFullText,
  toSrt,
  toWebVtt,
  toAss,
  toPlainText,
  toWordJson,
  parseSrtOrVtt
};
