package ir.zirnevis.app.domain.text

/**
 * 100% offline Persian & English keyword-to-emoji matcher for viral Reels subtitles.
 */
object PersianEmojiEngine {

    private val KEYWORD_TO_EMOJI = listOf(
        listOf("پول", "درآمد", "دلار", "تومان", "سود", "ثروت", "فروش", "میلیون", "میلیارد", "money") to "💰",
        listOf("آتیش", "آتش", "خفن", "بمب", "عالی", "فوق‌العاده", "فوقالعاده", "وایرال", "ترکوند", "fire") to "🔥",
        listOf("عشق", "عاشق", "قلب", "دوستت", "محبت", "زیبا", "قشنگ", "love") to "❤️",
        listOf("خنده", "خنده‌دار", "شوخی", "باحال", "لبخند", "بامزه") to "😂",
        listOf("هشدار", "خطر", "مراقب", "اشتباه", "نکن", "ممنوع", "مهم", "نکته", "توجه") to "⚠️",
        listOf("سریع", "زمان", "ثانیه", "دقیقه", "فوری", "عجله", "وقت") to "⏱️",
        listOf("سوال", "سؤال", "چرا", "چطور", "چجوری", "میدونی", "می‌دونی", "میدونستی") to "🤔",
        listOf("برنده", "موفق", "موفقیت", "قهرمان", "بهترین", "اول", "رتبه") to "🏆",
        listOf("ریلز", "اینستاگرام", "ویدیو", "فیلم", "دوربین", "تیک‌تاک", "یوتیوب", "reels", "instagram") to "🎬",
        listOf("گوشی", "موبایل", "آیفون", "اندروید", "اپلیکیشن", "برنامه", "اپ") to "📱",
        listOf("ایده", "هوش", "مغز", "ترفند", "راز", "هک", "تکنیک", "جالب") to "💡",
        listOf("رایگان", "مجانی", "هدیه", "تخفیف", "جایزه", "کادو", "free") to "🎁",
        listOf("رشد", "صعود", "افزایش", "بیشتر", "پرفروش", "بورس", "ترید", "ارز") to "📈",
        listOf("ورزش", "باشگاه", "قوی", "قدرت", "بدن", "انرژی", "تلاش") to "💪",
        listOf("موسیقی", "آهنگ", "موزیک", "صدا", "پادکست", "music") to "🎵",
        listOf("غذا", "خوشمزه", "آشپزی", "قهوه", "چای", "رستوران") to "😋",
        listOf("سفر", "مسافرت", "پرواز", "هواپیما", "خارج", "تعطیلات") to "✈️",
        listOf("سلام", "بچه‌ها", "دوستان", "رفقا", "خوش") to "👋",
        listOf("آموزش", "یاد", "درس", "کتاب", "دانش", "دوره") to "🎓",
        listOf("هوش‌مصنوعی", "مصنوعی", "ربات", "chatgpt", "ai", "gemini") to "🤖",
        listOf("تایید", "تأیید", "درست", "آماده", "انجام", "اوکی", "حتماً") to "✅",
        listOf("قلب", "ستاره", "درخشان", "جدید", "جادویی", "شگفت") to "✨"
    )

    fun emojiForWord(word: String): String? {
        val clean = PersianTextProcessor.normalizePersianCharacters(word)
            .lowercase()
            .replace(Regex("[.,،؛:!؟?«»\"'()\\[\\]{}…\\-]"), "")
            .trim()
        if (clean.length < 2) return null

        for ((keywords, emoji) in KEYWORD_TO_EMOJI) {
            if (keywords.any { clean == it || (clean.length >= 4 && it.length >= 4 && clean.startsWith(it)) }) {
                return emoji
            }
        }
        return null
    }

    fun emojiForCueWords(words: List<String>): String? {
        for (w in words) {
            emojiForWord(w)?.let { return it }
        }
        return null
    }
}
