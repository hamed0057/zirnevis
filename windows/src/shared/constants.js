'use strict';

/**
 * Zirnevis Studio Desktop — Shared Constants, 18 Viral Subtitle Styles,
 * 6 One-Tap Style Packs, 19 Bundled Persian Fonts, 8 Aspect Ratios,
 * 6 Desktop Export Modes, and Multi-Model Offline Whisper Catalog.
 */

const GITHUB_REPO = 'hamed0057/zirnevis';
const GITHUB_RELEASE_TAG = 'v1.0.0';

const OFFLINE_MODELS = [
  {
    id: 'persian_large_v3_turbo_q5_0',
    persianName: 'مدل فارسی حرفه‌ای (Large-v3-Turbo Q5)',
    badge: 'پیشنهادی ★',
    description:
      'بالاترین دقت در فارسی محاوره‌ای، رسمی و کلمات انگلیسی — کاملاً رایگان، سریع و ۱۰۰٪ آفلاین (همان مدل ویژه نسخه اندروید)',
    fileName: 'ggml-large-v3-turbo-persian-q5_0.bin',
    expectedSizeBytes: 574041195,
    sizeMb: 574,
    sha256: 'd832fe5cd81c756bc1962765cff4a33cacde00a7701809837875245870b6d5a8',
    dtwPreset: 'large.v3.turbo',
    recommended: true,
    downloadUrls: [
      `https://github.com/${GITHUB_REPO}/releases/download/${GITHUB_RELEASE_TAG}/ggml-large-v3-turbo-persian-q5_0.bin`,
      'https://huggingface.co/pejmans21/whisper-large-v3-turbo-persian-ggml/resolve/main/ggml-large-v3-turbo-persian-q5_0.bin'
    ]
  },
  {
    id: 'multilingual_large_v3_turbo_q8_0',
    persianName: 'مدل استودیویی چندزبانه (Large-v3-Turbo Q8)',
    badge: 'استودیویی PC',
    description:
      'مدل ۸۷۴ مگابایتی مخصوص کامپیوتر با دقت فوق‌العاده در ۹۹ زبان (عالی برای ویدیوهای انگلیسی، عربی، ترکی و ترجمه هم‌زمان)',
    fileName: 'ggml-large-v3-turbo-q8_0.bin',
    expectedSizeBytes: 874188075,
    sizeMb: 874,
    sha256: null,
    dtwPreset: 'large.v3.turbo',
    recommended: false,
    downloadUrls: [
      'https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-large-v3-turbo-q8_0.bin'
    ]
  },
  {
    id: 'multilingual_medium_q5_0',
    persianName: 'مدل سبک و سریع چندزبانه (Medium Q5)',
    badge: 'سبک و سریع',
    description:
      'مناسب برای لپ‌تاپ‌های قدیمی یا رم ۴ گیگابایت — سرعت بالا در فارسی و انگلیسی با حجم کمتر',
    fileName: 'ggml-medium-q5_0.bin',
    expectedSizeBytes: 539212467,
    sizeMb: 539,
    sha256: null,
    dtwPreset: 'medium',
    recommended: false,
    downloadUrls: [
      'https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-medium-q5_0.bin'
    ]
  }
];

