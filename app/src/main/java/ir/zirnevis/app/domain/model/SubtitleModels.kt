package ir.zirnevis.app.domain.model

import kotlinx.serialization.Serializable

/**
 * Single spoken word with millisecond-accurate timestamps and optional per-word emphasis styling.
 */
@Serializable
data class TimedWord(
    val id: String,
    val text: String,
    val startMs: Long,
    val endMs: Long,
    val confidence: Float = 1f,
    val isFiller: Boolean = false,
    val emphasisColorArgb: Long? = null,
    val emphasisScale: Float = 1f
)

/**
 * A subtitle cue displayed on screen with per-word timings, optional bilingual 2nd line,
 * and optional per-cue custom position override (null = uses global subtitle position).
 */
@Serializable
data class SubtitleCue(
    val id: String,
    val words: List<TimedWord>,
    val startMs: Long,
    val endMs: Long,
    val secondaryText: String? = null,
    val customPositionX: Float? = null,
    val customPositionY: Float? = null
) {
    val fullText: String
        get() = words.joinToString(" ") { it.text }.trim()
}

/**
 * 18 viral Persian Reels & Video Editor subtitle styles.
 */
@Serializable
enum class SubtitleStylePreset(
    val persianTitle: String,
    val persianSubtitle: String,
    val recommendedMaxWordsPerCue: Int
) {
    INSTAGRAM("اینستاگرامی", "۲ تا ۳ کلمه درشت تیتر", 3),
    HORMOZI("وایرال رنگی", "کلمات رنگی متناوب پرانرژی", 3),
    KARAOKE("کارائوکه", "تغییر رنگ همزمان با تلفظ", 5),
    HIGHLIGHT("هایلایت", "کادر رنگی متحرک پشت کلمه", 4),
    POPUP("پاپ‌آپ", "بزرگ شدن فنری کلمه فعال", 4),
    COMIC_3D("سه‌بعدی بولد", "سایه سخت لایه‌ای و جذاب", 3),
    GLASS_PILL("شیشه‌ای مدرن", "کادر نیمه‌شفاف سبک آیفون", 5),
    GRADIENT_FIRE("گرادیان آتشین", "طیف رنگی نارنجی و طلایی", 4),
    UNDERLINE("زیرخط متحرک", "خط نورانی زیر کلمه فعال", 4),
    FULL_BOX("باکس تیک‌تاکی", "پس‌زمینه رنگی و متن خوانا", 5),
    NEON("نئونی", "درخشش چندلایه نور رنگی", 4),
    GLITCH_RGB("گلیچ رنگی", "افکت سایبرپانک قرمز و آبی", 3),
    TYPEWRITER("تایپی", "تایپ تدریجی راست‌به‌چپ", 6),
    SINGLE_WORD("تک‌کلمه‌ای", "نمایش جداگانه هر کلمه", 1),
    CLASSIC("کلاسیک", "نوشته سفید با دورخط مشکی", 6),
    CINEMATIC("سینمایی", "فونت ظریف با پس‌زمینه محو", 7),
    NEWS_BAR("پادکست و خبر", "نوار رسمی با خط رنگی کنار", 6),
    MINIMAL("مینیمال", "نوشته ساده با سایه نرم", 6)
}

@Serializable
enum class EntryExitAnimation(val persianTitle: String) {
    NONE("بدون انیمیشن"),
    FADE("محو نرم"),
    POP_SPRING("پرش فنری"),
    SLIDE_UP("ورود از پایین"),
    ZOOM("بزرگ‌نمایی")
}

@Serializable
enum class WritingStyle(val persianTitle: String, val description: String) {
    COLLOQUIAL("محاوره‌ای (ریلز)", "حفظ لحن طبیعی مثل «میخوام»، «بچه‌ها»"),
    FORMAL("رسمی و کتابی", "تبدیل افعال رایج به رسمی مثل «می‌خواهم»")
}

