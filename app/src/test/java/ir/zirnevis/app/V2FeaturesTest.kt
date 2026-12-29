package ir.zirnevis.app.domain.text

import ir.zirnevis.app.domain.model.ExportAspectRatio
import ir.zirnevis.app.domain.model.ExportMode
import ir.zirnevis.app.domain.model.ExportQuality
import ir.zirnevis.app.domain.model.PersianFontFamily
import ir.zirnevis.app.domain.model.ProjectData
import ir.zirnevis.app.domain.model.SpeechLanguage
import ir.zirnevis.app.domain.model.StyleConfig
import ir.zirnevis.app.domain.model.SubtitleCue
import ir.zirnevis.app.domain.model.SubtitleStylePreset
import ir.zirnevis.app.domain.model.TimedWord
import ir.zirnevis.app.domain.model.TranscriptionAccuracyMode
import ir.zirnevis.app.domain.model.TranscriptionOptions
import ir.zirnevis.app.domain.model.WhisperModelSpec
import ir.zirnevis.app.engine.audio.AudioChunkSplitter
import ir.zirnevis.app.engine.audio.AudioEnergySyncRefiner
import ir.zirnevis.app.engine.audio.AudioWaveformExtractor
import ir.zirnevis.app.engine.audio.SpeechDenoiser
import ir.zirnevis.app.engine.audio.VideoAudioExtractor
import ir.zirnevis.app.engine.export.VideoExporter
import ir.zirnevis.app.engine.renderer.SubtitleCanvasRenderer
import ir.zirnevis.app.engine.whisper.ModelLocationSource
import ir.zirnevis.app.engine.whisper.NativeSegment
import ir.zirnevis.app.engine.whisper.NativeToken
import ir.zirnevis.app.ui.editor.EditorViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.sin

class V2FeaturesTest {

    @Test
    fun `only bundled TinyASR Persian v2 model is configured and assets exist`() {
        assertEquals(1, WhisperModelSpec.ALL_MODELS.size)
        val spec = WhisperModelSpec.ALL_MODELS.first()
        assertTrue("Expected bundled APK model", spec.isBundledInApk)
        assertTrue("Expected ~36 MB compact Persian model, got ${spec.sizeMb} MB", spec.sizeMb in 30..45)

        val modelsDir = listOf(
            File("src/main/assets/models"),
            File("app/src/main/assets/models")
        ).firstOrNull { it.isDirectory }
        assertNotNull("Bundled models asset directory must exist", modelsDir)
        assertTrue("Missing fa.tzf.gz asset", File(modelsDir!!, "fa.tzf.gz").length() > 25_000_000L)
        assertTrue("Missing silero_vad.onnx.gz asset", File(modelsDir, "silero_vad.onnx.gz").length() > 500_000L)
    }

    @Test
    fun `preserves exact pre-edited video framing when ORIGINAL is selected`() {
        val (w, h) = VideoExporter.computeOutputDimensions(
            srcWidth = 1080,
            srcHeight = 1350,
            aspectRatio = ExportAspectRatio.ORIGINAL,
            quality = ExportQuality.ORIGINAL
        )
        assertEquals(1080, w)
        assertEquals(1350, h)
    }

    @Test
    fun `computes all 8 standard platform aspect ratios and caps 4K overlay memory safely`() {
        assertEquals(1080 to 1920, VideoExporter.computeOutputDimensions(1920, 1080, ExportAspectRatio.REELS_9_16, ExportQuality.FULL_HD_1080P))
        assertEquals(1080 to 1350, VideoExporter.computeOutputDimensions(1920, 1080, ExportAspectRatio.POST_4_5, ExportQuality.FULL_HD_1080P))
        assertEquals(1080 to 1440, VideoExporter.computeOutputDimensions(1920, 1080, ExportAspectRatio.PORTRAIT_3_4, ExportQuality.FULL_HD_1080P))
        assertEquals(1080 to 1080, VideoExporter.computeOutputDimensions(1920, 1080, ExportAspectRatio.SQUARE_1_1, ExportQuality.FULL_HD_1080P))
        assertEquals(1440 to 1080, VideoExporter.computeOutputDimensions(1080, 1920, ExportAspectRatio.CLASSIC_4_3, ExportQuality.FULL_HD_1080P))
        assertEquals(1920 to 1080, VideoExporter.computeOutputDimensions(1080, 1920, ExportAspectRatio.YOUTUBE_16_9, ExportQuality.FULL_HD_1080P))
        assertEquals(2520 to 1080, VideoExporter.computeOutputDimensions(1080, 1920, ExportAspectRatio.CINEMA_21_9, ExportQuality.FULL_HD_1080P))
        assertEquals(720 to 1280, VideoExporter.computeOutputDimensions(1080, 1920, ExportAspectRatio.REELS_9_16, ExportQuality.HD_720P))
        assertEquals(8, ExportAspectRatio.entries.size)

        // Safe overlay cap: 4K (2160x3840) caps to 1080x1920 to cut GPU/RAM by 4x; 1080p stays unchanged
        assertEquals(1080 to 1920, VideoExporter.computeSafeOverlayDimensions(2160, 3840))
        assertEquals(1920 to 1080, VideoExporter.computeSafeOverlayDimensions(3840, 2160))
        assertEquals(1080 to 1920, VideoExporter.computeSafeOverlayDimensions(1080, 1920))
    }

