package ir.zirnevis.app.engine.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Fast, 100% offline STFT Spectral Subtraction + Wiener Speech Denoiser tuned for 16kHz Reels audio.
 * Attenuates stationary background noise, wind rumble, and background music energy outside vocal
 * formants while keeping Persian speech crisp for Whisper (original video soundtrack stays untouched).
 */
object SpeechDenoiser {

    private const val FFT_SIZE = 512
    private const val HOP_SIZE = 256
    private const val HALF_BINS = FFT_SIZE / 2 + 1

    private val hannWindow = FloatArray(FFT_SIZE) { i ->
        (0.5 * (1.0 - cos(2.0 * PI * i / FFT_SIZE))).toFloat()
    }

    fun denoise16kMono(input: FloatArray): FloatArray {
        if (input.size < FFT_SIZE * 2) return input

        val numFrames = (input.size - FFT_SIZE) / HOP_SIZE + 1
        if (numFrames <= 2) return input

        val output = FloatArray(input.size)
        val normAcc = FloatArray(input.size)

        // First pass: estimate stationary noise power spectrum from the quietest 15% of frames
        val frameEnergies = FloatArray(numFrames)
        val real = FloatArray(FFT_SIZE)
        val imag = FloatArray(FFT_SIZE)

        for (f in 0 until numFrames) {
            val start = f * HOP_SIZE
            var e = 0f
            for (i in 0 until FFT_SIZE) {
                val s = input[start + i]
                e += s * s
            }
            frameEnergies[f] = e / FFT_SIZE
        }

        val sortedEnergies = frameEnergies.copyOf().apply { sort() }
        val medianEnergy = sortedEnergies[numFrames / 2]
        // Only estimate noise from genuine silence frames (<15% of median speech energy).
        // On continuous speech with no real pauses, skip denoising rather than subtracting the speaker's voice!
        val silenceCeiling = medianEnergy * 0.15f + 1e-9f
        val quietThreshold = min(
            sortedEnergies[(numFrames * 0.15f).toInt().coerceIn(0, numFrames - 1)] * 1.25f + 1e-9f,
            silenceCeiling
        )

        val noiseMag = FloatArray(HALF_BINS)
        var noiseFrames = 0
        for (f in 0 until numFrames) {
            if (frameEnergies[f] <= quietThreshold) {
                val start = f * HOP_SIZE
                for (i in 0 until FFT_SIZE) {
                    real[i] = input[start + i] * hannWindow[i]
                    imag[i] = 0f
                }
                fft(real, imag, inverse = false)
                for (k in 0 until HALF_BINS) {
                    noiseMag[k] += sqrt(real[k] * real[k] + imag[k] * imag[k])
                }
                noiseFrames++
                if (noiseFrames >= 40) break
            }
        }
        if (noiseFrames < 5) {
            return input
        }
        for (k in 0 until HALF_BINS) noiseMag[k] /= noiseFrames

        // Second pass: Gentle speech-preserving Wiener spectral gating (85Hz..7400Hz @ 16kHz)
        val prevGain = FloatArray(HALF_BINS) { 1f }
        val spectralFloor = 0.30f

        for (f in 0 until numFrames) {
            val start = f * HOP_SIZE
            for (i in 0 until FFT_SIZE) {
                real[i] = input[start + i] * hannWindow[i]
                imag[i] = 0f
            }
            fft(real, imag, inverse = false)

            for (k in 0 until HALF_BINS) {
                val mag = sqrt(real[k] * real[k] + imag[k] * imag[k]) + 1e-8f
                val bandWeight = when {
                    k < 3 -> 0.25f       // sub-90Hz rumble suppression
                    k > 236 -> 0.55f     // ultra-high hiss roll-off
                    else -> 1.0f
                }
                val noiseEst = noiseMag[k] * 0.85f
                val wiener = max(spectralFloor, (mag - noiseEst) / mag)
                val targetGain = wiener * bandWeight
                // Smooth gain across frames to eliminate musical noise artifacts
                val smoothGain = 0.65f * targetGain + 0.35f * prevGain[k]
                prevGain[k] = smoothGain

                real[k] *= smoothGain
                imag[k] *= smoothGain
                if (k > 0 && k < FFT_SIZE / 2) {
                    val mirror = FFT_SIZE - k
                    real[mirror] *= smoothGain
                    imag[mirror] *= smoothGain
                }
            }

            fft(real, imag, inverse = true)

            for (i in 0 until FFT_SIZE) {
                val w = hannWindow[i]
                val pos = start + i
                output[pos] += real[i] * w
                normAcc[pos] += w * w
            }
        }

        // Overlap-add normalization
        for (i in output.indices) {
            val denom = normAcc[i]
            output[i] = if (denom > 1e-4f) (output[i] / denom).coerceIn(-1f, 1f) else input[i]
        }
        return output
    }

    private fun fft(real: FloatArray, imag: FloatArray, inverse: Boolean) {
        val n = real.size
        // Bit-reversal permutation
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = real[i]; real[i] = real[j]; real[j] = tr
                val ti = imag[i]; imag[i] = imag[j]; imag[j] = ti
            }
        }

        val sign = if (inverse) 1.0 else -1.0
        var len = 2
        while (len <= n) {
            val ang = sign * 2.0 * PI / len
            val wLenR = cos(ang).toFloat()
            val wLenI = sin(ang).toFloat()
            val half = len shr 1
            var i = 0
            while (i < n) {
                var wR = 1f
                var wI = 0f
                for (k in 0 until half) {
                    val uR = real[i + k]
                    val uI = imag[i + k]
                    val vR = real[i + k + half] * wR - imag[i + k + half] * wI
                    val vI = real[i + k + half] * wI + imag[i + k + half] * wR
                    real[i + k] = uR + vR
                    imag[i + k] = uI + vI
                    real[i + k + half] = uR - vR
                    imag[i + k + half] = uI - vI
                    val nextWR = wR * wLenR - wI * wLenI
                    wI = wR * wLenI + wI * wLenR
                    wR = nextWR
                }
                i += len
            }
            len = len shl 1
        }

        if (inverse) {
            val invN = 1f / n
            for (i in 0 until n) {
                real[i] *= invN
                imag[i] *= invN
            }
        }
    }
}