const PERSIAN_FONTS = [
  { id: 'VAZIRMATN_BLACK', persianTitle: 'وزیرمتن فوق‌ضخیم', fileName: 'vazirmatn_black.ttf', weight: 900 },
  { id: 'VAZIRMATN_BOLD', persianTitle: 'وزیرمتن ضخیم', fileName: 'vazirmatn_bold.ttf', weight: 700 },
  { id: 'VAZIRMATN_REGULAR', persianTitle: 'وزیرمتن معمولی', fileName: 'vazirmatn_regular.ttf', weight: 400 },
  { id: 'LALEZAR', persianTitle: 'لاله‌زار (تیتر ریلز)', fileName: 'lalezar_regular.ttf', weight: 400 },
  { id: 'SAHEL_BLACK', persianTitle: 'ساحل بولد', fileName: 'sahel_black.ttf', weight: 900 },
  { id: 'BALOO_BHAIJAAN', persianTitle: 'بالو (گرد و فانتزی)', fileName: 'baloo_bhaijaan.ttf', weight: 800 },
  { id: 'MARHEY', persianTitle: 'مرحی (پرانرژی ریلز)', fileName: 'marhey_bold.ttf', weight: 700 },
  { id: 'LEMONADA', persianTitle: 'لمونادا (دست‌نویس)', fileName: 'lemonada_bold.ttf', weight: 700 },
  { id: 'TANHA', persianTitle: 'تنها (تیتر خاص)', fileName: 'tanha.ttf', weight: 400 },
  { id: 'ESTEDAD_BOLD', persianTitle: 'استعداد ضخیم', fileName: 'estedad_bold.ttf', weight: 700 },
  { id: 'ESTEDAD_LIGHT', persianTitle: 'استعداد ظریف', fileName: 'estedad_light.ttf', weight: 300 },
  { id: 'SHABNAM_BOLD', persianTitle: 'شبنم ضخیم', fileName: 'shabnam_bold.ttf', weight: 700 },
  { id: 'SAMIM_BOLD', persianTitle: 'صمیم نرم', fileName: 'samim_bold.ttf', weight: 700 },
  { id: 'GANDOM', persianTitle: 'گندم کلاسیک', fileName: 'gandom.ttf', weight: 400 },
  { id: 'NAHID', persianTitle: 'ناهید ظریف', fileName: 'nahid.ttf', weight: 400 },
  { id: 'IBM_PLEX_BOLD', persianTitle: 'آی‌بی‌ام مدرن', fileName: 'ibm_plex_arabic_bold.ttf', weight: 700 },
  { id: 'PARASTOO_BOLD', persianTitle: 'پرستو کتابی', fileName: 'parastoo_bold.ttf', weight: 700 },
  { id: 'MIRZA_BOLD', persianTitle: 'میرزا هنری', fileName: 'mirza_bold.ttf', weight: 700 },
  { id: 'AMIRI_BOLD', persianTitle: 'امیری کلاسیک', fileName: 'amiri_bold.ttf', weight: 700 }
];

