package ir.zirnevis.app.domain.text

import ir.zirnevis.app.domain.model.SubtitleCue
import ir.zirnevis.app.domain.model.TimedWord
import ir.zirnevis.app.domain.model.WritingStyle
import java.util.UUID
import kotlin.math.min

/**
 * Offline Persian NLP engine tailored for Instagram Reels subtitles:
 * - Arabic/Persian character & ZWNJ normalization (preserving embedded English words)
 * - Colloquial Persian filler detection & removal ("امم", "اِاِ", "آآآ", etc.)
 * - Colloquial <-> Formal Persian verb & particle conversion
 * - Pause-aware automatic sentence segmentation & Reels cue chunking
 */
object PersianTextProcessor {

    private val DIACRITICS_REGEX = Regex("[\u064B-\u065F\u0670\u0640]")
    private val PUNCTUATION_STRIP_REGEX = Regex("^[.,،؛:!؟?«»\"'()\\[\\]{}…\\-]+|[.,،؛:!؟?«»\"'()\\[\\]{}…\\-]+$")
    private val SENTENCE_END_PUNCTUATION = setOf('.', '؟', '?', '!', '؛', '…')
    private val CLAUSE_PUNCTUATION = setOf('،', ',')

    private val FILLER_ROOTS = setOf(
        "ام", "امم", "اوم", "هوم", "همم", "اه", "اها", "آه", "آها",
        "اوهوم", "ع", "عه", "ا", "اا", "آ", "آآ", "اع", "اِ", "اِم",
        "اِاِ", "uh", "um", "umm", "uhh", "erm", "hmm"
    )