@Serializable
enum class SpeechLanguage(val persianTitle: String, val whisperCode: String) {
    PERSIAN("فارسی", "fa"),
    ENGLISH("انگلیسی", "en"),
    AUTO("خودکار", "auto")
}

@Serializable
enum class WatermarkPosition(val persianTitle: String) {
    TOP_LEFT("بالا چپ"),
    TOP_RIGHT("بالا راست"),
    TOP_CENTER("بالا وسط"),
    BOTTOM_LEFT("پایین چپ"),
    BOTTOM_RIGHT("پایین راست")
}

data class ViralStylePack(
    val id: String,
    val emoji: String,
    val title: String,
    val subtitle: String,
    val accentColorArgb: Long,
    val buildConfig: () -> StyleConfig
)

@Serializable
enum class TranscriptionAccuracyMode(val persianTitle: String, val description: String) {
    FAST("سریع و دقیق (پیشنهادی)", "سرعت بالا + دقت عالی مدل فارسی ۵۷۴ مگی"),
    HIGH_ACCURACY("فوق‌دقیق (آهسته‌تر)", "جستجوی دوگانه برای ویدیوهای سخت و شلوغ")
}

@Serializable
enum class PersianFontFamily(
    val persianTitle: String,
    val assetFileName: String,
    val variableWeight: Int? = null
) {
    VAZIRMATN_BLACK("وزیرمتن فوق‌ضخیم", "vazirmatn_black.ttf"),
    VAZIRMATN_BOLD("وزیرمتن ضخیم", "vazirmatn_bold.ttf"),
    VAZIRMATN_REGULAR("وزیرمتن معمولی", "vazirmatn_regular.ttf"),
    LALEZAR("لاله‌زار (تیتر ریلز)", "lalezar_regular.ttf"),
    SAHEL_BLACK("ساحل بولد", "sahel_black.ttf"),
    BALOO_BHAIJAAN("بالو (گرد و فانتزی)", "baloo_bhaijaan.ttf", 800),
    MARHEY("مرحی (پرانرژی ریلز)", "marhey_bold.ttf", 700),
    LEMONADA("لمونادا (دست‌نویس)", "lemonada_bold.ttf", 700),
    TANHA("تنها (تیتر خاص)", "tanha.ttf"),
    ESTEDAD_BOLD("استعداد ضخیم", "estedad_bold.ttf"),
    ESTEDAD_LIGHT("استعداد ظریف", "estedad_light.ttf"),
    SHABNAM_BOLD("شبنم ضخیم", "shabnam_bold.ttf"),
    SAMIM_BOLD("صمیم نرم", "samim_bold.ttf"),
    GANDOM("گندم کلاسیک", "gandom.ttf"),
    NAHID("ناهید ظریف", "nahid.ttf"),
    IBM_PLEX_BOLD("آی‌بی‌ام مدرن", "ibm_plex_arabic_bold.ttf"),
    PARASTOO_BOLD("پرستو کتابی", "parastoo_bold.ttf"),
    MIRZA_BOLD("میرزا هنری", "mirza_bold.ttf"),
    AMIRI_BOLD("امیری کلاسیک", "amiri_bold.ttf")
}

@Serializable
enum class ExportAspectRatio(
    val persianTitle: String,
    val ratioLabel: String,
    val widthRatio: Int,
    val heightRatio: Int
) {
    ORIGINAL("اصلی ویدیو", "بدون تغییر", 0, 0),
    REELS_9_16("ریلز و تیک‌تاک", "۹:۱۶", 9, 16),
    POST_4_5("پست عمودی", "۴:۵", 4, 5),
    PORTRAIT_3_4("پرتره", "۳:۴", 3, 4),
    SQUARE_1_1("مربع پست", "۱:۱", 1, 1),
    CLASSIC_4_3("آموزشی", "۴:۳", 4, 3),
    YOUTUBE_16_9("یوتیوب افقی", "۱۶:۹", 16, 9),
    CINEMA_21_9("سینمایی", "۲۱:۹", 21, 9);

    fun computeFloatRatio(srcWidth: Int, srcHeight: Int): Float {
        if (this == ORIGINAL || widthRatio == 0 || heightRatio == 0) {
            return (srcWidth.coerceAtLeast(1).toFloat() / srcHeight.coerceAtLeast(1).toFloat())
                .coerceIn(0.4f, 2.5f)
        }
        return widthRatio.toFloat() / heightRatio.toFloat()
    }
}

