package ir.zirnevis.app.domain.text

import ir.zirnevis.app.domain.model.TimedWord
import ir.zirnevis.app.domain.model.WritingStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PersianTextProcessorTest {

    @Test
    fun `detects and removes Persian hesitation fillers`() {
        assertTrue(PersianTextProcessor.isFillerWord("اِمم"))
        assertTrue(PersianTextProcessor.isFillerWord("امممم"))
        assertTrue(PersianTextProcessor.isFillerWord("اِاِ"))
        assertTrue(PersianTextProcessor.isFillerWord("آآآ"))
        assertFalse(PersianTextProcessor.isFillerWord("امروز"))
        assertFalse(PersianTextProcessor.isFillerWord("بچه‌ها"))

        val input = listOf(
            TimedWord("1", "اممم", 0L, 200L),
            TimedWord("2", "بچه‌ها", 250L, 600L),
            TimedWord("3", "اِاِ", 620L, 800L),
            TimedWord("4", "سلام", 850L, 1200L)
        )

        val filtered = PersianTextProcessor.processWords(
            words = input,
            removeFillers = true,
            writingStyle = WritingStyle.COLLOQUIAL
        )
        assertEquals(listOf("بچه‌ها", "سلام"), filtered.map { it.text })
    }

    @Test
    fun `converts colloquial reels Persian sentence to formal while keeping English intact`() {
        val sample = listOf(
            "بچه‌ها", "امروز", "میخوام", "یه", "چیز", "خیلی", "جالب", "توی", "Instagram", "بهتون", "نشون", "بدم"
        ).mapIndexed { i, w -> TimedWord("$i", w, i * 300L, (i + 1) * 300L) }

        val formal = PersianTextProcessor.processWords(
            words = sample,
            removeFillers = true,
            writingStyle = WritingStyle.FORMAL
        ).map { it.text }

        assertEquals(
            listOf("بچه‌ها", "امروز", "می‌خواهم", "یک", "چیز", "خیلی", "جالب", "در", "Instagram", "به شما", "نشان", "بدهم"),
            formal
        )
    }

    @Test
    fun `chunks cues cleanly by pause and maxWordsPerCue for Instagram and Single-Word styles`() {
        val words = listOf(
            TimedWord("1", "بچه‌ها", 0L, 300L),
            TimedWord("2", "امروز", 310L, 600L),
            TimedWord("3", "میخوام", 610L, 900L),
            TimedWord("4", "یه", 910L, 1100L),
            // 700ms pause here!
            TimedWord("5", "ریلز", 1800L, 2100L),
            TimedWord("6", "بسازم", 2110L, 2500L)
        )

        val instagramCues = PersianTextProcessor.buildCues(words, maxWordsPerCue = 3, pauseSplitThresholdMs = 520L)
        // First phrase has 4 words with max 3 -> balanced into 2 + 2 (no 1-word orphan!), second phrase -> 2 words
        assertEquals(3, instagramCues.size)
        assertEquals("بچه‌ها امروز", instagramCues[0].fullText)
        assertEquals("میخوام یه", instagramCues[1].fullText)
        assertEquals("ریلز بسازم", instagramCues[2].fullText)

        val singleWordCues = PersianTextProcessor.buildCues(words, maxWordsPerCue = 1)
        assertEquals(6, singleWordCues.size)
        assertEquals("ریلز", singleWordCues[4].fullText)
    }

    @Test
    fun `normalizes Arabic yeh and kaf to Persian Unicode`() {
        assertEquals("خیلی کتاب عالی", PersianTextProcessor.normalizePersianCharacters("خيلي كتاب عالي"))
    }
}