    // Curated high-frequency Persian colloquial -> formal dictionary
    private val COLLOQUIAL_TO_FORMAL_EXACT = mapOf(
        "یه" to "یک",
        "رو" to "را",
        "توی" to "در",
        "تو" to "در",
        "واسه" to "برای",
        "برام" to "برایم",
        "برات" to "برایت",
        "براش" to "برایش",
        "برامون" to "برایمان",
        "براتون" to "برایتان",
        "براشون" to "برایشان",
        "بهم" to "به من",
        "بهت" to "به تو",
        "بهش" to "به او",
        "بهمون" to "به ما",
        "بهتون" to "به شما",
        "بهشون" to "به آن‌ها",
        "ازم" to "از من",
        "ازت" to "از تو",
        "ازش" to "از او",
        "ازمون" to "از ما",
        "ازتون" to "از شما",
        "ازشون" to "از آن‌ها",
        "باهم" to "با هم",
        "باهات" to "با تو",
        "باهاش" to "با او",
        "باهاتون" to "با شما",
        "دیگه" to "دیگر",
        "همه‌چی" to "همه‌چیز",
        "همه چی" to "همه‌چیز",
        "هیچی" to "هیچ‌چیز",
        "اینجوری" to "این‌گونه",
        "اونجوری" to "آن‌گونه",
        "چجوری" to "چگونه",
        "چطوری" to "چگونه",
        "چطوره" to "چگونه است",
        "اون" to "آن",
        "اونا" to "آن‌ها",
        "اینا" to "این‌ها",
        "اونجا" to "آنجا",
        "خونه" to "خانه",
        "میخوام" to "می‌خواهم",
        "می‌خوام" to "می‌خواهم",
        "میخوای" to "می‌خواهی",
        "می‌خوای" to "می‌خواهی",
        "میخواد" to "می‌خواهد",
        "می‌خواد" to "می‌خواهد",
        "میخوایم" to "می‌خواهیم",
        "می‌خوایم" to "می‌خواهیم",
        "میخواین" to "می‌خواهید",
        "می‌خواین" to "می‌خواهید",
        "میخوان" to "می‌خواهند",
        "می‌خوان" to "می‌خواهند",
        "نمیخوام" to "نمی‌خواهم",
        "نمی‌خوام" to "نمی‌خواهم",
        "میشه" to "می‌شود",
        "می‌شه" to "می‌شود",
        "نمیشه" to "نمی‌شود",
        "نمی‌شه" to "نمی‌شود",
        "میتونم" to "می‌توانم",
        "می‌تونم" to "می‌توانم",
        "میتونی" to "می‌توانی",
        "می‌تونی" to "می‌توانی",
        "میتونه" to "می‌تواند",
        "می‌تونه" to "می‌تواند",
        "میتونیم" to "می‌توانیم",
        "می‌تونیم" to "می‌توانیم",
        "میتونید" to "می‌توانید",
        "می‌تونید" to "می‌توانید",
        "میتونین" to "می‌توانید",
        "می‌تونین" to "می‌توانید",
        "میتونن" to "می‌توانند",
        "می‌تونن" to "می‌توانند",
        "نمیتونم" to "نمی‌توانم",
        "نمی‌تونم" to "نمی‌توانم",
        "میگم" to "می‌گویم",
        "می‌گم" to "می‌گویم",
        "میگی" to "می‌گویی",
        "می‌گی" to "می‌گویی",
        "میگه" to "می‌گوید",
        "می‌گه" to "می‌گوید",
        "میگیم" to "می‌گوییم",
        "می‌گیم" to "می‌گوییم",
        "میگن" to "می‌گویند",
        "می‌گن" to "می‌گویند",
        "میام" to "می‌آیم",
        "می‌آم" to "می‌آیم",
        "میاد" to "می‌آید",
        "می‌یاد" to "می‌آید",
        "میرم" to "می‌روم",
        "می‌رم" to "می‌روم",
        "میره" to "می‌رود",
        "می‌ره" to "می‌رود",
        "میریم" to "می‌رویم",
        "می‌ریم" to "می‌رویم",
        "میدونم" to "می‌دانم",
        "می‌دونم" to "می‌دانم",
        "میدونی" to "می‌دانی",
        "می‌دونی" to "می‌دانی",
        "میدونه" to "می‌داند",
        "می‌دونه" to "می‌داند",
        "میدونیم" to "می‌دانیم",
        "می‌دونیم" to "می‌دانیم",
        "نمیدونم" to "نمی‌دانم",
        "نمی‌دونم" to "نمی‌دانم",
        "میکنم" to "می‌کنم",
        "میکنی" to "می‌کنی",
        "میکنه" to "می‌کند",
        "می‌کنه" to "می‌کند",
        "میکنیم" to "می‌کنیم",
        "میکنید" to "می‌کنید",
        "میکنن" to "می‌کنند",
        "می‌کنن" to "می‌کنند",
        "میده" to "می‌دهد",
        "می‌ده" to "می‌دهد",
        "میدم" to "می‌دهم",
        "می‌دم" to "می‌دهم",
        "بدم" to "بدهم",
        "بدی" to "بدهی",
        "بده" to "بدهد",
        "بدیم" to "بدهیم",
        "بدین" to "بدهید",
        "ببینین" to "ببینید",
        "برین" to "بروید",
        "بگین" to "بگویید",
        "بکنین" to "بکنید",
        "نشون" to "نشان",
        "تموم" to "تمام",
        "آره" to "بله",
        "اره" to "بله",
        "نه" to "خیر",
        "هستش" to "است",
        "نیستش" to "نیست",
        "داره" to "دارد",
        "نداره" to "ندارد",
        "باشه" to "باشد",
        "نباشه" to "نباشد",
        "کنه" to "کند",
        "بشه" to "بشود",
        "شده" to "شده است",
        "اومده" to "آمده است",
        "اومدم" to "آمدم",
        "اومد" to "آمد",
        "گفتم" to "گفتم",
        "میبینی" to "می‌بینی",
        "میبینه" to "می‌بیند",
        "می‌بینین" to "می‌بینید",
        "میبینین" to "می‌بینید"
    )

    private val MI_PREFIX_VERBS = Regex("^(ن?می)(خوا|تو|گو|رو|کن|دون|دان|بین|شنو|گیر|ساز|بر|خر|فروش|زن|خور|نویس|خون|یار|ار|ده|آ)")

