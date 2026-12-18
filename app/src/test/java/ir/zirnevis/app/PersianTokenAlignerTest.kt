package ir.zirnevis.app.domain.text

import ir.zirnevis.app.engine.whisper.NativeSegment
import ir.zirnevis.app.engine.whisper.NativeToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PersianTokenAlignerTest {

    @Test
    fun `merges split UTF-8 Persian bytes across BPE tokens without corruption`() {
        // "بچه‌ها Reels" where UTF-8 bytes of "بچه‌ها" are split mid-character across adjacent tokens
        val fullBytes = " بچه‌ها Reels".toByteArray(Charsets.UTF_8)
        // Intentionally cut right inside a 2-byte Persian character!
        val splitPoint = 4
        val part1 = fullBytes.copyOfRange(0, splitPoint)
        val part2 = fullBytes.copyOfRange(splitPoint, fullBytes.size - 6)
        val part3 = fullBytes.copyOfRange(fullBytes.size - 6, fullBytes.size)

        val segment = NativeSegment(
            t0Ms = 1000L,
            t1Ms = 2600L,
            textBytes = fullBytes,
            noSpeechProb = 0.02f,
            tokens = arrayOf(
                NativeToken(10, part1, 1000L, 1400L, 1050L, 0.95f),
                NativeToken(11, part2, 1400L, 1800L, 1500L, 0.92f),
                NativeToken(12, part3, 1900L, 2500L, 1950L, 0.98f)
            )
        )

        val words = PersianTokenAligner.alignSegments(listOf(segment))
        assertEquals(2, words.size)
        assertEquals("بچه‌ها", words[0].text)
        assertEquals("Reels", words[1].text)
        assertTrue(words[0].startMs >= 1000L)
        assertTrue(words[1].startMs >= words[0].endMs)
        assertTrue(words[1].endMs > words[1].startMs)
    }

    @Test
    fun `enforces strictly monotonic word timings across multiple segments`() {
        val seg1 = NativeSegment(
            t0Ms = 0L,
            t1Ms = 1200L,
            textBytes = "سلام بچه‌ها".toByteArray(Charsets.UTF_8),
            noSpeechProb = 0.01f,
            tokens = emptyArray()
        )
        val seg2 = NativeSegment(
            t0Ms = 1100L, // slight overlap from Whisper
            t1Ms = 2200L,
            textBytes = "امروز عالیه".toByteArray(Charsets.UTF_8),
            noSpeechProb = 0.01f,
            tokens = emptyArray()
        )

        val words = PersianTokenAligner.alignSegments(listOf(seg1, seg2))
        assertEquals(4, words.size)
        for (i in 1 until words.size) {
            assertTrue("Word $i must start at or after previous end", words[i].startMs >= words[i - 1].endMs)
        }
    }
}