@Serializable
enum class FrameFitMode(val persianTitle: String) {
    FIT("کامل (نوار مشکی)"),
    BLUR_BG("پس‌زمینه تار"),
    CROP_FILL("پر کردن (برش)")
}

@Serializable
enum class ExportQuality(val persianTitle: String, val shortSidePx: Int) {
    ORIGINAL("کیفیت اصلی ویدیو", 0),
    FULL_HD_1080P("فول اچ‌دی ۱۰۸۰p", 1080),
    HD_720P("اچ‌دی ۷۲۰p", 720)
}

@Serializable
enum class ExportMode(val persianTitle: String) {
    BURNED_VIDEO("ویدیو کامل با زیرنویس"),
    GREEN_SCREEN("پرده‌سبز (CapCut / Premiere)"),
    BLACK_SCREEN("پس‌زمینه مشکی (Overlay)")
}

@Serializable
data class CustomReplacementRule(
    val wrong: String,
    val correct: String
)

@Serializable
data class StyleConfig(
    val preset: SubtitleStylePreset = SubtitleStylePreset.INSTAGRAM,
    val font: PersianFontFamily = PersianFontFamily.VAZIRMATN_BLACK,
    val customFontPath: String? = null,
    val fontSizeSp: Float = 38f,
    val textColorArgb: Long = 0xFFFFFFFFL,
    val activeWordColorArgb: Long = 0xFFFFD43BL,
    val highlightPillColorArgb: Long = 0xFFFF3B5CL,
    val strokeColorArgb: Long = 0xFF000000L,
    val strokeWidthPx: Float = 6f,
    val shadowRadiusPx: Float = 10f,
    val shadowColorArgb: Long = 0xCC000000L,
    val backgroundColorArgb: Long = 0x99000000L,
    val backgroundAlpha: Float = 0f,
    val backgroundCornerRadiusPx: Float = 22f,
    val neonGlowColorArgb: Long = 0xFF00F0FFL,
    val animation: EntryExitAnimation = EntryExitAnimation.POP_SPRING,
    val positionX: Float = 0.5f,
    val positionY: Float = 0.76f,
    val rotationDegrees: Float = 0f,
    val maxWordsPerCue: Int = 3,
    val lineSpacingMultiplier: Float = 1.25f,
    val autoEmojiEnabled: Boolean = false,
    val persianDigitsInSubtitles: Boolean = true,
    val watermarkText: String = "",
    val watermarkPosition: WatermarkPosition = WatermarkPosition.TOP_LEFT,
    val customPresetName: String? = null
) {
    companion object {
        val VIRAL_STYLE_PACKS: List<ViralStylePack> = listOf(
            ViralStylePack(
                id = "pack_viral_reels",
                emoji = "🔥",
                title = "ریلز وایرال",
                subtitle = "رنگی + ایموجی",
                accentColorArgb = 0xFFFFE135L,
                buildConfig = {
                    defaultFor(SubtitleStylePreset.HORMOZI).copy(
                        font = PersianFontFamily.SAHEL_BLACK,
                        autoEmojiEnabled = true,
                        animation = EntryExitAnimation.POP_SPRING
                    )
                }
            ),
            ViralStylePack(
                id = "pack_podcast",
                emoji = "🎙️",
                title = "پادکست شیک",
                subtitle = "نوار رسمی خوانا",
                accentColorArgb = 0xFFFF5733L,
                buildConfig = {
                    defaultFor(SubtitleStylePreset.NEWS_BAR).copy(
                        font = PersianFontFamily.VAZIRMATN_BOLD,
                        animation = EntryExitAnimation.SLIDE_UP
                    )
                }
            ),
            ViralStylePack(
                id = "pack_cinema",
                emoji = "🎬",
                title = "سینمایی",
                subtitle = "فونت ظریف محو",
                accentColorArgb = 0xFFF8FAACL,
                buildConfig = {
                    defaultFor(SubtitleStylePreset.CINEMATIC).copy(
                        font = PersianFontFamily.ESTEDAD_LIGHT,
                        animation = EntryExitAnimation.FADE
                    )
                }
            ),
            ViralStylePack(
                id = "pack_energy",
                emoji = "⚡",
                title = "انگیزشی بولد",
                subtitle = "سه‌بعدی لاله‌زار",
                accentColorArgb = 0xFFFFB703L,
                buildConfig = {
                    defaultFor(SubtitleStylePreset.COMIC_3D).copy(
                        font = PersianFontFamily.LALEZAR,
                        animation = EntryExitAnimation.ZOOM
                    )
                }
            ),
            ViralStylePack(
                id = "pack_story",
                emoji = "📱",
                title = "استوری مدرن",
                subtitle = "کادر شیشه‌ای",
                accentColorArgb = 0xFF38BDF8L,
                buildConfig = {
                    defaultFor(SubtitleStylePreset.GLASS_PILL).copy(
                        font = PersianFontFamily.BALOO_BHAIJAAN,
                        animation = EntryExitAnimation.FADE
                    )
                }
            ),
            ViralStylePack(
                id = "pack_minimal",
                emoji = "💎",
                title = "مینیمال تمیز",
                subtitle = "ساده و لوکس",
                accentColorArgb = 0xFFE2E8F0L,
                buildConfig = {
                    defaultFor(SubtitleStylePreset.MINIMAL).copy(
                        font = PersianFontFamily.IBM_PLEX_BOLD,
                        animation = EntryExitAnimation.FADE
                    )
                }
            )
        )

        fun defaultFor(preset: SubtitleStylePreset): StyleConfig = when (preset) {
            SubtitleStylePreset.CLASSIC -> StyleConfig(
                preset = preset,
                font = PersianFontFamily.VAZIRMATN_BOLD,
                fontSizeSp = 32f,
                textColorArgb = 0xFFFFFFFFL,
                activeWordColorArgb = 0xFFFFFFFFL,
                strokeColorArgb = 0xFF000000L,
                strokeWidthPx = 7f,
                shadowRadiusPx = 6f,
                backgroundAlpha = 0f,
                animation = EntryExitAnimation.FADE,
                maxWordsPerCue = 6
            )
            SubtitleStylePreset.KARAOKE -> StyleConfig(
                preset = preset,
                font = PersianFontFamily.VAZIRMATN_BLACK,
                fontSizeSp = 36f,
                textColorArgb = 0xE6FFFFFFL,
                activeWordColorArgb = 0xFFFFD43BL,
                strokeColorArgb = 0xFF000000L,
                strokeWidthPx = 6f,
                shadowRadiusPx = 8f,
                backgroundAlpha = 0f,
                animation = EntryExitAnimation.FADE,
                maxWordsPerCue = 5
            )
            SubtitleStylePreset.INSTAGRAM -> StyleConfig(
                preset = preset,
                font = PersianFontFamily.LALEZAR,
                fontSizeSp = 44f,
                textColorArgb = 0xFFFFFFFFL,
                activeWordColorArgb = 0xFF4ADE80L,
                strokeColorArgb = 0xFF000000L,
                strokeWidthPx = 8f,
                shadowRadiusPx = 12f,
                backgroundAlpha = 0f,
                animation = EntryExitAnimation.POP_SPRING,
                maxWordsPerCue = 3
            )
            SubtitleStylePreset.HORMOZI -> StyleConfig(
                preset = preset,
                font = PersianFontFamily.SAHEL_BLACK,
                fontSizeSp = 44f,
                textColorArgb = 0xFFFFFFFFL,
                activeWordColorArgb = 0xFFFFE135L,
                highlightPillColorArgb = 0xFF22C55EL,
                strokeColorArgb = 0xFF000000L,
                strokeWidthPx = 9f,
                shadowRadiusPx = 14f,
                shadowColorArgb = 0xE6000000L,
                backgroundAlpha = 0f,
                animation = EntryExitAnimation.POP_SPRING,
                maxWordsPerCue = 3
            )
            SubtitleStylePreset.POPUP -> StyleConfig(
                preset = preset,
                font = PersianFontFamily.SAHEL_BLACK,
                fontSizeSp = 40f,
                textColorArgb = 0xFFFFFFFFL,
                activeWordColorArgb = 0xFFFFB703L,
                strokeColorArgb = 0xFF0A0A0FL,
                strokeWidthPx = 7f,
                shadowRadiusPx = 10f,
                backgroundAlpha = 0f,
                animation = EntryExitAnimation.POP_SPRING,
                maxWordsPerCue = 4
            )
            SubtitleStylePreset.COMIC_3D -> StyleConfig(
                preset = preset,
                font = PersianFontFamily.LALEZAR,
                fontSizeSp = 45f,
                textColorArgb = 0xFFFFE135L,
                activeWordColorArgb = 0xFFFFFFFFL,
                strokeColorArgb = 0xFF000000L,
                strokeWidthPx = 9f,
                shadowRadiusPx = 0f,
                shadowColorArgb = 0xFF000000L,
                backgroundAlpha = 0f,
                animation = EntryExitAnimation.ZOOM,
                maxWordsPerCue = 3
            )
            SubtitleStylePreset.GLASS_PILL -> StyleConfig(
                preset = preset,
                font = PersianFontFamily.VAZIRMATN_BOLD,
                fontSizeSp = 31f,
                textColorArgb = 0xFFFFFFFFL,
                activeWordColorArgb = 0xFF38BDF8L,
                strokeColorArgb = 0x00000000L,
                strokeWidthPx = 0f,
                shadowRadiusPx = 6f,
                backgroundColorArgb = 0x8C141824L,
                backgroundAlpha = 0.78f,
                backgroundCornerRadiusPx = 28f,
                animation = EntryExitAnimation.FADE,
                maxWordsPerCue = 5
            )
            SubtitleStylePreset.GRADIENT_FIRE -> StyleConfig(
                preset = preset,
                font = PersianFontFamily.VAZIRMATN_BLACK,
                fontSizeSp = 40f,
                textColorArgb = 0xFFFFD43BL,
                activeWordColorArgb = 0xFFFF2E7EL,
                strokeColorArgb = 0xFF14070CL,
                strokeWidthPx = 7f,
                shadowRadiusPx = 12f,
                backgroundAlpha = 0f,
                animation = EntryExitAnimation.POP_SPRING,
                maxWordsPerCue = 4
            )
            SubtitleStylePreset.UNDERLINE -> StyleConfig(
                preset = preset,
                font = PersianFontFamily.VAZIRMATN_BLACK,
                fontSizeSp = 36f,
                textColorArgb = 0xFFFFFFFFL,
                activeWordColorArgb = 0xFFFF5733L,
                strokeColorArgb = 0xFF000000L,
                strokeWidthPx = 5f,
                shadowRadiusPx = 8f,
                backgroundAlpha = 0f,
                animation = EntryExitAnimation.SLIDE_UP,
                maxWordsPerCue = 4
            )
            SubtitleStylePreset.FULL_BOX -> StyleConfig(
                preset = preset,
                font = PersianFontFamily.VAZIRMATN_BLACK,
                fontSizeSp = 33f,
                textColorArgb = 0xFF0B0D14L,
                activeWordColorArgb = 0xFFFF3B5CL,
                strokeColorArgb = 0x00000000L,
                strokeWidthPx = 0f,
                shadowRadiusPx = 0f,
                backgroundColorArgb = 0xFFFFE135L,
                backgroundAlpha = 0.96f,
                backgroundCornerRadiusPx = 16f,
                animation = EntryExitAnimation.POP_SPRING,
                maxWordsPerCue = 5
            )
            SubtitleStylePreset.NEON -> StyleConfig(
                preset = preset,
                font = PersianFontFamily.VAZIRMATN_BLACK,
                fontSizeSp = 38f,
                textColorArgb = 0xFFFFFFFFL,
                activeWordColorArgb = 0xFF7DF9FFL,
                strokeColorArgb = 0xFF00E5FFL,
                strokeWidthPx = 2f,
                shadowRadiusPx = 22f,
                neonGlowColorArgb = 0xFFFF2E93L,
                backgroundAlpha = 0f,
                animation = EntryExitAnimation.FADE,
                maxWordsPerCue = 4
            )
            SubtitleStylePreset.GLITCH_RGB -> StyleConfig(
                preset = preset,
                font = PersianFontFamily.SAHEL_BLACK,
                fontSizeSp = 40f,
                textColorArgb = 0xFFFFFFFFL,
                activeWordColorArgb = 0xFF00F0FFL,
                highlightPillColorArgb = 0xFFFF2A5FL,
                strokeColorArgb = 0xFF000000L,
                strokeWidthPx = 4f,
                shadowRadiusPx = 8f,
                backgroundAlpha = 0f,
                animation = EntryExitAnimation.ZOOM,
                maxWordsPerCue = 3
            )
            SubtitleStylePreset.CINEMATIC -> StyleConfig(
                preset = preset,
                font = PersianFontFamily.ESTEDAD_LIGHT,
                fontSizeSp = 28f,
                textColorArgb = 0xFFF8FAACL,
                activeWordColorArgb = 0xFFFFFFFFL,
                strokeColorArgb = 0x00000000L,
                strokeWidthPx = 0f,
                shadowRadiusPx = 4f,
                backgroundColorArgb = 0xAA0C0E16L,
                backgroundAlpha = 0.68f,
                backgroundCornerRadiusPx = 18f,
                animation = EntryExitAnimation.FADE,
                positionY = 0.84f,
                maxWordsPerCue = 7
            )
            SubtitleStylePreset.NEWS_BAR -> StyleConfig(
                preset = preset,
                font = PersianFontFamily.VAZIRMATN_BOLD,
                fontSizeSp = 30f,
                textColorArgb = 0xFFFFFFFFL,
                activeWordColorArgb = 0xFFFF5733L,
                strokeColorArgb = 0x00000000L,
                strokeWidthPx = 0f,
                shadowRadiusPx = 4f,
                backgroundColorArgb = 0xD90E111BL,
                backgroundAlpha = 0.90f,
                backgroundCornerRadiusPx = 10f,
                animation = EntryExitAnimation.SLIDE_UP,
                positionY = 0.84f,
                maxWordsPerCue = 6
            )
            SubtitleStylePreset.TYPEWRITER -> StyleConfig(
                preset = preset,
                font = PersianFontFamily.SHABNAM_BOLD,
                fontSizeSp = 33f,
                textColorArgb = 0xFFFFFFFFL,
                activeWordColorArgb = 0xFF38BDF8L,
                strokeColorArgb = 0xFF000000L,
                strokeWidthPx = 4f,
                shadowRadiusPx = 6f,
                backgroundColorArgb = 0x990F172AL,
                backgroundAlpha = 0.55f,
                backgroundCornerRadiusPx = 16f,
                animation = EntryExitAnimation.NONE,
                maxWordsPerCue = 6
            )
            SubtitleStylePreset.HIGHLIGHT -> StyleConfig(
                preset = preset,
                font = PersianFontFamily.VAZIRMATN_BLACK,
                fontSizeSp = 38f,
                textColorArgb = 0xFFFFFFFFL,
                activeWordColorArgb = 0xFFFFFFFFL,
                highlightPillColorArgb = 0xFFFF3B5CL,
                strokeColorArgb = 0xFF000000L,
                strokeWidthPx = 4f,
                shadowRadiusPx = 8f,
                backgroundAlpha = 0f,
                animation = EntryExitAnimation.SLIDE_UP,
                maxWordsPerCue = 4
            )
            SubtitleStylePreset.MINIMAL -> StyleConfig(
                preset = preset,
                font = PersianFontFamily.ESTEDAD_BOLD,
                fontSizeSp = 30f,
                textColorArgb = 0xFFF5F5F7L,
                activeWordColorArgb = 0xFFF5F5F7L,
                strokeColorArgb = 0x00000000L,
                strokeWidthPx = 0f,
                shadowRadiusPx = 14f,
                shadowColorArgb = 0xB3000000L,
                backgroundAlpha = 0f,
                animation = EntryExitAnimation.FADE,
                positionY = 0.80f,
                maxWordsPerCue = 6
            )
            SubtitleStylePreset.SINGLE_WORD -> StyleConfig(
                preset = preset,
                font = PersianFontFamily.LALEZAR,
                fontSizeSp = 54f,
                textColorArgb = 0xFFFFE135L,
                activeWordColorArgb = 0xFFFFE135L,
                strokeColorArgb = 0xFF000000L,
                strokeWidthPx = 10f,
                shadowRadiusPx = 14f,
                backgroundAlpha = 0f,
                animation = EntryExitAnimation.ZOOM,
                positionY = 0.70f,
                maxWordsPerCue = 1
            )
        }
    }
}

