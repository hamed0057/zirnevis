package ir.zirnevis.app.engine.whisper

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Keeps the 574MB Whisper native context warm in RAM for 2 minutes after finishing transcription,
 * eliminating reload delay when processing back-to-back Reels, while automatically freeing RAM
 * on timeout or Android low-memory callbacks.
 */
class WhisperEnginePool {

    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var cachedPtr: Long = 0L
    private var cachedModelPath: String? = null
    private var cachedDtwPreset: Int = -1
    private var inUse: Boolean = false
    private var evictJob: Job? = null

    fun acquireContext(modelPath: String, dtwPresetCode: Int): Long {
        WhisperNative.ensureLoaded()
        synchronized(lock) {
            evictJob?.cancel()
            evictJob = null

            if (cachedPtr != 0L && cachedModelPath == modelPath && cachedDtwPreset == dtwPresetCode) {
                inUse = true
                Log.i(TAG, "Reusing warm Whisper context from RAM cache!")
                return cachedPtr
            }

            if (cachedPtr != 0L) {
                WhisperNative.nativeFreeContext(cachedPtr)
                cachedPtr = 0L
                cachedModelPath = null
                cachedDtwPreset = -1
            }

            val ptr = WhisperNative.nativeInitContext(modelPath, dtwPresetCode)
            if (ptr != 0L) {
                cachedPtr = ptr
                cachedModelPath = modelPath
                cachedDtwPreset = dtwPresetCode
                inUse = true
            }
            return ptr
        }
    }

    fun releaseContextKeepWarm() {
        synchronized(lock) {
            inUse = false
            evictJob?.cancel()
            evictJob = scope.launch {
                delay(WARM_TTL_MS)
                evictIfIdle()
            }
        }
    }

    fun evictIfIdle() {
        synchronized(lock) {
            if (!inUse && cachedPtr != 0L) {
                Log.i(TAG, "Evicting idle Whisper context to free RAM")
                WhisperNative.nativeFreeContext(cachedPtr)
                cachedPtr = 0L
                cachedModelPath = null
                cachedDtwPreset = -1
            }
        }
    }

    companion object {
        private const val TAG = "WhisperEnginePool"
        private const val WARM_TTL_MS = 120_000L // 2 minutes warm cache
    }
}