    /**
     * Standardizes Arabic variants (ي/ك/ة) into Persian Unicode while keeping English letters intact.
     */
    fun normalizePersianCharacters(input: String): String {
        if (input.isEmpty()) return input
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                '\u064A', '\u0649', '\u06CC' -> sb.append('ی')
                '\u0643', '\u06A9' -> sb.append('ک')
                '\u06C0' -> sb.append("ه\u200Cی")
                '\u0640' -> Unit // strip Arabic tatweel
                '\u200E', '\u200F' -> Unit // strip stray direction marks
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    /**
     * Detects Persian & English conversational hesitation fillers such as "امم", "اِاِ", "آآآ".
     */
    fun isFillerWord(word: String): Boolean {
        val stripped = stripPunctuationAndDiacritics(normalizePersianCharacters(word)).lowercase()
        if (stripped.isEmpty()) return false
        if (stripped in FILLER_ROOTS) return true

        // Collapse elongated repeated characters: "اممممم" -> "ام", "آآآآ" -> "آ", "اِاِاِ" -> "ا"
        val collapsed = buildString {
            var prev: Char? = null
            for (c in stripped) {
                if (c != prev) {
                    append(c)
                    prev = c
                }
            }
        }
        if (collapsed in FILLER_ROOTS && stripped.length >= 2) {
            return true
        }
        return false
    }

    /**
     * Applies filler filtering and colloquial/formal normalization to a list of TimedWords.
     */
    fun processWords(
        words: List<TimedWord>,
        removeFillers: Boolean,
        writingStyle: WritingStyle
    ): List<TimedWord> {
        val output = mutableListOf<TimedWord>()
        for (word in words) {
            val normalized = normalizePersianCharacters(word.text).trim()
            if (normalized.isEmpty()) continue

            // Attach stray standalone Persian punctuation (e.g. "،", "؟", ".") cleanly onto the previous word
            if (normalized.all { isPunctuation(it) }) {
                if (output.isNotEmpty()) {
                    val prev = output.last()
                    output[output.lastIndex] = prev.copy(
                        text = prev.text + normalized,
                        endMs = maxOf(prev.endMs, word.endMs)
                    )
                }
                continue
            }

            val filler = word.isFiller || isFillerWord(normalized)
            if (removeFillers && filler) continue

            val styledText = applyWritingStyleToWord(normalized, writingStyle)
            output.add(word.copy(text = styledText, isFiller = filler))
        }
        return output
    }

    /**
     * Converts a single word according to the selected Persian writing style, preserving surrounding punctuation.
     */
    fun applyWritingStyleToWord(word: String, writingStyle: WritingStyle): String {
        val normalized = normalizePersianCharacters(word)
        if (writingStyle == WritingStyle.COLLOQUIAL) {
            // Keep natural colloquial Reels feel, only fix clean ZWNJ on ها suffix when attached clearly
            return fixBasicHalfSpace(normalized)
        }

        // Preserve leading/trailing punctuation
        val leadingPunct = normalized.takeWhile { isPunctuation(it) }
        val withoutLeading = normalized.drop(leadingPunct.length)
        val trailingPunct = withoutLeading.takeLastWhile { isPunctuation(it) }
        val core = withoutLeading.dropLast(trailingPunct.length)
        if (core.isEmpty()) return normalized

        // Don't touch English words embedded inside Persian speech
        if (core.any { it in 'a'..'z' || it in 'A'..'Z' }) {
            return normalized
        }

        val coreNoDiacritics = DIACRITICS_REGEX.replace(core, "")
        val mapped = COLLOQUIAL_TO_FORMAL_EXACT[coreNoDiacritics]
            ?: applyFormalRules(coreNoDiacritics)

        return "$leadingPunct$mapped$trailingPunct"
    }

    private fun fixBasicHalfSpace(word: String): String {
        // Ensure clean Persian half-space after می/نمی for obvious cases without mangling nouns like "میز" or "میدان"
        return MI_PREFIX_VERBS.replace(word) { match ->
            "${match.groupValues[1]}\u200C${match.groupValues[2]}"
        }
    }

    private fun applyFormalRules(word: String): String {
        var result = fixBasicHalfSpace(word)
        // Common colloquial plural/possessive suffix normalization: "مون" -> "مان", "تون" -> "تان", "شون" -> "شان"
        if (result.length > 4) {
            result = when {
                result.endsWith("مون") && !result.endsWith("آزمون") && !result.endsWith("پیمون") ->
                    result.dropLast(3) + "مان"
                result.endsWith("تون") && !result.endsWith("ستون") && !result.endsWith("کارتون") ->
                    result.dropLast(3) + "تان"
                result.endsWith("شون") ->
                    result.dropLast(3) + "شان"
                else -> result
            }
        }
        return result
    }

    /**
     * Builds pause-aware, sentence-aware SubtitleCues chunked cleanly for the active style's
     * maxWordsPerCue (e.g. 1 word for Single-Word, 2-3 for Instagram Reels, 5-7 for Classic/Cinematic).
     */
    fun buildCues(
        words: List<TimedWord>,
        maxWordsPerCue: Int,
        pauseSplitThresholdMs: Long = 520L
    ): List<SubtitleCue> {
        if (words.isEmpty()) return emptyList()
        val safeMax = maxWordsPerCue.coerceIn(1, 12)

        // Step 1: Split into natural phrases by pauses and sentence punctuation
        val phrases = mutableListOf<List<TimedWord>>()
        var currentPhrase = mutableListOf<TimedWord>()

        for ((index, word) in words.withIndex()) {
            if (currentPhrase.isNotEmpty()) {
                val prev = currentPhrase.last()
                val gapMs = word.startMs - prev.endMs
                val prevEndsSentence = prev.text.lastOrNull() in SENTENCE_END_PUNCTUATION
                val prevEndsClause = prev.text.lastOrNull() in CLAUSE_PUNCTUATION && currentPhrase.size >= safeMax
                if (gapMs >= pauseSplitThresholdMs || prevEndsSentence || prevEndsClause) {
                    phrases.add(currentPhrase)
                    currentPhrase = mutableListOf()
                }
            }
            currentPhrase.add(word)
            if (index == words.lastIndex && currentPhrase.isNotEmpty()) {
                phrases.add(currentPhrase)
            }
        }

        // Step 2: Chunk each phrase cleanly to <= safeMax words, avoiding awkward 1-word orphan tails when safeMax >= 3
        val cues = mutableListOf<SubtitleCue>()
        for (phrase in phrases) {
            if (safeMax == 1) {
                for (w in phrase) {
                    cues.add(
                        SubtitleCue(
                            id = UUID.randomUUID().toString(),
                            words = listOf(w),
                            startMs = w.startMs,
                            endMs = w.endMs
                        )
                    )
                }
                continue
            }

            var cursor = 0
            while (cursor < phrase.size) {
                val remaining = phrase.size - cursor
                val chunkSize = when {
                    remaining <= safeMax -> remaining
                    // If taking safeMax would leave a lone 1-word orphan and safeMax >= 3, balance it (e.g. 4 -> 2+2)
                    remaining == safeMax + 1 && safeMax >= 3 -> (remaining + 1) / 2
                    else -> safeMax
                }
                val slice = phrase.subList(cursor, min(phrase.size, cursor + chunkSize))
                cues.add(
                    SubtitleCue(
                        id = UUID.randomUUID().toString(),
                        words = slice.toList(),
                        startMs = slice.first().startMs,
                        endMs = slice.last().endMs
                    )
                )
                cursor += chunkSize
            }
        }

        return cues
    }

    private fun stripPunctuationAndDiacritics(input: String): String {
        val noDiacritics = DIACRITICS_REGEX.replace(input, "")
        return PUNCTUATION_STRIP_REGEX.replace(noDiacritics, "")
    }

    private fun isPunctuation(ch: Char): Boolean {
        return ch in ".,،؛:!؟?«»\"'()[]{}…-"
    }
}