    @Test
    fun `boosts quiet speech audio without clipping and denoiser runs cleanly without NaN`() {
        val quietWithDc = FloatArray(4096) { i ->
            0.20f + 0.02f * sin(2.0 * Math.PI * 440.0 * i / 16000.0).toFloat()
        }
        val enhanced = VideoAudioExtractor.enhanceSpeechForAsr(quietWithDc)
        val maxAbs = enhanced.maxOf { abs(it) }
        assertTrue("Enhanced quiet speech should be boosted clearly", maxAbs > 0.08f)
        assertTrue("Enhanced audio must never clip beyond 1.0", maxAbs <= 1.0f)

        val denoised = SpeechDenoiser.denoise16kMono(enhanced)
        assertEquals(enhanced.size, denoised.size)
        assertTrue("Denoiser must not output NaN/Inf", denoised.all { it.isFinite() && abs(it) <= 1.0f })
    }

    @Test
    fun `distributes collapsed identical token timestamps smoothly across Persian words`() {
        val text = "بچه‌ها امروز خیلی خوبه"
        val seg = NativeSegment(
            t0Ms = 1000L,
            t1Ms = 3000L,
            textBytes = text.toByteArray(Charsets.UTF_8),
            noSpeechProb = 0.01f,
            tokens = arrayOf(
                NativeToken(1, "بچه‌ها ".toByteArray(), 1000L, 1000L, -1L, 0.9f),
                NativeToken(2, "امروز ".toByteArray(), 1000L, 1000L, -1L, 0.9f),
                NativeToken(3, "خیلی ".toByteArray(), 1000L, 1000L, -1L, 0.9f),
                NativeToken(4, "خوبه".toByteArray(), 1000L, 1000L, -1L, 0.9f)
            )
        )
        val words = PersianTokenAligner.alignSegments(listOf(seg))
        assertEquals(4, words.size)
        assertTrue(words[1].startMs > words[0].startMs + 100L)
        assertTrue(words[2].startMs > words[1].startMs + 100L)
        assertTrue(words[3].startMs > words[2].startMs + 100L)
    }

    @Test
    fun `matches Persian keywords to emojis and formats bilingual SRT and WebVTT`() {
        assertEquals("💰", PersianEmojiEngine.emojiForWord("پول"))
        assertEquals("🔥", PersianEmojiEngine.emojiForWord("خفن!"))
        assertNotNull(PersianEmojiEngine.emojiForWord("اینستاگرام"))

        val bilingualCue = SubtitleCue(
            id = "b1",
            words = listOf(TimedWord("w1", "سلام بچه‌ها", 0L, 1500L)),
            startMs = 0L,
            endMs = 1500L,
            secondaryText = "Hello everyone"
        )
        val srt = SrtFormatter.toSrt(listOf(bilingualCue))
        assertTrue(srt.contains("سلام بچه‌ها\nHello everyone"))

        val vtt = SrtFormatter.toWebVtt(listOf(bilingualCue))
        assertTrue(vtt.startsWith("WEBVTT"))
        assertTrue(vtt.contains("Hello everyone"))
    }

