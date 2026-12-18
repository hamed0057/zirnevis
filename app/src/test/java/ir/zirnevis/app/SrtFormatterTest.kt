package ir.zirnevis.app.domain.text

import ir.zirnevis.app.domain.model.SubtitleCue
import ir.zirnevis.app.domain.model.TimedWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SrtFormatterTest {

    @Test
    fun `formats valid SRT timestamps and full transcript`() {
        val cues = listOf(
            SubtitleCue(
                id = "c1",
                words = listOf(
                    TimedWord("w1", "بچه‌ها", 500L, 900L),
                    TimedWord("w2", "سلام", 900L, 1450L)
                ),
                startMs = 500L,
                endMs = 1450L
            ),
            SubtitleCue(
                id = "c2",
                words = listOf(TimedWord("w3", "امروز", 61_250L, 62_000L)),
                startMs = 61_250L,
                endMs = 62_000L
            )
        )

        val srt = SrtFormatter.toSrt(cues)
        assertTrue(srt.contains("00:00:00,500 --> 00:00:01,450"))
        assertTrue(srt.contains("بچه‌ها سلام"))
        assertTrue(srt.contains("00:01:01,250 --> 00:01:02,000"))

        assertEquals("بچه‌ها سلام\nامروز", SrtFormatter.toFullPlainText(cues))
    }
}