const SUBTITLE_STYLE_PRESETS = [
  { id: 'INSTAGRAM', persianTitle: 'اینستاگرامی', persianSubtitle: '۲ تا ۳ کلمه درشت تیتر', sample: 'ریلز پرو', recommendedMaxWordsPerCue: 3 },
  { id: 'HORMOZI', persianTitle: 'وایرال رنگی', persianSubtitle: 'کلمات رنگی متناوب پرانرژی', sample: 'بچه‌ها ببین!', recommendedMaxWordsPerCue: 3 },
  { id: 'KARAOKE', persianTitle: 'کارائوکه', persianSubtitle: 'تغییر رنگ همزمان با تلفظ', sample: 'خیلی خوب', recommendedMaxWordsPerCue: 5 },
  { id: 'HIGHLIGHT', persianTitle: 'هایلایت', persianSubtitle: 'کادر رنگی متحرک پشت کلمه', sample: 'امروز جالب', recommendedMaxWordsPerCue: 4 },
  { id: 'POPUP', persianTitle: 'پاپ‌آپ', persianSubtitle: 'بزرگ شدن فنری کلمه فعال', sample: 'یه پاپ!', recommendedMaxWordsPerCue: 4 },
  { id: 'COMIC_3D', persianTitle: 'سه‌بعدی بولد', persianSubtitle: 'سایه سخت لایه‌ای و جذاب', sample: 'بولد ۳بعدی', recommendedMaxWordsPerCue: 3 },
  { id: 'GLASS_PILL', persianTitle: 'شیشه‌ای مدرن', persianSubtitle: 'کادر نیمه‌شفاف سبک آیفون', sample: 'شیشه‌ای', recommendedMaxWordsPerCue: 5 },
  { id: 'GRADIENT_FIRE', persianTitle: 'گرادیان آتشین', persianSubtitle: 'طیف رنگی نارنجی و طلایی', sample: 'آتشین', recommendedMaxWordsPerCue: 4 },
  { id: 'UNDERLINE', persianTitle: 'زیرخط متحرک', persianSubtitle: 'خط نورانی زیر کلمه فعال', sample: 'زیرخط', recommendedMaxWordsPerCue: 4 },
  { id: 'FULL_BOX', persianTitle: 'باکس تیک‌تاکی', persianSubtitle: 'پس‌زمینه رنگی و متن خوانا', sample: 'باکس زرد', recommendedMaxWordsPerCue: 5 },
  { id: 'NEON', persianTitle: 'نئونی', persianSubtitle: 'درخشش چندلایه نور رنگی', sample: 'نئونی', recommendedMaxWordsPerCue: 4 },
  { id: 'GLITCH_RGB', persianTitle: 'گلیچ رنگی', persianSubtitle: 'افکت سایبرپانک قرمز و آبی', sample: 'گلیچ RGB', recommendedMaxWordsPerCue: 3 },
  { id: 'TYPEWRITER', persianTitle: 'تایپی', persianSubtitle: 'تایپ تدریجی راست‌به‌چپ', sample: 'تایپی...', recommendedMaxWordsPerCue: 6 },
  { id: 'SINGLE_WORD', persianTitle: 'تک‌کلمه‌ای', persianSubtitle: 'نمایش جداگانه هر کلمه', sample: 'بمب!', recommendedMaxWordsPerCue: 1 },
  { id: 'CLASSIC', persianTitle: 'کلاسیک', persianSubtitle: 'نوشته سفید با دورخط مشکی', sample: 'کلاسیک', recommendedMaxWordsPerCue: 6 },
  { id: 'CINEMATIC', persianTitle: 'سینمایی', persianSubtitle: 'فونت ظریف با پس‌زمینه محو', sample: 'سینمایی', recommendedMaxWordsPerCue: 7 },
  { id: 'NEWS_BAR', persianTitle: 'پادکست و خبر', persianSubtitle: 'نوار رسمی با خط رنگی کنار', sample: 'پادکست', recommendedMaxWordsPerCue: 6 },
  { id: 'MINIMAL', persianTitle: 'مینیمال', persianSubtitle: 'نوشته ساده با سایه نرم', sample: 'مینیمال', recommendedMaxWordsPerCue: 6 }
];

const ENTRY_ANIMATIONS = [
  { id: 'NONE', persianTitle: 'بدون انیمیشن' },
  { id: 'FADE', persianTitle: 'محو نرم' },
  { id: 'POP_SPRING', persianTitle: 'پرش فنری' },
  { id: 'SLIDE_UP', persianTitle: 'ورود از پایین' },
  { id: 'ZOOM', persianTitle: 'بزرگ‌نمایی' }
];

const ASPECT_RATIOS = [
  { id: 'ORIGINAL', persianTitle: 'اصلی ویدیو', ratioLabel: 'بدون تغییر', w: 0, h: 0 },
  { id: 'REELS_9_16', persianTitle: 'ریلز و تیک‌تاک', ratioLabel: '۹:۱۶', w: 9, h: 16 },
  { id: 'POST_4_5', persianTitle: 'پست عمودی', ratioLabel: '۴:۵', w: 4, h: 5 },
  { id: 'PORTRAIT_3_4', persianTitle: 'پرتره', ratioLabel: '۳:۴', w: 3, h: 4 },
  { id: 'SQUARE_1_1', persianTitle: 'مربع پست', ratioLabel: '۱:۱', w: 1, h: 1 },
  { id: 'CLASSIC_4_3', persianTitle: 'آموزشی', ratioLabel: '۴:۳', w: 4, h: 3 },
  { id: 'YOUTUBE_16_9', persianTitle: 'یوتیوب افقی', ratioLabel: '۱۶:۹', w: 16, h: 9 },
  { id: 'CINEMA_21_9', persianTitle: 'سینمایی', ratioLabel: '۲۱:۹', w: 21, h: 9 }
];

const FRAME_FIT_MODES = [
  { id: 'FIT', persianTitle: 'کامل (نوار مشکی)' },
  { id: 'BLUR_BG', persianTitle: 'پس‌زمینه تار' },
  { id: 'CROP_FILL', persianTitle: 'پر کردن (برش)' }
];

