'use strict';

const crypto = require('crypto');

const DIACRITICS_REGEX = /[\u064B-\u065F\u0670\u0640]/g;
const PUNCT_STRIP_REGEX = /^[.,،؛:!؟?«»"'()[\]{}…\-]+|[.,،؛:!؟?«»"'()[\]{}…\-]+$/g;
const SENTENCE_END_PUNCT = new Set(['.', '؟', '?', '!', '؛', '…']);
const CLAUSE_PUNCT = new Set(['،', ',']);
const ALL_PUNCT = new Set('.,،؛:!؟?«»"\'()[]{}…-'.split(''));

const FILLER_ROOTS = new Set([
  'ام', 'امم', 'اوم', 'هوم', 'همم', 'اه', 'اها', 'آه', 'آها',
  'اوهوم', 'ع', 'عه', 'ا', 'اا', 'آ', 'آآ', 'اع', 'اِ', 'اِم',
  'اِاِ', 'uh', 'um', 'umm', 'uhh', 'erm', 'hmm'
]);

const COLLOQUIAL_TO_FORMAL = {
  'یه': 'یک', 'رو': 'را', 'توی': 'در', 'تو': 'در', 'واسه': 'برای',
  'برام': 'برایم', 'برات': 'برایت', 'براش': 'برایش', 'برامون': 'برایمان',
  'براتون': 'برایتان', 'براشون': 'برایشان', 'بهم': 'به من', 'بهت': 'به تو',
  'بهش': 'به او', 'بهمون': 'به ما', 'بهتون': 'به شما', 'بهشون': 'به آن‌ها',
  'ازم': 'از من', 'ازت': 'از تو', 'ازش': 'از او', 'ازمون': 'از ما',
  'ازتون': 'از شما', 'ازشون': 'از آن‌ها', 'باهم': 'با هم', 'باهات': 'با تو',
  'باهاش': 'با او', 'باهاتون': 'با شما', 'دیگه': 'دیگر', 'همه‌چی': 'همه‌چیز',
  'هیچی': 'هیچ‌چیز', 'اینجوری': 'این‌گونه', 'اونجوری': 'آن‌گونه',
  'چجوری': 'چگونه', 'چطوری': 'چگونه', 'چطوره': 'چگونه است', 'اون': 'آن',
  'اونا': 'آن‌ها', 'اینا': 'این‌ها', 'اونجا': 'آنجا', 'خونه': 'خانه',
  'میخوام': 'می‌خواهم', 'می‌خوام': 'می‌خواهم', 'میخوای': 'می‌خواهی', 'می‌خوای': 'می‌خواهی',
  'میخواد': 'می‌خواهد', 'می‌خواد': 'می‌خواهد', 'میخوایم': 'می‌خواهیم', 'می‌خوایم': 'می‌خواهیم',
  'میخواین': 'می‌خواهید', 'می‌خواین': 'می‌خواهید', 'میخوان': 'می‌خواهند', 'می‌خوان': 'می‌خواهند',
  'نمیخوام': 'نمی‌خواهم', 'نمی‌خوام': 'نمی‌خواهم', 'میشه': 'می‌شود', 'می‌شه': 'می‌شود',
  'نمیشه': 'نمی‌شود', 'نمی‌شه': 'نمی‌شود', 'میتونم': 'می‌توانم', 'می‌تونم': 'می‌توانم',
  'میتونی': 'می‌توانی', 'می‌تونی': 'می‌توانی', 'میتونه': 'می‌تواند', 'می‌تونه': 'می‌تواند',
  'میتونیم': 'می‌توانیم', 'می‌تونیم': 'می‌توانیم', 'میتونید': 'می‌توانید', 'می‌تونید': 'می‌توانید',
  'میتونین': 'می‌توانید', 'می‌تونین': 'می‌توانید', 'میتونن': 'می‌توانند', 'می‌تونن': 'می‌توانند',
  'نمیتونم': 'نمی‌توانم', 'نمی‌تونم': 'نمی‌توانم', 'میگم': 'می‌گویم', 'می‌گم': 'می‌گویم',
  'میگی': 'می‌گویی', 'می‌گی': 'می‌گویی', 'میگه': 'می‌گوید', 'می‌گه': 'می‌گوید',
  'میگیم': 'می‌گوییم', 'می‌گیم': 'می‌گوییم', 'میگن': 'می‌گویند', 'می‌گن': 'می‌گویند',
  'میام': 'می‌آیم', 'می‌آم': 'می‌آیم', 'میاد': 'می‌آید', 'می‌یاد': 'می‌آید',
  'میرم': 'می‌روم', 'می‌رم': 'می‌روم', 'میره': 'می‌رود', 'می‌ره': 'می‌رود',
  'میریم': 'می‌رویم', 'می‌ریم': 'می‌رویم', 'میدونم': 'می‌دانم', 'می‌دونم': 'می‌دانم',
  'میدونی': 'می‌دانی', 'می‌دونی': 'می‌دانی', 'میدونه': 'می‌داند', 'می‌دونه': 'می‌داند',
  'میدونیم': 'می‌دانیم', 'می‌دونیم': 'می‌دانیم', 'نمیدونم': 'نمی‌دانم', 'نمی‌دونم': 'نمی‌دانم',
  'میکنم': 'می‌کنم', 'میکنی': 'می‌کنی', 'میکنه': 'می‌کند', 'می‌کنه': 'می‌کند',
  'میکنیم': 'می‌کنیم', 'میکنید': 'می‌کنید', 'میکنن': 'می‌کنند', 'می‌کنن': 'می‌کنند',
  'میده': 'می‌دهد', 'می‌ده': 'می‌دهد', 'میدم': 'می‌دهم', 'می‌دم': 'می‌دهم',
  'بدم': 'بدهم', 'بدی': 'بدهی', 'بده': 'بدهد', 'بدیم': 'بدهیم', 'بدین': 'بدهید',
  'ببینین': 'ببینید', 'برین': 'بروید', 'بگین': 'بگویید', 'بکنین': 'بکنید',
  'نشون': 'نشان', 'تموم': 'تمام', 'آره': 'بله', 'اره': 'بله', 'نه': 'خیر',
  'هستش': 'است', 'نیستش': 'نیست', 'داره': 'دارد', 'نداره': 'ندارد',
  'باشه': 'باشد', 'نباشه': 'نباشد', 'کنه': 'کند', 'بشه': 'بشود',
  'شده': 'شده است', 'اومده': 'آمده است', 'اومدم': 'آمدم', 'اومد': 'آمد',
  'میبینی': 'می‌بینی', 'میبینه': 'می‌بیند', 'می‌بینین': 'می‌بینید', 'میبینین': 'می‌بینید'
};

const MI_PREFIX_VERBS = /^(ن?می)(خوا|تو|گو|رو|کن|دون|دان|بین|شنو|گیر|ساز|بر|خر|فروش|زن|خور|نویس|خون|یار|ار|ده|آ)/;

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

const PERSIAN_DIGITS = ['۰', '۱', '۲', '۳', '۴', '۵', '۶', '۷', '۸', '۹'];

function genId() {
  return crypto.randomUUID ? crypto.randomUUID() : `${Date.now()}_${Math.random().toString(36).slice(2, 10)}`;
}

function toPersianDigits(input) {
  return String(input).replace(/[0-9]/g, (d) => PERSIAN_DIGITS[Number(d)]);
}

function normalizePersianCharacters(input) {
  if (!input) return '';
  let out = '';
  for (let i = 0; i < input.length; i++) {
    const ch = input[i];
    if (ch === '\u064A' || ch === '\u0649' || ch === '\u06CC') out += 'ی';
    else if (ch === '\u0643' || ch === '\u06A9') out += 'ک';
    else if (ch === '\u06C0') out += 'ه\u200Cی';
    else if (ch === '\u0640' || ch === '\u200E' || ch === '\u200F') continue;
    else out += ch;
  }
  return out;
}

function isPunctuation(ch) {
  return ALL_PUNCT.has(ch);
}

function stripPunctAndDiacritics(input) {
  return input.replace(DIACRITICS_REGEX, '').replace(PUNCT_STRIP_REGEX, '');
}

function isFillerWord(word) {
  const stripped = stripPunctAndDiacritics(normalizePersianCharacters(word)).toLowerCase();
  if (!stripped) return false;
  if (FILLER_ROOTS.has(stripped)) return true;
  let collapsed = '';
  for (let i = 0; i < stripped.length; i++) {
    if (i === 0 || stripped[i] !== stripped[i - 1]) collapsed += stripped[i];
  }
  return stripped.length >= 2 && FILLER_ROOTS.has(collapsed);
}

function fixBasicHalfSpace(word) {
  return word.replace(MI_PREFIX_VERBS, '$1\u200C$2');
}

function applyFormalRules(word) {
  let result = fixBasicHalfSpace(word);
  if (result.length > 4) {
    if (result.endsWith('مون') && !result.endsWith('آزمون') && !result.endsWith('پیمون')) {
      result = result.slice(0, -3) + 'مان';
    } else if (result.endsWith('تون') && !result.endsWith('ستون') && !result.endsWith('کارتون')) {
      result = result.slice(0, -3) + 'تان';
    } else if (result.endsWith('شون')) {
      result = result.slice(0, -3) + 'شان';
    }
  }
  return result;
}

function applyWritingStyleToWord(word, writingStyle) {
  const normalized = normalizePersianCharacters(word);
  if (writingStyle !== 'FORMAL') {
    return fixBasicHalfSpace(normalized);
  }
  let leadEnd = 0;
  while (leadEnd < normalized.length && isPunctuation(normalized[leadEnd])) leadEnd++;
  const leadingPunct = normalized.slice(0, leadEnd);
  const rest = normalized.slice(leadEnd);
  let trailStart = rest.length;
  while (trailStart > 0 && isPunctuation(rest[trailStart - 1])) trailStart--;
  const core = rest.slice(0, trailStart);
  const trailingPunct = rest.slice(trailStart);
  if (!core) return normalized;
  if (/[a-zA-Z]/.test(core)) return normalized;
  const clean = core.replace(DIACRITICS_REGEX, '');
  const mapped = COLLOQUIAL_TO_FORMAL[clean] || applyFormalRules(clean);
  return `${leadingPunct}${mapped}${trailingPunct}`;
}

function processWords(words, { removeFillers = true, writingStyle = 'COLLOQUIAL' } = {}) {
  const output = [];
  for (const w of words) {
    const normalized = normalizePersianCharacters(w.text || '').trim();
    if (!normalized) continue;
    if ([...normalized].every((c) => isPunctuation(c))) {
      if (output.length > 0) {
        const prev = output[output.length - 1];
        output[output.length - 1] = {
          ...prev,
          text: prev.text + normalized,
          endMs: Math.max(prev.endMs, w.endMs)
        };
      }
      continue;
    }
    const filler = Boolean(w.isFiller) || isFillerWord(normalized);
    if (removeFillers && filler) continue;
    const styled = applyWritingStyleToWord(normalized, writingStyle);
    output.push({ ...w, text: styled, isFiller: filler });
  }
  return output;
}

function applyVocabularyReplacements(words, replacements = []) {
  if (!Array.isArray(replacements) || replacements.length === 0) return words;
  const active = replacements.filter((r) => r && r.wrong && r.wrong.trim());
  if (active.length === 0) return words;
  return words.map((w) => {
    let text = w.text;
    for (const rule of active) {
      const target = normalizePersianCharacters(rule.wrong.trim());
      const repl = normalizePersianCharacters((rule.correct || '').trim());
      if (target && text.includes(target)) {
        text = text.split(target).join(repl);
      }
    }
    return text === w.text ? w : { ...w, text };
  });
}

function buildWhisperInitialPrompt(vocab = { terms: [], replacements: [] }) {
  const terms = [...(vocab.terms || []), ...(vocab.replacements || []).map((r) => r.correct)]
    .map((t) => normalizePersianCharacters(String(t || '')).trim())
    .filter(Boolean);
  const uniq = Array.from(new Set(terms));
  if (uniq.length === 0) return null;
  return uniq.slice(0, 40).join('، ');
}

function buildCues(words, maxWordsPerCue = 3, pauseSplitThresholdMs = 520) {
  if (!words || words.length === 0) return [];
  const safeMax = Math.max(1, Math.min(12, Math.round(maxWordsPerCue || 3)));

  const phrases = [];
  let currentPhrase = [];

  for (let i = 0; i < words.length; i++) {
    const word = words[i];
    if (currentPhrase.length > 0) {
      const prev = currentPhrase[currentPhrase.length - 1];
      const gapMs = word.startMs - prev.endMs;
      const lastCh = prev.text ? prev.text[prev.text.length - 1] : '';
      const prevEndsSentence = SENTENCE_END_PUNCT.has(lastCh);
      const prevEndsClause = CLAUSE_PUNCT.has(lastCh) && currentPhrase.length >= safeMax;
      if (gapMs >= pauseSplitThresholdMs || prevEndsSentence || prevEndsClause) {
        phrases.push(currentPhrase);
        currentPhrase = [];
      }
    }
    currentPhrase.push(word);
    if (i === words.length - 1 && currentPhrase.length > 0) {
      phrases.push(currentPhrase);
    }
  }

  const cues = [];
  for (const phrase of phrases) {
    if (safeMax === 1) {
      for (const w of phrase) {
        cues.push({
          id: genId(),
          words: [w],
          startMs: w.startMs,
          endMs: w.endMs,
          secondaryText: null,
          customPositionX: null,
          customPositionY: null
        });
      }
      continue;
    }

    let cursor = 0;
    while (cursor < phrase.length) {
      const remaining = phrase.length - cursor;
      let chunkSize;
      if (remaining <= safeMax) {
        chunkSize = remaining;
      } else if (remaining === safeMax + 1 && safeMax >= 3) {
        chunkSize = Math.floor((remaining + 1) / 2);
      } else {
        chunkSize = safeMax;
      }
      const slice = phrase.slice(cursor, Math.min(phrase.length, cursor + chunkSize));
      cues.push({
        id: genId(),
        words: slice,
        startMs: slice[0].startMs,
        endMs: slice[slice.length - 1].endMs,
        secondaryText: null,
        customPositionX: null,
        customPositionY: null
      });
      cursor += chunkSize;
    }
  }
  return cues;
}

function rebuildCueWordsFromText(cue, newFullText) {
  const normalized = normalizePersianCharacters(newFullText || '').trim();
  const tokens = normalized.split(/\s+/).filter(Boolean);
  if (tokens.length === 0) return null;

  let updatedWords;
  if (tokens.length === cue.words.length) {
    updatedWords = cue.words.map((oldWord, idx) => ({ ...oldWord, text: tokens[idx] }));
  } else {
    const cueStart = Math.max(0, cue.startMs);
    const cueEnd = Math.max(cueStart + tokens.length * 60, cue.endMs);
    const spanMs = cueEnd - cueStart;
    const weights = tokens.map((t) => Math.max(2, t.length));
    const totalWeight = Math.max(1, weights.reduce((a, b) => a + b, 0));

    const emphasisByText = new Map();
    for (const w of cue.words) {
      if (w.emphasisColor || (w.emphasisScale && w.emphasisScale > 1.05)) {
        emphasisByText.set(w.text, w);
      }
    }

    let acc = 0;
    let prevEnd = cueStart;
    updatedWords = tokens.map((token, idx) => {
      const startMs = idx === 0 ? cueStart : prevEnd;
      acc += weights[idx];
      const targetEnd = idx === tokens.length - 1
        ? cueEnd
        : Math.round(cueStart + (acc / totalWeight) * spanMs);
      const endMs = Math.max(startMs + 50, targetEnd);
      prevEnd = endMs;
      const prevStyle = emphasisByText.get(token);
      return {
        id: genId(),
        text: token,
        startMs,
        endMs,
        confidence: 1,
        isFiller: false,
        emphasisColor: prevStyle ? prevStyle.emphasisColor : null,
        emphasisScale: prevStyle ? prevStyle.emphasisScale : 1
      };
    });
  }

  return {
    ...cue,
    words: updatedWords,
    startMs: updatedWords[0].startMs,
    endMs: updatedWords[updatedWords.length - 1].endMs
  };
}

function emojiForWord(word) {
  const clean = normalizePersianCharacters(word || '')
    .toLowerCase()
    .replace(/[.,،؛:!؟?«»"'()[\]{}…\-]/g, '')
    .trim();
  if (clean.length < 2) return null;
  for (const entry of KEYWORD_TO_EMOJI) {
    if (entry.words.some((k) => clean === k || (clean.length >= 4 && k.length >= 4 && clean.startsWith(k)))) {
      return entry.emoji;
    }
  }
  return null;
}

function emojiForCueWords(words) {
  for (const w of words || []) {
    const text = typeof w === 'string' ? w : w.text;
    const e = emojiForWord(text);
    if (e) return e;
  }
  return null;
}

function clipAndShiftCuesForTrim(project) {
  const dur = project.durationMs || 0;
  const trimStart = Math.max(0, project.trimStartMs || 0);
  const trimEnd = project.trimEndMs > trimStart && project.trimEndMs <= Math.max(dur, project.trimEndMs)
    ? project.trimEndMs
    : dur;
  const isTrimmed = trimStart > 50 || (dur > 0 && trimEnd > 0 && trimEnd < dur - 50);
  if (!isTrimmed) return project.cues || [];

  const trimmedDur = Math.max(200, trimEnd - trimStart);
  const out = [];
  for (const cue of project.cues || []) {
    if (cue.endMs <= trimStart || cue.startMs >= trimEnd) continue;
    const shiftedWords = [];
    for (const w of cue.words || []) {
      if (w.endMs <= trimStart || w.startMs >= trimEnd) continue;
      const ws = Math.max(0, Math.min(trimmedDur, w.startMs - trimStart));
      const we = Math.max(ws + 40, Math.min(Math.max(trimmedDur, ws + 40), w.endMs - trimStart));
      shiftedWords.push({ ...w, startMs: ws, endMs: we });
    }
    if (shiftedWords.length === 0) continue;
    out.push({
      ...cue,
      words: shiftedWords,
      startMs: shiftedWords[0].startMs,
      endMs: shiftedWords[shiftedWords.length - 1].endMs
    });
  }
  return out;
}

module.exports = {
  genId,
  toPersianDigits,
  normalizePersianCharacters,
  isFillerWord,
  applyWritingStyleToWord,
  processWords,
  applyVocabularyReplacements,
  buildWhisperInitialPrompt,
  buildCues,
  rebuildCueWordsFromText,
  emojiForWord,
  emojiForCueWords,
  clipAndShiftCuesForTrim
};
