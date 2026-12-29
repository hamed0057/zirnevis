package ir.zirnevis.app

import androidx.media3.common.C
import ir.zirnevis.app.domain.model.EntryExitAnimation
import ir.zirnevis.app.domain.model.SpeechLanguage
import ir.zirnevis.app.domain.model.StyleConfig
import ir.zirnevis.app.domain.model.SubtitleCue
import ir.zirnevis.app.domain.model.TimedWord
import ir.zirnevis.app.domain.model.TranscriptionOptions
import ir.zirnevis.app.domain.model.WhisperModelSpec
import ir.zirnevis.app.engine.audio.AudioChunkSplitter
import ir.zirnevis.app.engine.export.VfrGapFillerEffect
import ir.zirnevis.app.engine.renderer.SubtitleCanvasRenderer
import ir.zirnevis.app.engine.tinyasr.TinyAsrWordParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportSmoothnessTest {

    @Test
    fun vfrGapFiller_preservesNormal30fpsAnd60fpsFramesWithoutOverhead() {
        val frameIntervalUs = 33_333L
        val gapThresholdUs = 51_666L

        // Standard 30fps (33.3ms gap) -> 1 frame emitted, zero filler overhead
        val normal30 = VfrGapFillerEffect.buildFilledTimestamps(
            prevPtsUs = 1_000_000L,
            nextPtsUs = 1_033_333L,
            frameIntervalUs = frameIntervalUs,
            gapThresholdUs = gapThresholdUs
        )
        assertEquals(listOf(1_000_000L), normal30)

        // Standard 60fps (16.6ms gap) -> 1 frame emitted
        val normal60 = VfrGapFillerEffect.buildFilledTimestamps(
            prevPtsUs = 2_000_000L,
            nextPtsUs = 2_016_666L,
            frameIntervalUs = frameIntervalUs,
            gapThresholdUs = gapThresholdUs
        )
        assertEquals(listOf(2_000_000L), normal60)
    }

    @Test
    fun vfrGapFiller_eliminates377msScreenRecordingFreezeGapAt30fps() {
        val frameIntervalUs = 33_333L
        val gapThresholdUs = 51_666L

        // Exact real-world VFR gap observed in Android screen recording: 6.855667s -> 7.232500s (377ms)
        val prevUs = 6_855_667L
        val nextUs = 7_232_500L
        val filled = VfrGapFillerEffect.buildFilledTimestamps(
            prevPtsUs = prevUs,
            nextPtsUs = nextUs,
            frameIntervalUs = frameIntervalUs,
            gapThresholdUs = gapThresholdUs
        )

        assertTrue("Expected >=10 smooth 30fps frames across 377ms VFR gap, got ${filled.size}", filled.size >= 10)
        assertEquals(prevUs, filled.first())
        // Strictly monotonic and never collides with nextUs
        for (i in 1 until filled.size) {
            assertEquals(frameIntervalUs, filled[i] - filled[i - 1])
        }
        assertTrue("Last filler must stay strictly before nextUs", filled.last() < nextUs - 15_000L)
    }

    @Test
    fun vfrGapFiller_fillsTrailingStaticScreenRecordingFramesCleanly() {
        val trailing = VfrGapFillerEffect.buildTrailingTimestamps(
            lastPtsUs = 19_000_000L,
            expectedDurationUs = 19_460_000L,
            frameIntervalUs = 33_333L,
            gapThresholdUs = 51_666L
        )
        assertTrue("Expected smooth trailing frames, got ${trailing.size}", trailing.size >= 12)
        assertTrue(trailing.last() <= 19_460_000L)

        // When duration is unset, emits only the final frame
        val unset = VfrGapFillerEffect.buildTrailingTimestamps(
            lastPtsUs = 5_000_000L,
            expectedDurationUs = C.TIME_UNSET,
            frameIntervalUs = 33_333L,
            gapThresholdUs = 51_666L
        )
        assertEquals(listOf(5_000_000L), unset)
    }

    @Test
    fun animationAlpha_computesCleanEnvelopeForHardwareAlphaScale() {
        val cue = SubtitleCue(
            id = "c1",
            words = listOf(TimedWord(id = "w1", text = "سلام", startMs = 1000L, endMs = 2000L)),
            startMs = 1000L,
            endMs = 2000L
        )
        val cfg = StyleConfig(animation = EntryExitAnimation.POP_SPRING)

        assertEquals(0f, SubtitleCanvasRenderer.computeAnimationAlpha(500L, listOf(cue), cfg), 0.001f)
        val midEnter = SubtitleCanvasRenderer.computeAnimationAlpha(1055L, listOf(cue), cfg)
        assertTrue("Expected smooth mid-enter alpha (0.3..0.7), got $midEnter", midEnter in 0.3f..0.7f)
        assertEquals(1f, SubtitleCanvasRenderer.computeAnimationAlpha(1500L, listOf(cue), cfg), 0.001f)
        val midExit = SubtitleCanvasRenderer.computeAnimationAlpha(1965L, listOf(cue), cfg)
        assertTrue("Expected smooth mid-exit alpha (0.3..0.7), got $midExit", midExit in 0.3f..0.7f)
        assertEquals(0f, SubtitleCanvasRenderer.computeAnimationAlpha(2100L, listOf(cue), cfg), 0.001f)
    }

    @Test
    fun androidPersianModel_isBundledTinyAsrAndParsesWordsCleanly() {
        val spec = WhisperModelSpec.PERSIAN_TINYASR_V2
        assertTrue(spec.isBundledInApk)
        assertEquals("fa.tzf", spec.fileName)
        assertEquals(SpeechLanguage.PERSIAN, TranscriptionOptions().speechLanguage)

        val sampleJson = """
            [
              {"text":"مایکروسافت","start":0.16,"end":0.48},
              {"text":"سریع‌ترش","start":0.52,"end":0.94},
              {"text":"\n\n","start":0.94,"end":0.94,"join":true},
              {"text":"کرده","start":1.50,"end":1.82},
              {"text":".","start":1.82,"end":1.85,"join":true}
            ]
        """.trimIndent()
        val parsed = TinyAsrWordParser.parseWordsChunk(sampleJson)
        assertEquals(3, parsed.size)
        assertEquals("مایکروسافت", parsed[0].text)
        assertEquals(160L, parsed[0].startMs)
        assertEquals(480L, parsed[0].endMs)
        assertEquals("سریع‌ترش", parsed[1].text)
        assertEquals("کرده.", parsed[2].text)

        // Micro-gap (40ms between 480 and 520) bridges smoothly while real 560ms pause stays intact!
        val finalized = TinyAsrWordParser.finalizeMonotonicWords(parsed)
        assertEquals(520L, finalized[0].endMs)
        assertEquals(940L, finalized[1].endMs)
        assertEquals(1500L, finalized[2].startMs)
    }

    @Test
    fun audioChunkSplitter_coversFull82sFastReelWithZeroDroppedSegments() {
        val sr = 16_000
        val totalSamples = (82.48f * sr).toInt()
        // Simulate fast continuous speech with short 150ms pauses every ~11s (like the user's Instagram Reel)
        val audio = FloatArray(totalSamples) { i ->
            val sec = i / sr.toFloat()
            val nearPause = (sec % 11.2f) in 11.02f..11.18f
            if (nearPause) 0.001f else 0.22f * kotlin.math.sin(2.0 * Math.PI * 260.0 * i / sr).toFloat()
        }

        val chunks = AudioChunkSplitter.splitOnNaturalPauses(audio)
        assertTrue("Expected 6..9 chunks for 82.48s Reel, got ${chunks.size}", chunks.size in 6..9)
        assertEquals(0L, chunks.first().offsetMs)
        var prevEndMs = 0L
        for (c in chunks) {
            val durMs = (c.samples.size * 1000L) / sr
            assertTrue("Every Persian chunk must stay <= 15.2s to avoid token truncation (got ${durMs}ms)", durMs <= 15_200L)
            // Zero unaccounted multi-second gaps between adjacent chunks
            assertTrue("Unexpected gap before chunk: ${c.offsetMs - prevEndMs}ms", c.offsetMs - prevEndMs <= 400L)
            prevEndMs = c.offsetMs + durMs
        }
        assertTrue("Last chunk must reach full 82.48s end, ended at ${prevEndMs}ms", prevEndMs >= 82_000L)
    }
}