    @Test
    fun `supports all 18 viral subtitle styles with valid default configs`() {
        assertEquals(18, SubtitleStylePreset.entries.size)
        for (preset in SubtitleStylePreset.entries) {
            val cfg = StyleConfig.defaultFor(preset)
            assertEquals(preset, cfg.preset)
            assertTrue(cfg.fontSizeSp >= 20f)
        }
    }

    @Test
    fun `bundles all 19 open-source Persian fonts and uses fast safe defaults`() {
        assertEquals(19, PersianFontFamily.entries.size)
        val fontsDir = listOf(
            File("src/main/assets/fonts"),
            File("app/src/main/assets/fonts")
        ).firstOrNull { it.isDirectory }
        assertNotNull("Bundled Persian fonts directory should exist", fontsDir)
        for (font in PersianFontFamily.entries) {
            val f = File(fontsDir!!, font.assetFileName)
            assertTrue("Missing font asset: ${font.assetFileName}", f.isFile && f.length() > 8_000L)
        }

        val defaults = TranscriptionOptions()
        assertEquals(TranscriptionAccuracyMode.FAST, defaults.accuracyMode)
        assertFalse("Denoiser must default to false so clean speech is never clipped", defaults.enableDenoiser)
    }

    @Test
    fun `splits 2-minute audio along natural pauses into Persian-safe chunks without token overflow`() {
        val sr = 16_000
        val totalSamples = 120 * sr // 2 minutes
        val samples = FloatArray(totalSamples) { i ->
            val sec = i / sr.toFloat()
            // Insert clear 0.4s inter-sentence pauses every 12 seconds
            val mod12 = sec % 12f
            val inPause = (sec > 10f && (mod12 < 0.2f || mod12 > 11.8f))
            if (inPause) 0f else 0.25f * sin(2.0 * Math.PI * 300.0 * i / sr).toFloat()
        }

        val chunks = AudioChunkSplitter.splitOnNaturalPauses(samples)
        assertTrue("Expected 8..12 Persian-safe chunks for 2-minute video, got ${chunks.size}", chunks.size in 8..12)
        assertEquals(0L, chunks.first().offsetMs)

        // Every chunk must stay <= 15s (preventing Persian BPE truncation), match startSample, and cover full timeline
        for (idx in chunks.indices) {
            val durMs = (chunks[idx].samples.size * 1000L) / sr
            assertTrue("Chunk $idx exceeded 15.2s safe Persian limit: ${durMs}ms", durMs <= 15_200L)
            assertEquals((chunks[idx].startSample * 1000L) / sr, chunks[idx].offsetMs)
            if (idx > 0) {
                assertTrue(chunks[idx].offsetMs > chunks[idx - 1].offsetMs + 8_000L)
            }
        }
        // Final chunk must reach the end of the 2-minute video (zero trailing drop!)
        val lastEndMs = chunks.last().offsetMs + (chunks.last().samples.size * 1000L) / sr
        assertTrue("Final chunk must cover full audio duration, ended at ${lastEndMs}ms", lastEndMs >= 119_500L)
    }

    @Test
    fun `refines phrase timing onto actual spoken waveform and preserves continuous speech`() {
        val sr = 16_000
        // 3 seconds total: 0.0s..0.50s silence, 0.50s..1.80s speech, 1.80s..3.00s silence
        val audio = FloatArray(3 * sr) { i ->
            val ms = (i * 1000L) / sr
            if (ms in 500L..1800L) {
                0.35f * sin(2.0 * Math.PI * 320.0 * i / sr).toFloat()
            } else {
                0.0005f
            }
        }
        // Whisper predicted loose boundaries [100ms..2300ms] with 400ms leading & 500ms trailing overhang
        val looseWords = listOf(
            TimedWord("w1", "سلام", 100L, 1200L),
            TimedWord("w2", "بچه‌ها", 1200L, 2300L)
        )

        val refined = AudioEnergySyncRefiner.refineWordTimings(looseWords, audio)
        assertEquals(2, refined.size)
        // Start should snap near 470ms (500ms onset minus 30ms plosive lead-in), far closer than 100ms!
        assertTrue("Expected start near 470ms, got ${refined.first().startMs}", refined.first().startMs in 420L..540L)
        // End should snap near 1840ms (1800ms offset + 40ms tail), far closer than 2300ms!
        assertTrue("Expected end near 1840ms, got ${refined.last().endMs}", refined.last().endMs in 1760L..1920L)

        // Continuous non-stop tone (no silence frames): denoiser must NOT subtract the speech itself
        val continuousSpeech = FloatArray(sr) { i ->
            0.30f * sin(2.0 * Math.PI * 350.0 * i / sr).toFloat()
        }
        val denoisedContinuous = SpeechDenoiser.denoise16kMono(continuousSpeech)
        assertTrue(
            "Denoiser must preserve continuous speech when no genuine silence exists",
            continuousSpeech.contentEquals(denoisedContinuous)
        )
    }

