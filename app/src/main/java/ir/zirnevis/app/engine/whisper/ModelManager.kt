package ir.zirnevis.app.engine.whisper

import android.content.Context
import android.net.Uri
import ir.zirnevis.app.domain.model.WhisperModelSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.PushbackInputStream
import java.util.zip.GZIPInputStream

enum class ModelLocationSource(val persianLabel: String) {
    BUNDLED_OFFLINE("مدل داخلی برنامه • ۱۰۰٪ آفلاین و آماده"),
    OFFLINE_OBB_PACKAGE("بسته دیتای آفلاین • آماده"),
    INTERNAL_STORAGE("حافظه داخلی برنامه (آفلاین)")
}

data class ResolvedModel(
    val spec: WhisperModelSpec,
    val file: File,
    val source: ModelLocationSource,
    val vadFile: File? = null
)

sealed interface ModelDownloadState {
    data object Idle : ModelDownloadState
    data class Downloading(
        val specId: String,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val speedBytesPerSec: Long
    ) : ModelDownloadState {
        val progress: Float
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
    }
    data class Verifying(val specId: String) : ModelDownloadState
    data class Error(val message: String) : ModelDownloadState
}

/**
 * Zero-download offline model manager for the built-in TinyASR Persian v2 engine.
 * Bundles `fa.tzf.gz` (34.1 MiB) and `silero_vad.onnx.gz` (1.85 MiB) directly inside APK assets
 * and unpacks them once atomically into `filesDir/tinyasr_models/` (~350ms on first launch).
 */
class ModelManager(private val context: Context) {

    private val tinyAsrDir: File
        get() = File(context.filesDir, "tinyasr_models").apply { mkdirs() }

    private val asrTargetFile: File
        get() = File(tinyAsrDir, UNPACKED_ASR_NAME)

    private val vadTargetFile: File
        get() = File(tinyAsrDir, UNPACKED_VAD_NAME)

    private val _downloadState = MutableStateFlow<ModelDownloadState>(ModelDownloadState.Idle)
    val downloadState: StateFlow<ModelDownloadState> = _downloadState.asStateFlow()

    private val _activeModel = MutableStateFlow<ResolvedModel?>(
        ResolvedModel(
            spec = WhisperModelSpec.PERSIAN_TINYASR_V2,
            file = File(context.filesDir, "tinyasr_models/$UNPACKED_ASR_NAME"),
            source = ModelLocationSource.BUNDLED_OFFLINE,
            vadFile = File(context.filesDir, "tinyasr_models/$UNPACKED_VAD_NAME")
        )
    )
    val activeModel: StateFlow<ResolvedModel?> = _activeModel.asStateFlow()

    /**
     * Unpacks the bundled gzip-compressed Persian TinyASR v2 model (`fa.tzf.gz`) and Silero VAD
     * (`silero_vad.onnx.gz`) once into private storage using atomic rename so it can be streamed
     * directly from disk via `tinyasr_load_file` with minimal (~46 MB) RAM footprint.
     */
    suspend fun ensureBundledTinyAsrReady(): ResolvedModel = withContext(Dispatchers.IO) {
        val asrFile = unpackAssetIfNeeded(
            candidateAssetPaths = listOf(ASSET_ASR_PLAIN, ASSET_ASR_GZ),
            target = asrTargetFile,
            minBytes = MIN_ASR_BYTES
        )
        val vadFile = unpackAssetIfNeeded(
            candidateAssetPaths = listOf(ASSET_VAD_PLAIN, ASSET_VAD_GZ),
            target = vadTargetFile,
            minBytes = MIN_VAD_BYTES
        )

        val resolved = ResolvedModel(
            spec = WhisperModelSpec.PERSIAN_TINYASR_V2,
            file = asrFile,
            source = ModelLocationSource.BUNDLED_OFFLINE,
            vadFile = vadFile
        )
        _activeModel.value = resolved
        resolved
    }

