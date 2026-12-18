package ir.zirnevis.app.engine.whisper

import android.os.Build
import android.util.Log
import java.io.File

class NativeToken(
    val id: Int,
    val bytes: ByteArray,
    val t0Ms: Long,
    val t1Ms: Long,
    val tDtwMs: Long,
    val probability: Float
)

class NativeSegment(
    val t0Ms: Long,
    val t1Ms: Long,
    val textBytes: ByteArray,
    val noSpeechProb: Float,
    val tokens: Array<NativeToken>
)

interface NativeWhisperCallback {
    fun onProgress(progressPercent: Int)
    fun onEncoderBegin()
    fun onSegmentPreview(textBytes: ByteArray, segmentEndMs: Long)
}

object WhisperNative {
    private const val TAG = "WhisperNative"

    @Volatile
    private var libraryLoaded = false

    @Volatile
    var loadedVariantName: String = "zirnevis_whisper"
        private set

    fun ensureLoaded() {
        if (!libraryLoaded) {
            synchronized(this) {
                if (!libraryLoaded) {
                    val useV8Fp16DotProd = isArm64WithFp16AndDotProd()
                    if (useV8Fp16DotProd) {
                        try {
                            System.loadLibrary("zirnevis_whisper_v8fp16")
                            loadedVariantName = "ARMv8.2 FP16+DotProd"
                            libraryLoaded = true
                            Log.i(TAG, "Loaded accelerated libzirnevis_whisper_v8fp16.so")
                            return
                        } catch (t: Throwable) {
                            Log.w(TAG, "Accelerated lib unavailable, falling back to universal lib", t)
                        }
                    }
                    System.loadLibrary("zirnevis_whisper")
                    loadedVariantName = "Universal NEON"
                    libraryLoaded = true
                    Log.i(TAG, "Loaded universal libzirnevis_whisper.so")
                }
            }
        }
    }

    /**
     * Selects only high-performance BIG CPU cores on Android big.LITTLE SoCs so fast cores
     * never stall at GGML barriers waiting on slow efficiency cores.
     */
    fun preferredBigCoreThreads(): Int {
        return try {
            val totalCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(2)
            val freqs = (0 until totalCores).mapNotNull { idx ->
                val f = File("/sys/devices/system/cpu/cpu$idx/cpufreq/cpuinfo_max_freq")
                if (f.canRead()) f.readText().trim().toIntOrNull() else null
            }
            if (freqs.size >= 4) {
                val minFreq = freqs.min()
                val bigCores = freqs.count { it > minFreq }
                if (bigCores >= 2) {
                    return bigCores.coerceIn(2, 4)
                }
            }
            (totalCores / 2).coerceIn(2, 4)
        } catch (_: Exception) {
            4
        }
    }

    private fun isArm64WithFp16AndDotProd(): Boolean {
        val primaryAbi = Build.SUPPORTED_ABIS.firstOrNull() ?: return false
        if (primaryAbi != "arm64-v8a") return false
        return try {
            val info = File("/proc/cpuinfo").readText().lowercase()
            // Require both FP16 vector arithmetic (fphp/asimdhp) and dotprod (asimddp)
            val hasFp16 = info.contains("fphp") || info.contains("asimdhp")
            val hasDotProd = info.contains("asimddp")
            hasFp16 && hasDotProd
        } catch (_: Exception) {
            false
        }
    }

    external fun nativeRequestCancel()
    external fun nativeResetCancel()
    external fun nativeInitContext(modelPath: String, dtwPresetCode: Int): Long
    external fun nativeFreeContext(contextPtr: Long)
    external fun nativeTranscribe(
        contextPtr: Long,
        audioSamples: FloatArray,
        numThreads: Int,
        language: String,
        vadModelPath: String?,
        useGreedyNoFallback: Boolean,
        highAccuracyMode: Boolean,
        initialPrompt: String?,
        callback: NativeWhisperCallback
    ): Array<NativeSegment>?

    external fun nativeGetSystemInfo(): String
}