    @Test
    fun `rebuilds cue words cleanly on direct on-video full text edit`() {
        val original = SubtitleCue(
            id = "c1",
            words = listOf(
                TimedWord("w1", "امروز", 40_000L, 40_400L),
                TimedWord("w2", "ده", 40_400L, 40_800L, emphasisColorArgb = 0xFFFF3B5CL, emphasisScale = 1.25f),
                TimedWord("w3", "ترفند", 40_800L, 41_200L),
                TimedWord("w4", "ببین،", 41_200L, 41_600L)
            ),
            startMs = 40_000L,
            endMs = 41_600L
        )

        // Same word count preserves exact per-word timings & emphasis styling
        val sameCount = EditorViewModel.rebuildCueWordsFromText(original, "امروز سه ترفند ببین")
        assertNotNull(sameCount)
        assertEquals(4, sameCount!!.words.size)
        assertEquals("سه", sameCount.words[1].text)
        assertEquals(40_400L, sameCount.words[1].startMs)
        assertEquals(40_800L, sameCount.words[1].endMs)
        assertEquals(0xFFFF3B5CL, sameCount.words[1].emphasisColorArgb)
        assertEquals(1.25f, sameCount.words[1].emphasisScale, 0.001f)

        // Different word count redistributes cue span smoothly and preserves total bounds
        val addedWord = EditorViewModel.rebuildCueWordsFromText(original, "سلام امروز سه ترفند ببین")
        assertNotNull(addedWord)
        assertEquals(5, addedWord!!.words.size)
        assertEquals(40_000L, addedWord.startMs)
        assertEquals(41_600L, addedWord.endMs)
        for (i in 1 until addedWord.words.size) {
            assertTrue(addedWord.words[i].startMs >= addedWord.words[i - 1].endMs)
        }

        // Empty text returns null so cue is deleted cleanly
        assertNull(EditorViewModel.rebuildCueWordsFromText(original, "   "))
    }

    @Test
    fun `finds active overlapping cue and nearest paused cue accurately`() {
        val cues = listOf(
            SubtitleCue("c1", listOf(TimedWord("w1", "اول", 1000L, 3000L)), 1000L, 3000L),
            SubtitleCue("c2", listOf(TimedWord("w2", "دوم", 2500L, 5000L)), 2500L, 5000L),
            SubtitleCue("c3", listOf(TimedWord("w3", "سوم", 8000L, 10000L)), 8000L, 10000L)
        )
        // Inside overlap [2500..3000] returns the newer cue cleanly
        assertEquals("c2", SubtitleCanvasRenderer.findActiveCue(cues, 2800L)?.id)
        // Inside silence gap [5000..8000], findNearestCue picks the closest cue (NOT cue #0!)
        assertEquals("c2", SubtitleCanvasRenderer.findNearestCue(cues, 5500L)?.id)
        assertEquals("c3", SubtitleCanvasRenderer.findNearestCue(cues, 7400L)?.id)
    }

    @Test
    fun `parses SRT and WebVTT including bilingual lines and synthesizes word timings`() {
        val sampleSrt = """
            1
            00:00:01,500 --> 00:00:04,000
            سلام بچه‌ها امروز عالیه
            Hello everyone today is great

            2
            00:00:05,000 --> 00:00:07,200
            <i>تست خط دوم</i>
        """.trimIndent()

        val cues = SrtParser.parse(sampleSrt)
        assertEquals(2, cues.size)
        assertEquals(1500L, cues[0].startMs)
        assertEquals(4000L, cues[0].endMs)
        assertEquals(4, cues[0].words.size)
        assertEquals("Hello everyone today is great", cues[0].secondaryText)
        assertEquals("تست خط دوم", cues[1].fullText)

        val sampleVtt = "WEBVTT\n\n00:02.100 --> 00:04.500\nReady to go"
        val vttCues = SrtParser.parse(sampleVtt)
        assertEquals(1, vttCues.size)
        assertEquals(2100L, vttCues[0].startMs)
        assertEquals(4500L, vttCues[0].endMs)
    }