@Serializable
data class TranscriptionOptions(
    val speechLanguage: SpeechLanguage = SpeechLanguage.PERSIAN,
    val removeFillers: Boolean = true,
    val writingStyle: WritingStyle = WritingStyle.COLLOQUIAL,
    val initialPreset: SubtitleStylePreset = SubtitleStylePreset.INSTAGRAM,
    val accuracyMode: TranscriptionAccuracyMode = TranscriptionAccuracyMode.FAST,
    val enableDenoiser: Boolean = false,
    val useDtwWordSync: Boolean = false,
    val pauseSplitThresholdMs: Long = 520L
)

@Serializable
data class ProjectData(
    val id: String,
    val title: String,
    val videoUri: String,
    val durationMs: Long,
    val videoWidth: Int,
    val videoHeight: Int,
    val rawWords: List<TimedWord>,
    val cues: List<SubtitleCue>,
    val styleConfig: StyleConfig,
    val options: TranscriptionOptions,
    val aspectRatio: ExportAspectRatio = ExportAspectRatio.ORIGINAL,
    val frameFitMode: FrameFitMode = FrameFitMode.FIT,
    val videoZoom: Float = 1.0f,
    val mirrorVideoHorizontally: Boolean = false,
    val blurBgRadius: Float = 22f,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = 0L,
    val isAudioOnly: Boolean = false,
    val updatedAtEpochMs: Long
) {
    fun effectiveTrimEndMs(): Long = if (trimEndMs > trimStartMs && trimEndMs <= durationMs.coerceAtLeast(trimEndMs)) {
        trimEndMs
    } else {
        durationMs
    }

    fun isTrimmed(): Boolean {
        val end = effectiveTrimEndMs()
        return trimStartMs > 50L || (durationMs > 0L && end in 1L until (durationMs - 50L))
    }
}

@Serializable
data class UserCustomStyle(
    val id: String,
    val name: String,
    val config: StyleConfig,
    val createdAtEpochMs: Long
)