const EXPORT_QUALITIES = [
  { id: 'ORIGINAL', persianTitle: 'کیفیت اصلی ویدیو', shortSidePx: 0 },
  { id: 'UHD_4K', persianTitle: 'اولترا اچ‌دی 4K', shortSidePx: 2160 },
  { id: 'FULL_HD_1080P', persianTitle: 'فول اچ‌دی ۱۰۸۰p', shortSidePx: 1080 },
  { id: 'HD_720P', persianTitle: 'اچ‌دی ۷۲۰p', shortSidePx: 720 }
];

const EXPORT_MODES = [
  { id: 'BURNED_VIDEO', persianTitle: 'ویدیو کامل MP4', desc: 'چسباندن دائمی زیرنویس متحرک روی ویدیو' },
  { id: 'ALPHA_MOV', persianTitle: 'شفاف Alpha (پریمیر / افتر افکت)', desc: 'پس‌زمینه کاملاً شفاف ProRes 4444 بدون نیاز به پرده‌سبز!' },
  { id: 'ALPHA_WEBM', persianTitle: 'شفاف سبک (WebM VP9 Alpha)', desc: 'پس‌زمینه شفاف با حجم کم برای CapCut و OBS' },
  { id: 'GREEN_SCREEN', persianTitle: 'پرده‌سبز (Chroma Key)', desc: 'ویدیوی MP4 با پس‌زمینه سبز خالص #00FF00' },
  { id: 'BLACK_SCREEN', persianTitle: 'مشکی (Overlay / Screen)', desc: 'پس‌زمینه مشکی خالص عالی برای طرح‌های نئونی و نورانی' }
];

const WATERMARK_POSITIONS = [
  { id: 'TOP_LEFT', persianTitle: 'بالا چپ' },
  { id: 'TOP_RIGHT', persianTitle: 'بالا راست' },
  { id: 'TOP_CENTER', persianTitle: 'بالا وسط' },
  { id: 'BOTTOM_LEFT', persianTitle: 'پایین چپ' },
  { id: 'BOTTOM_RIGHT', persianTitle: 'پایین راست' }
];

const SPEECH_LANGUAGES = [
  { id: 'PERSIAN', persianTitle: 'فارسی', whisperCode: 'fa' },
  { id: 'ENGLISH', persianTitle: 'انگلیسی', whisperCode: 'en' },
  { id: 'AUTO', persianTitle: 'خودکار (۹۹ زبان)', whisperCode: 'auto' }
];

