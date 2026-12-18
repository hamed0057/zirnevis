package ir.zirnevis.app.engine.audio

import android.net.Uri
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Extracts a lightweight, normalized 320-peak RMS audio waveform for the Editor's zoomable timeline
 * and caches it in RAM per video URI so scrubbing & editing stay 60fps smooth.
 */
object AudioWaveformExtractor {

    private const val TARGET_BINS = 320
    private val cache = LruCache<String, FloatArray>(12)

    fun getCached(videoUri: String): FloatArray? = cache.get(videoUri)

    suspend fun extractOrCached(
        videoUri: String,
        audioExtractor: VideoAudioExtractor
    ): FloatArray = withContext(Dispatchers.IO) {
        cache.get(videoUri)?.let { return@withContext it }
        try {
            val extracted = audioExtractor.extract16kMonoAudio(Uri.parse(videoUri))
            val peaks = computePeaks(extracted.samples16kMono, TARGET_BINS)
            if (peaks.isNotEmpty()) {
                cache.put(videoUri, peaks)
            }
            peaks
        } catch (_: Exception) {
            FloatArray(0)
        }
    }

    fun computePeaks(samples: FloatArray, binCount: Int = TARGET_BINS): FloatArray {
        if (samples.isEmpty() || binCount <= 0) return FloatArray(0)
        val actualBins = min(binCount, samples.size).coerceAtLeast(1)
        val raw = FloatArray(actualBins)
        val step = samples.size.toDouble() / actualBins.toDouble()
        var maxPeak = 0.001f

        for (b in 0 until actualBins) {
            val start = (b * step).toInt().coerceIn(0, samples.lastIndex)
            val end = (((b + 1) * step).toInt()).coerceIn(start + 1, samples.size)
            val stride = ((end - start) / 64).coerceAtLeast(1)
            var sumSq = 0.0
            var count = 0
            var i = start
            while (i < end) {
                val s = samples[i]
                sumSq += (s * s).toDouble()
                count++
                i += stride
            }
            val rms = sqrt(sumSq / count.coerceAtLeast(1)).toFloat()
            raw[b] = rms
            if (rms > maxPeak) maxPeak = rms
        }

        val invMax = 1f / maxPeak
        return FloatArray(actualBins) { i ->
            (raw[i] * invMax).coerceIn(0.06f, 1.0f)
        }
    }
}