    fun refreshInstalledModels(): ResolvedModel {
        val resolved = ResolvedModel(
            spec = WhisperModelSpec.PERSIAN_TINYASR_V2,
            file = asrTargetFile,
            source = ModelLocationSource.BUNDLED_OFFLINE,
            vadFile = vadTargetFile
        )
        _activeModel.value = resolved
        return resolved
    }

    suspend fun prepareObbIfZipped(): ResolvedModel = ensureBundledTinyAsrReady()

    @Suppress("UNUSED_PARAMETER")
    suspend fun downloadModel(spec: WhisperModelSpec): Result<ResolvedModel> =
        runCatching { ensureBundledTinyAsrReady() }

    @Suppress("UNUSED_PARAMETER")
    suspend fun importModelFromUri(
        uri: Uri,
        targetSpec: WhisperModelSpec = WhisperModelSpec.PERSIAN_TINYASR_V2
    ): Result<ResolvedModel> = runCatching { ensureBundledTinyAsrReady() }

    @Suppress("UNUSED_PARAMETER")
    fun deleteInternalModel(spec: WhisperModelSpec) {
        // Bundled model is embedded in the APK and always available offline.
        refreshInstalledModels()
    }

    /**
     * Unpacks a bundled model asset into private storage once (auto-detecting whether aapt2
     * stripped `.gz` and stored the plain asset with APK DEFLATE or preserved a raw GZIP stream).
     */
    private fun unpackAssetIfNeeded(
        candidateAssetPaths: List<String>,
        target: File,
        minBytes: Long
    ): File {
        if (target.exists() && target.isFile && target.length() >= minBytes) {
            return target
        }
        synchronized(unpackLock) {
            if (target.exists() && target.isFile && target.length() >= minBytes) {
                return target
            }
            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, "${target.name}.tmp")
            try {
                var openedStream: java.io.InputStream? = null
                var lastOpenErr: Exception? = null
                for (assetPath in candidateAssetPaths) {
                    try {
                        openedStream = context.assets.open(assetPath)
                        break
                    } catch (e: Exception) {
                        lastOpenErr = e
                    }
                }
                val rawIn = openedStream
                    ?: throw IllegalStateException(
                        "فایل مدل داخلی داخل بسته برنامه یافت نشد (${candidateAssetPaths.joinToString()})",
                        lastOpenErr
                    )

                PushbackInputStream(rawIn, 2).use { pb ->
                    val header = ByteArray(2)
                    val readHeader = pb.read(header)
                    if (readHeader > 0) pb.unread(header, 0, readHeader)
                    val isGzip = readHeader == 2 &&
                        (header[0].toInt() and 0xFF) == 0x1F &&
                        (header[1].toInt() and 0xFF) == 0x8B

                    val source = if (isGzip) GZIPInputStream(pb, 64 * 1024) else pb
                    source.use { input ->
                        FileOutputStream(tmp).use { out ->
                            val buf = ByteArray(128 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n <= 0) break
                                out.write(buf, 0, n)
                            }
                            out.flush()
                        }
                    }
                }
                if (tmp.length() < minBytes) {
                    tmp.delete()
                    throw IllegalStateException("خطا در آماده‌سازی فایل مدل داخلی (${target.name})")
                }
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
            } catch (e: Exception) {
                tmp.delete()
                throw e
            }
            return target
        }
    }

    companion object {
        private val unpackLock = Any()
        const val ASSET_ASR_PLAIN = "models/fa.tzf"
        const val ASSET_ASR_GZ = "models/fa.tzf.gz"
        const val ASSET_VAD_PLAIN = "models/silero_vad.onnx"
        const val ASSET_VAD_GZ = "models/silero_vad.onnx.gz"
        private const val UNPACKED_ASR_NAME = "fa.tzf"
        private const val UNPACKED_VAD_NAME = "silero_vad.onnx"
        private const val MIN_ASR_BYTES = 20_000_000L
        private const val MIN_VAD_BYTES = 500_000L
    }
}