function defaultStyleForPreset(presetId) {
  const base = {
    preset: presetId || 'INSTAGRAM',
    font: 'VAZIRMATN_BLACK',
    customFontPath: null,
    fontSizeSp: 38,
    textColor: '#FFFFFF',
    activeWordColor: '#FFD43B',
    highlightPillColor: '#FF3B5C',
    strokeColor: '#000000',
    strokeWidthPx: 6,
    shadowRadiusPx: 10,
    shadowColor: 'rgba(0,0,0,0.8)',
    backgroundColor: '#0E111B',
    backgroundAlpha: 0,
    backgroundCornerRadiusPx: 22,
    neonGlowColor: '#00F0FF',
    animation: 'POP_SPRING',
    positionX: 0.5,
    positionY: 0.76,
    rotationDegrees: 0,
    maxWordsPerCue: 3,
    lineSpacingMultiplier: 1.25,
    autoEmojiEnabled: false,
    persianDigitsInSubtitles: true,
    watermarkText: '',
    watermarkPosition: 'TOP_LEFT',
    customPresetName: null
  };

  switch (presetId) {
    case 'CLASSIC':
      return { ...base, font: 'VAZIRMATN_BOLD', fontSizeSp: 32, activeWordColor: '#FFFFFF', strokeWidthPx: 7, shadowRadiusPx: 6, animation: 'FADE', maxWordsPerCue: 6 };
    case 'KARAOKE':
      return { ...base, font: 'VAZIRMATN_BLACK', fontSizeSp: 36, textColor: '#E6FFFFFF', activeWordColor: '#FFD43B', strokeWidthPx: 6, shadowRadiusPx: 8, animation: 'FADE', maxWordsPerCue: 5 };
    case 'INSTAGRAM':
      return { ...base, font: 'LALEZAR', fontSizeSp: 44, textColor: '#FFFFFF', activeWordColor: '#4ADE80', strokeWidthPx: 8, shadowRadiusPx: 12, animation: 'POP_SPRING', maxWordsPerCue: 3 };
    case 'HORMOZI':
      return { ...base, font: 'SAHEL_BLACK', fontSizeSp: 44, textColor: '#FFFFFF', activeWordColor: '#FFE135', highlightPillColor: '#22C55E', strokeWidthPx: 9, shadowRadiusPx: 14, animation: 'POP_SPRING', maxWordsPerCue: 3 };
    case 'POPUP':
      return { ...base, font: 'SAHEL_BLACK', fontSizeSp: 40, textColor: '#FFFFFF', activeWordColor: '#FFB703', strokeColor: '#0A0A0F', strokeWidthPx: 7, shadowRadiusPx: 10, animation: 'POP_SPRING', maxWordsPerCue: 4 };
    case 'COMIC_3D':
      return { ...base, font: 'LALEZAR', fontSizeSp: 45, textColor: '#FFE135', activeWordColor: '#FFFFFF', strokeWidthPx: 9, shadowRadiusPx: 0, animation: 'ZOOM', maxWordsPerCue: 3 };
    case 'GLASS_PILL':
      return { ...base, font: 'VAZIRMATN_BOLD', fontSizeSp: 31, textColor: '#FFFFFF', activeWordColor: '#38BDF8', strokeWidthPx: 0, shadowRadiusPx: 6, backgroundColor: '#141824', backgroundAlpha: 0.78, backgroundCornerRadiusPx: 28, animation: 'FADE', maxWordsPerCue: 5 };
    case 'GRADIENT_FIRE':
      return { ...base, font: 'VAZIRMATN_BLACK', fontSizeSp: 40, textColor: '#FFD43B', activeWordColor: '#FF2E7E', strokeColor: '#14070C', strokeWidthPx: 7, shadowRadiusPx: 12, animation: 'POP_SPRING', maxWordsPerCue: 4 };
    case 'UNDERLINE':
      return { ...base, font: 'VAZIRMATN_BLACK', fontSizeSp: 36, textColor: '#FFFFFF', activeWordColor: '#FF5733', strokeWidthPx: 5, shadowRadiusPx: 8, animation: 'SLIDE_UP', maxWordsPerCue: 4 };
    case 'FULL_BOX':
      return { ...base, font: 'VAZIRMATN_BLACK', fontSizeSp: 33, textColor: '#0B0D14', activeWordColor: '#FF3B5C', strokeWidthPx: 0, shadowRadiusPx: 0, backgroundColor: '#FFE135', backgroundAlpha: 0.96, backgroundCornerRadiusPx: 16, animation: 'POP_SPRING', maxWordsPerCue: 5 };
    case 'NEON':
      return { ...base, font: 'VAZIRMATN_BLACK', fontSizeSp: 38, textColor: '#FFFFFF', activeWordColor: '#7DF9FF', strokeColor: '#00E5FF', strokeWidthPx: 2, shadowRadiusPx: 22, neonGlowColor: '#FF2E93', animation: 'FADE', maxWordsPerCue: 4 };
    case 'GLITCH_RGB':
      return { ...base, font: 'SAHEL_BLACK', fontSizeSp: 40, textColor: '#FFFFFF', activeWordColor: '#00F0FF', highlightPillColor: '#FF2A5F', strokeWidthPx: 4, shadowRadiusPx: 8, animation: 'ZOOM', maxWordsPerCue: 3 };
    case 'CINEMATIC':
      return { ...base, font: 'ESTEDAD_LIGHT', fontSizeSp: 28, textColor: '#F8FAAC', activeWordColor: '#FFFFFF', strokeWidthPx: 0, shadowRadiusPx: 4, backgroundColor: '#0C0E16', backgroundAlpha: 0.68, backgroundCornerRadiusPx: 18, animation: 'FADE', positionY: 0.84, maxWordsPerCue: 7 };
    case 'NEWS_BAR':
      return { ...base, font: 'VAZIRMATN_BOLD', fontSizeSp: 30, textColor: '#FFFFFF', activeWordColor: '#FF5733', strokeWidthPx: 0, shadowRadiusPx: 4, backgroundColor: '#0E111B', backgroundAlpha: 0.9, backgroundCornerRadiusPx: 10, animation: 'SLIDE_UP', positionY: 0.84, maxWordsPerCue: 6 };
    case 'TYPEWRITER':
      return { ...base, font: 'SHABNAM_BOLD', fontSizeSp: 33, textColor: '#FFFFFF', activeWordColor: '#38BDF8', strokeWidthPx: 4, shadowRadiusPx: 6, backgroundColor: '#0F172A', backgroundAlpha: 0.55, backgroundCornerRadiusPx: 16, animation: 'NONE', maxWordsPerCue: 6 };
    case 'HIGHLIGHT':
      return { ...base, font: 'VAZIRMATN_BLACK', fontSizeSp: 38, textColor: '#FFFFFF', activeWordColor: '#FFFFFF', highlightPillColor: '#FF3B5C', strokeWidthPx: 4, shadowRadiusPx: 8, animation: 'SLIDE_UP', maxWordsPerCue: 4 };
    case 'MINIMAL':
      return { ...base, font: 'ESTEDAD_BOLD', fontSizeSp: 30, textColor: '#F5F5F7', activeWordColor: '#F5F5F7', strokeWidthPx: 0, shadowRadiusPx: 14, animation: 'FADE', positionY: 0.8, maxWordsPerCue: 6 };
    case 'SINGLE_WORD':
      return { ...base, font: 'LALEZAR', fontSizeSp: 54, textColor: '#FFE135', activeWordColor: '#FFE135', strokeWidthPx: 10, shadowRadiusPx: 14, animation: 'ZOOM', positionY: 0.7, maxWordsPerCue: 1 };
    default:
      return base;
  }
}

