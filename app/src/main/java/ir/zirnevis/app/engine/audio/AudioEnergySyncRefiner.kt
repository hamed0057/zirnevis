package ir.zirnevis.app.engine.audio

import ir.zirnevis.app.domain.model.TimedWord
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Acoustic vocal-energy sync refiner that snaps Whisper's word & phrase timings onto the
 * ACTUAL spoken audio waveform at 10ms resolution:
 *  1. Trims Whisper's typical 250-500ms early-start / late-end silence overhang on every phrase.
 *  2. Uses cumulative spoken vocal energy inside each phrase to align word onset/offset times
 *     directly with syllables and skip brief pauses between words.
 */
object AudioEnergySyncRefiner {

    private const val SAMPLE_RATE = 16_000
    private const val FRAME_MS = 10
    private const val SAMPLES_PER_FRAME = (SAMPLE_RATE * FRAME_MS) / 1000 // 160 samples = 10ms

    fun refineWordTimings(
        words: List<TimedWord>,
        samples16kMono: FloatArray,
        pauseSplitMs: Long = 450L
    ): List<TimedWord> {
        if (words.isEmpty() || samples16kMono.size < SAMPLES_PER_FRAME * 4) return words

        // 1. Compute 10ms RMS energy envelope for the entire audio
        val frameCount = samples16kMono.size / SAMPLES_PER_FRAME
        val rms = FloatArray(frameCount)
        for (f in 0 until frameCount) {
            val base = f * SAMPLES_PER_FRAME
            var sumSq = 0f
            for (i in 0 until SAMPLES_PER_FRAME) {
                val s = samples16kMono[base + i]
                sumSq += s * s
            }
            rms[f] = sqrt(sumSq / SAMPLES_PER_FRAME)
        }

        // Robust global noise floor (15th percentile) & speech reference (80th percentile)
        val sorted = rms.copyOf().apply { sort() }
        val noiseFloor = sorted[(frameCount * 0.15f).toInt().coerceIn(0, frameCount - 1)]
        val speechRef = sorted[(frameCount * 0.80f).toInt().coerceIn(0, frameCount - 1)]
        // Cap threshold below speechRef*0.45 so videos with constant background music never over-trim!
        val speechThreshold = min(
            speechRef * 0.45f,
            max(noiseFloor * 1.8f + 0.003f, speechRef * 0.18f)
        ).coerceAtLeast(0.003f)

        // 2. Group consecutive words into natural speech phrases (separated by gaps >= pauseSplitMs)
        val phrases = mutableListOf<List<TimedWord>>()
        var cur = mutableListOf<TimedWord>()
        for (w in words) {
            if (cur.isNotEmpty() && (w.startMs - cur.last().endMs) >= pauseSplitMs) {
                phrases.add(cur)
                cur = mutableListOf()
            }
            cur.add(w)
        }
        if (cur.isNotEmpty()) phrases.add(cur)

        // 3. Refine each phrase against the actual 10ms acoustic energy envelope
        val refined = ArrayList<TimedWord>(words.size)
        var lastGlobalEndMs = 0L

        for (phrase in phrases) {
            val rawStartMs = phrase.first().startMs.coerceAtLeast(lastGlobalEndMs)
            val rawEndMs = phrase.last().endMs.coerceAtLeast(rawStartMs + 80L)

            val startFrame = (rawStartMs / FRAME_MS).toInt().coerceIn(0, frameCount - 1)
            val endFrame = (rawEndMs / FRAME_MS).toInt().coerceIn(startFrame, frameCount - 1)

            // Per-phrase adaptive threshold so softly spoken phrases aren't trimmed by louder phrases
            var phrasePeakRms = 0f
            for (f in startFrame..endFrame) {
                if (rms[f] > phrasePeakRms) phrasePeakRms = rms[f]
            }
            val localThreshold = min(phrasePeakRms * 0.22f, speechThreshold).coerceAtLeast(0.003f)

            var activeFrames = 0
            for (f in startFrame..endFrame) {
                if (rms[f] >= localThreshold) activeFrames++
            }
            // If this phrase has no clear vocal energy above noise floor, preserve Whisper timings safely
            if (activeFrames < 2 || phrasePeakRms <= noiseFloor * 1.25f + 0.003f) {
                for (w in phrase) {
                    val s = w.startMs.coerceAtLeast(lastGlobalEndMs)
                    val e = w.endMs.coerceAtLeast(s + 55L)
                    refined.add(w.copy(startMs = s, endMs = e))
                    lastGlobalEndMs = e
                }
                continue
            }

            // Trim leading silence overhang (up to 600ms) where speaker hasn't started talking yet
            val maxLeadTrim = min(endFrame, startFrame + 60)
            var speechStartFrame = startFrame
            while (speechStartFrame < maxLeadTrim && rms[speechStartFrame] < localThreshold) {
                speechStartFrame++
            }
            // Pull back 30ms (3 frames) before onset so plosive consonants (پ، ت، ک، ب) aren't late!
            speechStartFrame = max(startFrame, speechStartFrame - 3)

            // Trim trailing silence overhang (up to 600ms) after speaker finishes
            val minTailTrim = max(speechStartFrame + 4, endFrame - 60)
            var speechEndFrame = endFrame
            while (speechEndFrame > minTailTrim && rms[speechEndFrame] < localThreshold) {
                speechEndFrame--
            }
            // Pad 40ms (4 frames) tail for natural visual readability
            speechEndFrame = min(endFrame, speechEndFrame + 4)

            val spanFrames = (speechEndFrame - speechStartFrame).coerceAtLeast(1)

            // Build cumulative vocal-activity weight across [speechStartFrame..speechEndFrame]
            // Speech frames carry full weight; quiet inter-word pauses carry minimal weight (0.06) so word boundaries jump cleanly across pauses!
            val cumEnergy = DoubleArray(spanFrames + 1)
            for (i in 0 until spanFrames) {
                val frameRms = rms[speechStartFrame + i]
                val activeWeight = if (frameRms >= localThreshold) {
                    0.35 + (frameRms / (phrasePeakRms + 1e-5f)).coerceIn(0f, 1.5f).toDouble()
                } else {
                    0.06
                }
                cumEnergy[i + 1] = cumEnergy[i] + activeWeight
            }
            val totalEnergy = cumEnergy[spanFrames].coerceAtLeast(1e-6)

            // Allocate phrase acoustic energy proportionally across words by Persian syllable/char weight
            val wordWeights = phrase.map { w ->
                val cleanLen = w.text.count { it.isLetterOrDigit() }.coerceAtLeast(2)
                cleanLen.toDouble()
            }
            val totalWordWeight = wordWeights.sum().coerceAtLeast(1.0)

            // Detect whether Whisper provided distinct non-collapsed token timestamps across the phrase.
            // When Whisper timestamps are crisp and non-collapsed, trust Whisper more (72%) while
            // still snapping outer phrase silence bounds & nudging 28% toward vocal energy peaks.
            val distinctStarts = phrase.map { it.startMs / 40L }.distinct().size
            val hasRichWhisperTimings = phrase.size >= 3 && distinctStarts >= (phrase.size * 0.7f).toInt()
            val energyWeight = if (hasRichWhisperTimings) 0.28 else 0.65
            val whisperWeight = 1.0 - energyWeight

            var accWordWeight = 0.0
            for (idx in phrase.indices) {
                val w = phrase[idx]
                val targetStartFraction = accWordWeight / totalWordWeight
                accWordWeight += wordWeights[idx]
                val targetEndFraction = accWordWeight / totalWordWeight

                val energyStartMs = speechStartFrame * FRAME_MS.toLong() +
                    findFrameForFraction(cumEnergy, totalEnergy * targetStartFraction) * FRAME_MS.toLong()
                val energyEndMs = speechStartFrame * FRAME_MS.toLong() +
                    findFrameForFraction(cumEnergy, totalEnergy * targetEndFraction) * FRAME_MS.toLong()

                val phraseStartMs = speechStartFrame * FRAME_MS.toLong()
                val phraseEndMs = speechEndFrame * FRAME_MS.toLong()
                val whisperStartClamped = w.startMs.coerceIn(phraseStartMs, phraseEndMs)
                val whisperEndClamped = w.endMs.coerceIn(whisperStartClamped, phraseEndMs)

                val blendedStart = if (idx == 0) {
                    phraseStartMs
                } else {
                    (energyStartMs * energyWeight + whisperStartClamped * whisperWeight).toLong()
                }.coerceAtLeast(lastGlobalEndMs)

                val blendedEnd = if (idx == phrase.lastIndex) {
                    phraseEndMs
                } else {
                    (energyEndMs * energyWeight + whisperEndClamped * whisperWeight).toLong()
                }.coerceAtLeast(blendedStart + 55L)

                refined.add(w.copy(startMs = blendedStart, endMs = blendedEnd))
                lastGlobalEndMs = blendedEnd
            }
        }

        return refined
    }

    private fun findFrameForFraction(cumEnergy: DoubleArray, target: Double): Int {
        var lo = 0
        var hi = cumEnergy.lastIndex
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (cumEnergy[mid] < target) lo = mid + 1 else hi = mid
        }
        return lo
    }
}
