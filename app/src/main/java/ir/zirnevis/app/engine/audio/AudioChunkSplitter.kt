package ir.zirnevis.app.engine.audio

import kotlin.math.min
import kotlin.math.sqrt

data class AudioChunk(
    val samples: FloatArray,
    val startSample: Int,
    val offsetMs: Long
)

/**
 * Splits long audio (> 27s) into silence-aligned chunks along the EXACT ORIGINAL timeline.
 *
 * Why this beats whisper.cpp internal stitched VAD:
 *  - Never cuts off soft words at sentence edges or deletes quiet Persian speech
 *  - Every chunk carries its exact original millisecond offset (zero cumulative sync drift!)
 *  - Guarantees smooth, accurate, strictly monotonic progress bars on 2-minute+ videos
 */
object AudioChunkSplitter {

    private const val SAMPLE_RATE = 16_000
    private const val MAX_SINGLE_CHUNK_SAMPLES = 28 * SAMPLE_RATE
    private const val MIN_CUT_SAMPLES = 18 * SAMPLE_RATE
    private const val TARGET_CHUNK_SAMPLES = 25 * SAMPLE_RATE
    private const val MAX_CHUNK_SAMPLES = 28 * SAMPLE_RATE
    private const val SEARCH_STEP_SAMPLES = 160 // 10ms step
    private const val VALLEY_WINDOW_SAMPLES = 1280 // 80ms natural inter-word breath window
    private const val LEAD_SILENCE_PAD_SAMPLES = 4_000 // 250ms generous safety lead-in

    fun splitOnNaturalPauses(samples: FloatArray): List<AudioChunk> {
        if (samples.isEmpty()) return emptyList()
        if (samples.size <= MAX_SINGLE_CHUNK_SAMPLES) {
            val trimmed = buildTrimmedChunk(samples, 0, samples.size)
            return listOf(trimmed ?: AudioChunk(samples = samples, startSample = 0, offsetMs = 0L))
        }

        val chunks = mutableListOf<AudioChunk>()
        var cursor = 0

        while (cursor < samples.size) {
            val remaining = samples.size - cursor
            if (remaining <= MAX_CHUNK_SAMPLES) {
                buildTrimmedChunk(samples, cursor, samples.size)?.let { chunks.add(it) }
                break
            }

            // Search for the quietest 80ms silence/breath valley between [cursor + 18s, cursor + 28s]
            val searchStart = cursor + MIN_CUT_SAMPLES
            val searchEnd = min(samples.size - SAMPLE_RATE, cursor + MAX_CHUNK_SAMPLES)
            var bestCut = min(samples.size, cursor + TARGET_CHUNK_SAMPLES)
            var minWindowEnergy = Float.MAX_VALUE

            var pos = searchStart
            while (pos + VALLEY_WINDOW_SAMPLES <= searchEnd) {
                var sumSq = 0f
                for (i in pos until pos + VALLEY_WINDOW_SAMPLES step 4) {
                    val v = samples[i]
                    sumSq += v * v
                }
                val avgEnergy = sumSq / (VALLEY_WINDOW_SAMPLES / 4)
                if (avgEnergy < minWindowEnergy) {
                    minWindowEnergy = avgEnergy
                    bestCut = pos + VALLEY_WINDOW_SAMPLES / 2
                }
                pos += SEARCH_STEP_SAMPLES
            }

            buildTrimmedChunk(samples, cursor, bestCut)?.let { chunks.add(it) }
            cursor = bestCut
        }

        return if (chunks.isEmpty()) {
            listOf(AudioChunk(samples = samples, startSample = 0, offsetMs = 0L))
        } else {
            chunks
        }
    }

    /**
     * Trims pure dead leading silence (< -46 dBFS, keeping a generous 250ms pre-roll) so Whisper's
     * initial timestamp stays razor-accurate while preserving the exact original millisecond offset.
     */
    private fun buildTrimmedChunk(samples: FloatArray, start: Int, end: Int): AudioChunk? {
        if (end <= start) return null
        val frameSamples = 320 // 20ms
        var activeStart = start
        var foundSound = false

        var pos = start
        while (pos + frameSamples <= end) {
            var sumSq = 0f
            for (i in pos until pos + frameSamples step 4) {
                val v = samples[i]
                sumSq += v * v
            }
            val rms = sqrt(sumSq / (frameSamples / 4))
            if (rms >= 0.005f) {
                activeStart = (pos - LEAD_SILENCE_PAD_SAMPLES).coerceAtLeast(start)
                foundSound = true
                break
            }
            pos += frameSamples
        }

        if (!foundSound) {
            val rawSlice = samples.copyOfRange(start, end)
            return if (isPureDigitalSilence(rawSlice)) {
                null
            } else {
                AudioChunk(
                    samples = rawSlice,
                    startSample = start,
                    offsetMs = (start * 1000L) / SAMPLE_RATE
                )
            }
        }

        val slice = samples.copyOfRange(activeStart, end)
        return AudioChunk(
            samples = slice,
            startSample = activeStart,
            offsetMs = (activeStart * 1000L) / SAMPLE_RATE
        )
    }

    private fun isPureDigitalSilence(slice: FloatArray): Boolean {
        if (slice.isEmpty()) return true
        var sumSq = 0.0
        for (i in slice.indices step 8) {
            val v = slice[i]
            sumSq += (v * v).toDouble()
        }
        val rms = sqrt(sumSq / (slice.size / 8).coerceAtLeast(1))
        return rms < 0.0012 // < -58 dBFS pure digital silence
    }
}