const VIRAL_STYLE_PACKS = [
  {
    id: 'pack_viral_reels',
    emoji: '🔥',
    title: 'ریلز وایرال',
    subtitle: 'رنگی + ایموجی',
    accentColor: '#FFE135',
    buildConfig: () => ({ ...defaultStyleForPreset('HORMOZI'), font: 'SAHEL_BLACK', autoEmojiEnabled: true, animation: 'POP_SPRING' })
  },
  {
    id: 'pack_podcast',
    emoji: '🎙️',
    title: 'پادکست شیک',
    subtitle: 'نوار رسمی خوانا',
    accentColor: '#FF5733',
    buildConfig: () => ({ ...defaultStyleForPreset('NEWS_BAR'), font: 'VAZIRMATN_BOLD', animation: 'SLIDE_UP' })
  },
  {
    id: 'pack_cinema',
    emoji: '🎬',
    title: 'سینمایی',
    subtitle: 'فونت ظریف محو',
    accentColor: '#F8FAAC',
    buildConfig: () => ({ ...defaultStyleForPreset('CINEMATIC'), font: 'ESTEDAD_LIGHT', animation: 'FADE' })
  },
  {
    id: 'pack_energy',
    emoji: '⚡',
    title: 'انگیزشی بولد',
    subtitle: 'سه‌بعدی لاله‌زار',
    accentColor: '#FFB703',
    buildConfig: () => ({ ...defaultStyleForPreset('COMIC_3D'), font: 'LALEZAR', animation: 'ZOOM' })
  },
  {
    id: 'pack_story',
    emoji: '📱',
    title: 'استوری مدرن',
    subtitle: 'کادر شیشه‌ای',
    accentColor: '#38BDF8',
    buildConfig: () => ({ ...defaultStyleForPreset('GLASS_PILL'), font: 'BALOO_BHAIJAAN', animation: 'FADE' })
  },
  {
    id: 'pack_minimal',
    emoji: '💎',
    title: 'مینیمال تمیز',
    subtitle: 'ساده و لوکس',
    accentColor: '#E2E8F0',
    buildConfig: () => ({ ...defaultStyleForPreset('MINIMAL'), font: 'IBM_PLEX_BOLD', animation: 'FADE' })
  }
];

