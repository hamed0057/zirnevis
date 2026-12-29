package ir.zirnevis.app.engine.tinyasr

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Keeps the ultra-lightweight (~46 MB RAM) TinyASR Persian model warm in memory for instant
 * back-to-back Reels transcription, while serializing all native calls with a Mutex so
 * cancelling and immediately starting a new video can NEVER race on native memory.
 */
class TinyAsrEnginePool {

    private val lock = Any()
    private val executionMutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var cachedPtr: Long = 0L
    private var cachedAsrPath: String? = null
    private var cachedVadPath: String? = null
    private var inUse: Boolean = false
    private var evictJob: Job? = null

    suspend fun <T> withLockedModel(
        asrPath: String,
        vadPath: String,
        block: suspend (modelPtr: Long) -> T
    ): T = executionMutex.withLock {
        val ptr = acquireModelLocked(asrPath, vadPath)
        try {
            block(ptr)
        } finally {
            releaseModelKeepWarm()
        }
    }

    private fun acquireModelLocked(asrPath: String, vadPath: String): Long {
        TinyAsrNative.ensureLoaded()
        synchronized(lock) {
            evictJob?.cancel()
            evictJob = null

            if (cachedPtr != 0L && cachedAsrPath == asrPath && cachedVadPath == vadPath) {
                inUse = true
                Log.i(TAG, "Reusing warm TinyASR Persian model from RAM!")
                return cachedPtr
            }

            if (cachedPtr != 0L) {
                TinyAsrNative.nativeFreeModel(cachedPtr)
                cachedPtr = 0L
                cachedAsrPath = null
                cachedVadPath = null
            }

            val ptr = TinyAsrNative.nativeInitModel(asrPath, vadPath)
            if (ptr != 0L) {
                cachedPtr = ptr
                cachedAsrPath = asrPath
                cachedVadPath = vadPath
                inUse = true
            }
            return ptr
        }
    }

    private fun releaseModelKeepWarm() {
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
                Log.i(TAG, "Evicting idle TinyASR model to free RAM")
                TinyAsrNative.nativeFreeModel(cachedPtr)
                cachedPtr = 0L
                cachedAsrPath = null
                cachedVadPath = null
            }
        }
    }

    companion object {
        private const val TAG = "TinyAsrEnginePool"
        private const val WARM_TTL_MS = 180_000L // 3 minutes warm cache (~46 MB RAM)
    }
}
