package ir.zirnevis.app.engine.whisper

import android.content.Context
import android.net.Uri
import ir.zirnevis.app.BuildConfig
import ir.zirnevis.app.domain.model.WhisperModelSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import kotlin.coroutines.coroutineContext

enum class ModelLocationSource(val persianLabel: String) {
    OFFLINE_OBB_PACKAGE("بسته دیتای آفلاین (OBB) • آماده"),
    INTERNAL_STORAGE("حافظه داخلی برنامه (آفلاین)")
}

data class ResolvedModel(
    val spec: WhisperModelSpec,
    val file: File,
    val source: ModelLocationSource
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
 * 3-tier offline Whisper model locator designed for standard Android OBB + direct APK distribution:
 *  1. Android OBB folder (`Android/obb/ir.zirnevis.app/main.<ver>.ir.zirnevis.app.obb`) — zero copy if raw GGML!
 *  2. App-internal `filesDir/models/` (downloaded once inside app or imported from phone storage).
 *  3. Bundled 885KB Silero VAD v6.2 model unpacked automatically from assets.
 */
class ModelManager(private val context: Context) {

    private val modelsDir: File
        get() = File(context.filesDir, "models").apply { mkdirs() }

    private val _downloadState = MutableStateFlow<ModelDownloadState>(ModelDownloadState.Idle)
    val downloadState: StateFlow<ModelDownloadState> = _downloadState.asStateFlow()

    private val _activeModel = MutableStateFlow<ResolvedModel?>(null)
    val activeModel: StateFlow<ResolvedModel?> = _activeModel.asStateFlow()

    init {
        refreshInstalledModels()
    }

    /**
     * Scans Android OBB directories and internal storage to find the best available offline model.
     */
    fun refreshInstalledModels(): ResolvedModel? {
        val resolved = resolveBestAvailableModel()
        _activeModel.value = resolved
        return resolved
    }

    fun resolveBestAvailableModel(): ResolvedModel? {
        // Prefer the 574MB Persian Large-v3-Turbo model first, then smaller fallback
        for (spec in WhisperModelSpec.ALL_MODELS) {
            findModelFile(spec)?.let { return it }
        }
        // Also check for any valid GGML .obb or .bin placed manually in OBB or models dir
        findAnyObbGgmlModel()?.let { return it }
        findAnyInternalGgmlModel()?.let { return it }
        return null
    }

    fun findModelFile(spec: WhisperModelSpec): ResolvedModel? {
        // 1. Check Android OBB dirs first
        val obbDirs = buildList {
            context.obbDir?.let { add(it) }
            addAll(context.obbDirs.filterNotNull())
        }.distinctBy { it.absolutePath }

        val expectedObbName = "main.${BuildConfig.VERSION_CODE}.${context.packageName}.obb"
        for (dir in obbDirs) {
            if (!dir.exists()) continue

            // Direct named file inside obbDir
            val directSpecFile = File(dir, spec.fileName)
            if (isValidGgmlFile(directSpecFile)) {
                return ResolvedModel(spec, directSpecFile, ModelLocationSource.OFFLINE_OBB_PACKAGE)
            }

            // Standard Android OBB filename (for primary 574MB model)
            if (spec.isRecommended) {
                val mainObb = File(dir, expectedObbName)
                if (isValidGgmlFile(mainObb)) {
                    return ResolvedModel(spec, mainObb, ModelLocationSource.OFFLINE_OBB_PACKAGE)
                }
                // Check any main.*.obb in case versionCode bumped without replacing OBB!
                dir.listFiles { f -> f.isFile && f.name.endsWith(".obb") }
                    ?.sortedByDescending { it.length() }
                    ?.firstOrNull { isValidGgmlFile(it) }
                    ?.let { obbFile ->
                        return ResolvedModel(spec, obbFile, ModelLocationSource.OFFLINE_OBB_PACKAGE)
                    }
            }
        }

        // 2. Check internal app models directory
        val internalFile = File(modelsDir, spec.fileName)
        if (isValidGgmlFile(internalFile)) {
            return ResolvedModel(spec, internalFile, ModelLocationSource.INTERNAL_STORAGE)
        }
        return null
    }

    /**
     * If an Android OBB was packaged as a ZIP archive containing a .bin model, extracts it once.
     */
    suspend fun prepareObbIfZipped(): ResolvedModel? = withContext(Dispatchers.IO) {
        val existing = refreshInstalledModels()
        if (existing != null) return@withContext existing

        val obbDir = context.obbDir ?: return@withContext null
        val zipObb = obbDir.listFiles { f -> f.isFile && f.name.endsWith(".obb") }
            ?.firstOrNull { isZipFile(it) } ?: return@withContext null

        ZipInputStream(FileInputStream(zipObb)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory && entry.name.endsWith(".bin")) {
                    val outName = File(entry.name).name
                    val target = File(modelsDir, outName)
                    val tmp = File(modelsDir, "$outName.part")
                    FileOutputStream(tmp).use { out -> zis.copyTo(out, 256 * 1024) }
                    if (isValidGgmlFile(tmp)) {
                        tmp.renameTo(target)
                        return@withContext refreshInstalledModels()
                    } else {
                        tmp.delete()
                    }
                }
                entry = zis.nextEntry
            }
        }
        refreshInstalledModels()
    }

    /**
     * Unpacks the bundled 885KB Silero VAD v6.2 model from assets into filesDir for native whisper.cpp.
     */
    fun ensureSileroVadModelPath(): String? {
        val target = File(modelsDir, "ggml-silero-v6.2.0.bin")
        if (target.exists() && target.length() > 100_000L) {
            return target.absolutePath
        }
        return try {
            context.assets.open("models/ggml-silero-v6.2.0.bin").use { input ->
                FileOutputStream(target).use { output ->
                    input.copyTo(output, 64 * 1024)
                }
            }
            target.absolutePath
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Resumable HTTP download for a Whisper GGML model with live progress and SHA-256 verification.
     */
    suspend fun downloadModel(spec: WhisperModelSpec): Result<ResolvedModel> = withContext(Dispatchers.IO) {
        val finalFile = File(modelsDir, spec.fileName)
        val partFile = File(modelsDir, "${spec.fileName}.part")

        if (isValidGgmlFile(finalFile) && finalFile.length() >= (spec.expectedSizeBytes * 0.95).toLong()) {
            val resolved = ResolvedModel(spec, finalFile, ModelLocationSource.INTERNAL_STORAGE)
            _activeModel.value = resolved
            _downloadState.value = ModelDownloadState.Idle
            return@withContext Result.success(resolved)
        }

        var lastError: Exception? = null
        for (candidateUrl in spec.allDownloadUrls) {
            var connection: HttpURLConnection? = null
            try {
                var existingBytes = if (partFile.exists()) partFile.length() else 0L
                if (existingBytes > spec.expectedSizeBytes) {
                    partFile.delete()
                    existingBytes = 0L
                }

                _downloadState.value = ModelDownloadState.Downloading(
                    specId = spec.id,
                    downloadedBytes = existingBytes,
                    totalBytes = spec.expectedSizeBytes,
                    speedBytesPerSec = 0L
                )

                connection = openFollowingRedirects(candidateUrl, existingBytes)
                val responseCode = connection.responseCode
                val supportsResume = responseCode == HttpURLConnection.HTTP_PARTIAL

                if (responseCode != HttpURLConnection.HTTP_OK && !supportsResume) {
                    throw IllegalStateException("خطای سرور هنگام دانلود مدل (کد $responseCode)")
                }

                if (!supportsResume && existingBytes > 0L) {
                    partFile.delete()
                    existingBytes = 0L
                }

                val contentLength = connection.contentLengthLong
                val totalBytes = when {
                    contentLength > 0L && supportsResume -> existingBytes + contentLength
                    contentLength > 0L -> contentLength
                    else -> spec.expectedSizeBytes
                }

                val buffer = ByteArray(128 * 1024)
                var downloaded = existingBytes
                var lastTickTime = System.currentTimeMillis()
                var bytesSinceTick = 0L

                connection.inputStream.use { input ->
                    FileOutputStream(partFile, supportsResume).use { output ->
                        while (true) {
                            if (!coroutineContext.isActive) {
                                throw CancellationException("دانلود توسط کاربر متوقف شد")
                            }
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            bytesSinceTick += read

                            val now = System.currentTimeMillis()
                            val elapsed = now - lastTickTime
                            if (elapsed >= 350L) {
                                val speed = (bytesSinceTick * 1000L) / elapsed.coerceAtLeast(1L)
                                _downloadState.value = ModelDownloadState.Downloading(
                                    specId = spec.id,
                                    downloadedBytes = downloaded,
                                    totalBytes = totalBytes,
                                    speedBytesPerSec = speed
                                )
                                lastTickTime = now
                                bytesSinceTick = 0L
                            }
                        }
                        output.flush()
                    }
                }

                _downloadState.value = ModelDownloadState.Verifying(spec.id)
                if (!isValidGgmlFile(partFile)) {
                    partFile.delete()
                    throw IllegalStateException("فایل دانلودشده ساختار معتبر GGML ندارد.")
                }

                spec.sha256?.let { expectedHash ->
                    val actualHash = sha256(partFile)
                    if (!actualHash.equals(expectedHash, ignoreCase = true)) {
                        partFile.delete()
                        throw IllegalStateException("سلامت فایل مدل تأیید نشد. لطفاً دوباره دانلود کنید.")
                    }
                }

                if (finalFile.exists()) finalFile.delete()
                if (!partFile.renameTo(finalFile)) {
                    partFile.copyTo(finalFile, overwrite = true)
                    partFile.delete()
                }

                val resolved = ResolvedModel(spec, finalFile, ModelLocationSource.INTERNAL_STORAGE)
                _activeModel.value = resolved
                _downloadState.value = ModelDownloadState.Idle
                return@withContext Result.success(resolved)
            } catch (ce: CancellationException) {
                _downloadState.value = ModelDownloadState.Idle
                throw ce
            } catch (e: Exception) {
                lastError = e
            } finally {
                connection?.disconnect()
            }
        }

        val err = lastError ?: IllegalStateException("خطا در دانلود مدل آفلاین. لطفاً اتصال اینترنت را بررسی کنید.")
        val msg = err.localizedMessage ?: "خطا در دانلود مدل آفلاین"
        _downloadState.value = ModelDownloadState.Error(msg)
        Result.failure(err)
    }

    /**
     * Allows importing an offline .bin / .obb GGML model file directly from phone storage.
     */
    suspend fun importModelFromUri(uri: Uri, targetSpec: WhisperModelSpec = WhisperModelSpec.PERSIAN_TURBO_Q5): Result<ResolvedModel> =
        withContext(Dispatchers.IO) {
            try {
                val targetFile = File(modelsDir, targetSpec.fileName)
                val tmpFile = File(modelsDir, "${targetSpec.fileName}.import")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(tmpFile).use { output ->
                        input.copyTo(output, 256 * 1024)
                    }
                } ?: return@withContext Result.failure(IllegalStateException("امکان خواندن فایل انتخاب‌شده وجود ندارد."))

                if (!isValidGgmlFile(tmpFile)) {
                    tmpFile.delete()
                    return@withContext Result.failure(IllegalStateException("فایل انتخاب‌شده یک مدل معتبر Whisper GGML (.bin / .obb) نیست."))
                }

                if (targetFile.exists()) targetFile.delete()
                tmpFile.renameTo(targetFile)

                val guessedSpec = guessSpecBySize(targetFile.length()) ?: targetSpec
                val resolved = ResolvedModel(guessedSpec, targetFile, ModelLocationSource.INTERNAL_STORAGE)
                _activeModel.value = resolved
                Result.success(resolved)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    fun deleteInternalModel(spec: WhisperModelSpec) {
        File(modelsDir, spec.fileName).delete()
        File(modelsDir, "${spec.fileName}.part").delete()
        refreshInstalledModels()
    }

    fun getExpectedObbPathDescription(): String {
        val obbName = "main.${BuildConfig.VERSION_CODE}.${context.packageName}.obb"
        return "Android/obb/${context.packageName}/$obbName"
    }

    private fun findAnyObbGgmlModel(): ResolvedModel? {
        val obbDir = context.obbDir ?: return null
        if (!obbDir.exists()) return null
        val match = obbDir.listFiles { f -> f.isFile && (f.name.endsWith(".obb") || f.name.endsWith(".bin")) }
            ?.sortedByDescending { it.length() }
            ?.firstOrNull { isValidGgmlFile(it) } ?: return null
        val spec = guessSpecBySize(match.length()) ?: WhisperModelSpec.PERSIAN_TURBO_Q5
        return ResolvedModel(spec, match, ModelLocationSource.OFFLINE_OBB_PACKAGE)
    }

    private fun findAnyInternalGgmlModel(): ResolvedModel? {
        val match = modelsDir.listFiles { f -> f.isFile && f.name.endsWith(".bin") && !f.name.contains("silero") }
            ?.sortedByDescending { it.length() }
            ?.firstOrNull { isValidGgmlFile(it) } ?: return null
        val spec = guessSpecBySize(match.length()) ?: WhisperModelSpec.PERSIAN_TURBO_Q5
        return ResolvedModel(spec, match, ModelLocationSource.INTERNAL_STORAGE)
    }

    private fun guessSpecBySize(sizeBytes: Long): WhisperModelSpec? {
        return if (sizeBytes >= 100_000_000L) WhisperModelSpec.PERSIAN_TURBO_Q5 else null
    }

    private fun openFollowingRedirects(urlStr: String, rangeStart: Long): HttpURLConnection {
        var currentUrl = urlStr
        repeat(8) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 30_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "Zirnevis-Android/1.0")
                if (rangeStart > 0L) {
                    setRequestProperty("Range", "bytes=$rangeStart-")
                }
            }
            val code = conn.responseCode
            if (code in listOf(
                    HttpURLConnection.HTTP_MOVED_PERM,
                    HttpURLConnection.HTTP_MOVED_TEMP,
                    HttpURLConnection.HTTP_SEE_OTHER,
                    307, 308
                )
            ) {
                val next = conn.getHeaderField("Location")
                conn.disconnect()
                if (next.isNullOrBlank()) throw IllegalStateException("لینک تغییر مسیر نامعتبر است")
                currentUrl = URL(URL(currentUrl), next).toString()
            } else {
                return conn
            }
        }
        throw IllegalStateException("تعداد تغییر مسیرهای دانلود بیش از حد مجاز است")
    }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(256 * 1024)
        FileInputStream(file).use { fis ->
            while (true) {
                val n = fis.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        /**
         * Verifies GGML binary magic header (`0x67676d6c` little-endian = "lmgg" / `ggml` / `ggjt` / `ggmf`).
         */
        fun isValidGgmlFile(file: File): Boolean {
            if (!file.exists() || !file.isFile || file.length() < 10_000_000L) return false
            return try {
                RandomAccessFile(file, "r").use { raf ->
                    val b0 = raf.read()
                    val b1 = raf.read()
                    val b2 = raf.read()
                    val b3 = raf.read()
                    val magic = (b0 and 0xFF) or
                        ((b1 and 0xFF) shl 8) or
                        ((b2 and 0xFF) shl 16) or
                        ((b3 and 0xFF) shl 24)
                    // GGML_FILE_MAGIC = 0x67676d6c ("lmgg"), GGML_FILE_MAGIC_GGMF = 0x67676d66, GGML_FILE_MAGIC_GGJT = 0x67676a74
                    magic == 0x67676d6c || magic == 0x67676d66 || magic == 0x67676a74
                }
            } catch (_: Exception) {
                false
            }
        }

        private fun isZipFile(file: File): Boolean {
            if (!file.exists() || file.length() < 4L) return false
            return try {
                RandomAccessFile(file, "r").use { raf ->
                    raf.read() == 0x50 && raf.read() == 0x4B && raf.read() == 0x03 && raf.read() == 0x04
                }
            } catch (_: Exception) {
                false
            }
        }
    }
}