    @Test
    fun `clips and shifts subtitle timings accurately when video is trimmed`() {
        val project = ProjectData(
            id = "p1",
            title = "Trim Test",
            videoUri = "content://test",
            durationMs = 20_000L,
            videoWidth = 1080,
            videoHeight = 1920,
            rawWords = emptyList(),
            cues = listOf(
                SubtitleCue("early", listOf(TimedWord("w1", "قبل", 500L, 1500L)), 500L, 1500L),
                SubtitleCue("inside", listOf(TimedWord("w2", "وسط", 4000L, 6000L)), 4000L, 6000L),
                SubtitleCue("late", listOf(TimedWord("w3", "آخر", 16000L, 18000L)), 16000L, 18000L)
            ),
            styleConfig = StyleConfig(),
            options = TranscriptionOptions(),
            trimStartMs = 3000L,
            trimEndMs = 12000L,
            updatedAtEpochMs = 0L
        )
        val trimmed = VideoExporter.buildTrimmedCues(project)
        assertEquals(1, trimmed.size)
        assertEquals("inside", trimmed.first().id)
        assertEquals(1000L, trimmed.first().startMs)
        assertEquals(3000L, trimmed.first().endMs)
    }

    @Test
    fun `validates style packs, waveform extractor, languages, and store-neutral UI strings`() {
        assertEquals(6, StyleConfig.VIRAL_STYLE_PACKS.size)
        StyleConfig.VIRAL_STYLE_PACKS.forEach { pack ->
            val cfg = pack.buildConfig()
            assertTrue(cfg.fontSizeSp >= 20f)
        }

        assertEquals(listOf("fa", "en", "auto"), SpeechLanguage.entries.map { it.whisperCode })

        val wave = FloatArray(16_000) { i -> 0.4f * sin(2.0 * Math.PI * 300.0 * i / 16_000.0).toFloat() }
        val peaks = AudioWaveformExtractor.computePeaks(wave, 120)
        assertEquals(120, peaks.size)
        assertTrue(peaks.all { it.isFinite() && it in 0.05f..1.0f })

        // Store-neutral compliance: zero Bazaar / Myket brand names in user-facing labels
        for (src in ModelLocationSource.entries) {
            assertFalse(src.persianLabel.contains("بازار"))
            assertFalse(src.persianLabel.contains("مایکت"))
        }
        for (spec in WhisperModelSpec.ALL_MODELS) {
            assertFalse(spec.persianName.contains("بازار"))
            assertFalse(spec.description.contains("بازار"))
            assertFalse(spec.description.contains("مایکت"))
        }
    }

    @Test
    fun `supports audio-only subtitle projects with green-screen and black-screen overlay modes`() {
        assertEquals(3, ExportMode.entries.size)
        assertTrue(ExportMode.entries.contains(ExportMode.GREEN_SCREEN))
        assertTrue(ExportMode.entries.contains(ExportMode.BLACK_SCREEN))

        val audioProj = ProjectData(
            id = "aud1",
            title = "Voice Note",
            videoUri = "content://audio/1",
            durationMs = 15_000L,
            videoWidth = 1080,
            videoHeight = 1920,
            rawWords = emptyList(),
            cues = listOf(SubtitleCue("c1", listOf(TimedWord("w1", "سلام", 1000L, 2000L)), 1000L, 2000L)),
            styleConfig = StyleConfig(),
            options = TranscriptionOptions(),
            aspectRatio = ExportAspectRatio.REELS_9_16,
            isAudioOnly = true,
            updatedAtEpochMs = 0L
        )
        assertTrue(audioProj.isAudioOnly)
        assertEquals(1080 to 1920, VideoExporter.computeOutputDimensions(audioProj.videoWidth, audioProj.videoHeight, audioProj.aspectRatio, ExportQuality.FULL_HD_1080P))
        assertEquals(1920 to 1080, VideoExporter.computeOutputDimensions(audioProj.videoWidth, audioProj.videoHeight, ExportAspectRatio.YOUTUBE_16_9, ExportQuality.FULL_HD_1080P))
    }
}