function toEven(v) {
  return Math.floor((Math.max(16, Math.round(v)) + 1) / 2) * 2;
}

function computeAspectRatioFloat(aspectRatioId, srcWidth, srcHeight) {
  const found = ASPECT_RATIOS.find((a) => a.id === aspectRatioId);
  if (!found || found.id === 'ORIGINAL' || !found.w || !found.h) {
    const r = Math.max(1, srcWidth || 1080) / Math.max(1, srcHeight || 1920);
    return Math.min(2.8, Math.max(0.35, r));
  }
  return found.w / found.h;
}

function computeOutputDimensions(srcWidth, srcHeight, aspectRatioId, qualityId) {
  const safeW = Math.max(16, srcWidth || 1080);
  const safeH = Math.max(16, srcHeight || 1920);
  const srcShort = Math.min(safeW, safeH);
  const qual = EXPORT_QUALITIES.find((q) => q.id === qualityId) || EXPORT_QUALITIES[0];

  if (!aspectRatioId || aspectRatioId === 'ORIGINAL') {
    if (qual.id === 'ORIGINAL' || qual.shortSidePx <= 0) {
      return { width: toEven(safeW), height: toEven(safeH) };
    }
    const ratio = qual.shortSidePx / srcShort;
    return { width: toEven(safeW * ratio), height: toEven(safeH * ratio) };
  }

  const targetShort =
    qual.id === 'ORIGINAL' || qual.shortSidePx <= 0
      ? Math.min(2160, Math.max(720, srcShort))
      : qual.shortSidePx;

  switch (aspectRatioId) {
    case 'REELS_9_16':
      return { width: toEven(targetShort), height: toEven((targetShort * 16) / 9) };
    case 'POST_4_5':
      return { width: toEven(targetShort), height: toEven((targetShort * 5) / 4) };
    case 'PORTRAIT_3_4':
      return { width: toEven(targetShort), height: toEven((targetShort * 4) / 3) };
    case 'SQUARE_1_1':
      return { width: toEven(targetShort), height: toEven(targetShort) };
    case 'CLASSIC_4_3':
      return { width: toEven((targetShort * 4) / 3), height: toEven(targetShort) };
    case 'YOUTUBE_16_9':
      return { width: toEven((targetShort * 16) / 9), height: toEven(targetShort) };
    case 'CINEMA_21_9':
      return { width: toEven((targetShort * 21) / 9), height: toEven(targetShort) };
    default:
      return { width: toEven(safeW), height: toEven(safeH) };
  }
}

/**
 * Caps subtitle overlay bitmap dimensions to 1080p short-side while preserving exact aspect ratio,
 * delivering razor-sharp overlays on 4K timelines at 4x faster rendering speed!
 */
function computeSafeOverlayDimensions(targetW, targetH) {
  const shortSide = Math.max(16, Math.min(targetW, targetH));
  if (shortSide <= 1080) {
    return { width: toEven(targetW), height: toEven(targetH) };
  }
  const scale = 1080 / shortSide;
  return { width: toEven(targetW * scale), height: toEven(targetH * scale) };
}

function defaultTranscriptionOptions() {
  return {
    speechLanguage: 'PERSIAN',
    translateToEnglish: false,
    removeFillers: true,
    writingStyle: 'COLLOQUIAL',
    initialPreset: 'INSTAGRAM',
    accuracyMode: 'FAST',
    enableDenoiser: false,
    useDtwWordSync: false,
    pauseSplitThresholdMs: 520
  };
}

module.exports = {
  GITHUB_REPO,
  GITHUB_RELEASE_TAG,
  OFFLINE_MODELS,
  PERSIAN_FONTS,
  SUBTITLE_STYLE_PRESETS,
  ENTRY_ANIMATIONS,
  ASPECT_RATIOS,
  FRAME_FIT_MODES,
  EXPORT_QUALITIES,
  EXPORT_MODES,
  WATERMARK_POSITIONS,
  SPEECH_LANGUAGES,
  VIRAL_STYLE_PACKS,
  defaultStyleForPreset,
  defaultTranscriptionOptions,
  computeAspectRatioFloat,
  computeOutputDimensions,
  computeSafeOverlayDimensions,
  toEven
};
