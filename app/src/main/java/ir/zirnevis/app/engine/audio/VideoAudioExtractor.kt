package ir.zirnevis.app.engine.audio

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.min

enum class PickedMediaKind {
    VIDEO,
    AUDIO_ONLY,
    UNSUPPORTED
}

data class VideoMetadata(
    val displayWidth: Int,
    val displayHeight: Int,
    val durationMs: Long,
    val rotationDegrees: Int
)

data class ExtractedAudio(
    val samples16kMono: FloatArray,
    val metadata: VideoMetadata
)

/**
 * Pure Android MediaExtractor + MediaCodec audio decoder that extracts any video's soundtrack
 * into 16kHz Mono Float32 PCM ([-1.0, 1.0]) expected by whisper.cpp — zero FFmpeg dependency.
 */
class VideoAudioExtractor(private val context: Context) {

    /**
     * Inspects any user-picked file URI (from File Manager, Samsung Voice Recorder, Telegram, etc.)
     * using real MediaExtractor tracks + extension fallback so we can open all files with wildcard MIME
     * without Android DocumentsUI ever greying out .m4a / .opus / .amr / .ogg / .mkv files!
     */
    suspend fun inspectPickedMedia(uri: Uri): PickedMediaKind = withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        var afd: AssetFileDescriptor? = null
        try {
            afd = attachExtractorDataSource(extractor, uri)
            var hasVideo = false
            var hasAudio = false
            for (i in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.lowercase() ?: continue
                if (mime.startsWith("video/")) hasVideo = true
                if (mime.startsWith("audio/")) hasAudio = true
            }
            when {
                hasVideo -> return@withContext PickedMediaKind.VIDEO
                hasAudio -> return@withContext PickedMediaKind.AUDIO_ONLY
            }
        } catch (_: Exception) {
        } finally {
            try { extractor.release() } catch (_: Exception) {}
            try { afd?.close() } catch (_: Exception) {}
        }

        // Fallback to MIME / extension detection
        val mime = try { context.contentResolver.getType(uri)?.lowercase().orEmpty() } catch (_: Exception) { "" }
        val ext = resolveFileExtension(uri)
        return@withContext when {
            mime.startsWith("video/") || ext in VIDEO_EXTENSIONS -> PickedMediaKind.VIDEO
            mime.startsWith("audio/") || mime == "application/ogg" || ext in AUDIO_EXTENSIONS -> PickedMediaKind.AUDIO_ONLY
            else -> PickedMediaKind.UNSUPPORTED
        }
    }

    /**
     * Copies a non-persistable shared/temp video URI (e.g. from Telegram or WhatsApp Share Sheet)
     * up to 350 MB into private app storage so saved projects NEVER break with Permission Denial
     * after the Activity restarts! Persistable Gallery / File Manager URIs are kept untouched.
     */
    suspend fun ensureStableVideoUri(uri: Uri, hasPersistableGrant: Boolean): Uri = withContext(Dispatchers.IO) {
        if (hasPersistableGrant || uri.scheme == "file") return@withContext uri
        try {
            val dir = File(context.filesDir, "imported_media").apply { mkdirs() }
            val ext = resolveFileExtension(uri).ifBlank { "mp4" }
            val baseName = resolveDisplayNameWithoutExt(uri)
                .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_")
                .take(36)
                .ifBlank { "video" }
            val target = File(dir, "${baseName}_${System.currentTimeMillis()}.$ext")
            var totalCopied = 0L
            val maxBytes = 500L * 1024L * 1024L
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(target).use { output ->
                    val buf = ByteArray(256 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        totalCopied += n
                        if (totalCopied > maxBytes) {
                            target.delete()
                            return@withContext uri
                        }
                        output.write(buf, 0, n)
                    }
                }
            } ?: return@withContext uri
            if (target.exists() && target.length() > 0L) Uri.fromFile(target) else uri
        } catch (_: Exception) {
            uri
        }
    }

    /**
     * Copies a small non-persistable audio URI (e.g. Samsung Voice Recorder or Telegram temporary share)
     * into private app storage so saved Audio-Only projects never fail with Permission Denial later.
     */
    suspend fun ensureStableAudioUri(uri: Uri, hasPersistableGrant: Boolean): Uri = withContext(Dispatchers.IO) {
        if (hasPersistableGrant || uri.scheme == "file") return@withContext uri
        try {
            val dir = File(context.filesDir, "imported_audio").apply { mkdirs() }
            val ext = resolveFileExtension(uri).ifBlank { "m4a" }
            val baseName = resolveDisplayNameWithoutExt(uri)
                .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_")
                .take(36)
                .ifBlank { "voice" }
            val target = File(dir, "${baseName}_${System.currentTimeMillis()}.$ext")
            var totalCopied = 0L
            val maxBytes = 150L * 1024L * 1024L
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(target).use { output ->
                    val buf = ByteArray(128 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        totalCopied += n
                        if (totalCopied > maxBytes) {
                            target.delete()
                            return@withContext uri
                        }
                        output.write(buf, 0, n)
                    }
                }
            } ?: return@withContext uri
            if (target.exists() && target.length() > 0L) Uri.fromFile(target) else uri
        } catch (_: Exception) {
            uri
        }
    }

    private fun attachExtractorDataSource(extractor: MediaExtractor, uri: Uri): AssetFileDescriptor? {
        return try {
            extractor.setDataSource(context, uri, null)
            null
        } catch (primaryErr: Exception) {
            val afd = context.contentResolver.openAssetFileDescriptor(uri, "r") ?: throw primaryErr
            try {
                if (afd.declaredLength < 0L) {
                    extractor.setDataSource(afd.fileDescriptor)
                } else {
                    extractor.setDataSource(afd.fileDescriptor, afd.startOffset, afd.declaredLength)
                }
                afd
            } catch (e: Exception) {
                try { afd.close() } catch (_: Exception) {}
                throw e
            }
        }
    }

    private fun resolveDisplayNameWithoutExt(uri: Uri): String {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c ->
                    if (c.moveToFirst()) {
                        val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) c.getString(idx)?.substringBeforeLast('.') else null
                    } else null
                } ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    private fun resolveFileExtension(uri: Uri): String {
        val displayName = try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c ->
                    if (c.moveToFirst()) {
                        val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) c.getString(idx) else null
                    } else null
                }
        } catch (_: Exception) {
            null
        }
        val candidate = displayName ?: uri.lastPathSegment.orEmpty()
        return candidate.substringAfterLast('.', "").lowercase()
    }

    fun readMetadata(videoUri: Uri): VideoMetadata {
        val retriever = MediaMetadataRetriever()
        var afd: AssetFileDescriptor? = null
        return try {
            try {
                retriever.setDataSource(context, videoUri)
            } catch (_: Exception) {
                afd = context.contentResolver.openAssetFileDescriptor(videoUri, "r")
                if (afd != null) {
                    if (afd.declaredLength < 0L) {
                        retriever.setDataSource(afd.fileDescriptor)
                    } else {
                        retriever.setDataSource(afd.fileDescriptor, afd.startOffset, afd.declaredLength)
                    }
                }
            }
            val rawWidth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1080
            val rawHeight = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 1920
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L

            val isSwapped = rotation == 90 || rotation == 270
            VideoMetadata(
                displayWidth = if (isSwapped) rawHeight else rawWidth,
                displayHeight = if (isSwapped) rawWidth else rawHeight,
                durationMs = durationMs,
                rotationDegrees = rotation
            )
        } catch (_: Exception) {
            VideoMetadata(displayWidth = 1080, displayHeight = 1920, durationMs = 0L, rotationDegrees = 0)
        } finally {
            try { retriever.release() } catch (_: Exception) {}
            try { afd?.close() } catch (_: Exception) {}
        }
    }

    suspend fun extract16kMonoAudio(
        videoUri: Uri,
        onProgress: (Float) -> Unit = {}
    ): ExtractedAudio = withContext(Dispatchers.IO) {
        val metadata = readMetadata(videoUri)
        val extractor = MediaExtractor()
        var afd: AssetFileDescriptor? = null
        var codec: MediaCodec? = null

        try {
            afd = attachExtractorDataSource(extractor, videoUri)

            var audioTrackIndex = -1
            var videoTrackIndex = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/") && audioTrackIndex == -1) {
                    audioTrackIndex = i
                    inputFormat = fmt
                } else if (mime.startsWith("video/") && videoTrackIndex == -1) {
                    videoTrackIndex = i
                }
            }

            if (audioTrackIndex == -1 || inputFormat == null) {
                throw IllegalStateException("این فایل هیچ ترک صوتی قابل تشخیصی ندارد.")
            }

            // Detect container timeline origin so silent intros or CapCut/InShot MP4 audio PTS offsets stay 100% in sync
            var firstVideoPtsUs = -1L
            if (videoTrackIndex != -1) {
                extractor.selectTrack(videoTrackIndex)
                firstVideoPtsUs = extractor.sampleTime
                extractor.unselectTrack(videoTrackIndex)
            }

            extractor.selectTrack(audioTrackIndex)
            val firstAudioPtsUs = extractor.sampleTime
            val timelineOriginUs = when {
                firstVideoPtsUs >= 0L && firstAudioPtsUs >= 0L -> min(firstVideoPtsUs, firstAudioPtsUs)
                firstAudioPtsUs >= 0L -> firstAudioPtsUs
                else -> 0L
            }

            val mime = inputFormat.getString(MediaFormat.KEY_MIME)
                ?: throw IllegalStateException("فرمت صوتی این فایل پشتیبانی نمی‌شود.")

            var decodedSampleRate = if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
            } else {
                48_000
            }
            var decodedChannels = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            } else {
                1
            }
            var pcmEncoding = if (inputFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                inputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else {
                AudioFormat.ENCODING_PCM_16BIT
            }
            val trackDurationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION)
            } else {
                metadata.durationMs * 1000L
            }

            // Dynamically growing float buffer for mono source samples (locked to presentationTimeUs)
            val monoChunks = ArrayList<FloatArray>(256)
            var totalMonoSamples = 0
            var totalSilenceInsertedSamples = 0
            val maxAllowedSilencePaddingSamples = decodedSampleRate * 120 // safety cap: 2 min total padding

            if (mime.equals(MediaFormat.MIMETYPE_AUDIO_RAW, ignoreCase = true)) {
                // Direct raw PCM (.wav) extraction — zero MediaCodec overhead or OEM raw-decoder bugs!
                val rawBuf = ByteBuffer.allocate(64 * 1024)
                while (true) {
                    if (!coroutineContext.isActive) {
                        throw CancellationException("استخراج صدا متوقف شد")
                    }
                    rawBuf.clear()
                    val sampleSize = extractor.readSampleData(rawBuf, 0)
                    if (sampleSize <= 0) break
                    val ptsUs = extractor.sampleTime.coerceAtLeast(0L)
                    rawBuf.limit(sampleSize)
                    rawBuf.position(0)
                    val mono = pcmBufferToMonoFloat(rawBuf, decodedChannels, pcmEncoding)
                    if (mono.isNotEmpty()) {
                        monoChunks.add(mono)
                        totalMonoSamples += mono.size
                    }
                    if (trackDurationUs > 0L) {
                        val relPts = (ptsUs - timelineOriginUs).coerceAtLeast(0L)
                        onProgress((relPts.toFloat() / trackDurationUs).coerceIn(0f, 0.92f))
                    }
                    extractor.advance()
                }
            } else {
                codec = MediaCodec.createDecoderByType(mime)
                codec.configure(inputFormat, null, null, 0)
                codec.start()

                val bufferInfo = MediaCodec.BufferInfo()
                var inputDone = false
                var outputDone = false
                var emptyPollCount = 0

                while (!outputDone) {
                    if (!coroutineContext.isActive) {
                        throw CancellationException("استخراج صدا متوقف شد")
                    }

                    if (!inputDone) {
                        val inputBufferIndex = codec.dequeueInputBuffer(10_000L)
                        if (inputBufferIndex >= 0) {
                            val inputBuffer = codec.getInputBuffer(inputBufferIndex)
                            if (inputBuffer != null) {
                                val sampleSize = extractor.readSampleData(inputBuffer, 0)
                                if (sampleSize < 0) {
                                    codec.queueInputBuffer(
                                        inputBufferIndex,
                                        0,
                                        0,
                                        0L,
                                        MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                    )
                                    inputDone = true
                                } else {
                                    val ptsUs = extractor.sampleTime.coerceAtLeast(0L)
                                    codec.queueInputBuffer(inputBufferIndex, 0, sampleSize, ptsUs, 0)
                                    extractor.advance()
                                    if (trackDurationUs > 0L) {
                                        val relPts = (ptsUs - timelineOriginUs).coerceAtLeast(0L)
                                        onProgress((relPts.toFloat() / trackDurationUs).coerceIn(0f, 0.92f))
                                    }
                                }
                            }
                        }
                    }

                    val outputIndex = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                    when {
                        outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            emptyPollCount = 0
                            val outFmt = codec.outputFormat
                            if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                decodedSampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
                            }
                            if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                decodedChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                            }
                            if (outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                                pcmEncoding = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                            }
                        }
                        outputIndex >= 0 -> {
                            emptyPollCount = 0
                            val outputBuffer = codec.getOutputBuffer(outputIndex)
                            if (outputBuffer != null && bufferInfo.size > 0) {
                                // Preserve real leading audio delay or mid-video MP4 edit gaps (>45ms) with exact zero padding
                                val relativePtsUs = (bufferInfo.presentationTimeUs - timelineOriginUs).coerceAtLeast(0L)
                                val expectedPtsUs = (totalMonoSamples.toLong() * 1_000_000L) / decodedSampleRate.coerceAtLeast(1)
                                val gapUs = relativePtsUs - expectedPtsUs
                                if (gapUs in 45_000L..30_000_000L) {
                                    val gapSamples = ((gapUs * decodedSampleRate) / 1_000_000L).toInt()
                                    if (gapSamples > 0 && totalSilenceInsertedSamples + gapSamples <= maxAllowedSilencePaddingSamples) {
                                        monoChunks.add(FloatArray(gapSamples))
                                        totalMonoSamples += gapSamples
                                        totalSilenceInsertedSamples += gapSamples
                                    }
                                }

                                outputBuffer.position(bufferInfo.offset)
                                outputBuffer.limit(bufferInfo.offset + bufferInfo.size)
                                val mono = pcmBufferToMonoFloat(outputBuffer, decodedChannels, pcmEncoding)
                                if (mono.isNotEmpty()) {
                                    monoChunks.add(mono)
                                    totalMonoSamples += mono.size
                                }
                            }
                            codec.releaseOutputBuffer(outputIndex, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                            }
                        }
                        else -> {
                            if (inputDone) {
                                emptyPollCount++
                                if (emptyPollCount > 250) {
                                    outputDone = true
                                }
                            }
                        }
                    }
                }
            }

            if (totalMonoSamples == 0) {
                throw IllegalStateException("صدایی در این فایل یافت نشد.")
            }

            // Concatenate decoded mono buffer
            val combinedMono = FloatArray(totalMonoSamples)
            var offset = 0
            for (chunk in monoChunks) {
                System.arraycopy(chunk, 0, combinedMono, offset, chunk.size)
                offset += chunk.size
            }

            // Resample to 16,000 Hz required by Whisper & Silero VAD
            val resampled = if (decodedSampleRate == TARGET_SAMPLE_RATE) {
                combinedMono
            } else {
                resampleLinear(combinedMono, decodedSampleRate, TARGET_SAMPLE_RATE)
            }

            // Enhance speech clarity: remove DC offset/rumble & normalize quiet recordings for peak Whisper accuracy
            val enhanced = enhanceSpeechForAsr(resampled)

            onProgress(1f)
            ExtractedAudio(samples16kMono = enhanced, metadata = metadata)
        } finally {
            try {
                codec?.stop()
                codec?.release()
            } catch (_: Exception) {
            }
            try {
                extractor.release()
            } catch (_: Exception) {
            }
            try {
                afd?.close()
            } catch (_: Exception) {
            }
        }
    }

    internal fun pcmBufferToMonoFloat(buffer: ByteBuffer, channels: Int, pcmEncoding: Int): FloatArray {
        val ch = channels.coerceAtLeast(1)
        val le = buffer.slice().order(ByteOrder.LITTLE_ENDIAN)
        return when (pcmEncoding) {
            AudioFormat.ENCODING_PCM_FLOAT -> {
                val floatBuf = le.asFloatBuffer()
                val frameCount = floatBuf.remaining() / ch
                if (frameCount <= 0) return FloatArray(0)
                val invCh = 1f / ch
                FloatArray(frameCount) {
                    var sum = 0f
                    for (c in 0 until ch) sum += floatBuf.get()
                    (sum * invCh).coerceIn(-1f, 1f)
                }
            }
            AudioFormat.ENCODING_PCM_8BIT -> {
                val frameCount = le.remaining() / ch
                if (frameCount <= 0) return FloatArray(0)
                val invScale = 1f / (128f * ch)
                FloatArray(frameCount) {
                    var sum = 0f
                    for (c in 0 until ch) sum += ((le.get().toInt() and 0xFF) - 128).toFloat()
                    (sum * invScale).coerceIn(-1f, 1f)
                }
            }
            PCM_24BIT_PACKED -> {
                val bytesPerFrame = ch * 3
                val frameCount = le.remaining() / bytesPerFrame
                if (frameCount <= 0) return FloatArray(0)
                val invScale = 1f / (8_388_608f * ch)
                FloatArray(frameCount) {
                    var sum = 0f
                    for (c in 0 until ch) {
                        val b0 = le.get().toInt() and 0xFF
                        val b1 = le.get().toInt() and 0xFF
                        val b2 = le.get().toInt() // signed high byte
                        val sample24 = (b2 shl 16) or (b1 shl 8) or b0
                        sum += sample24.toFloat()
                    }
                    (sum * invScale).coerceIn(-1f, 1f)
                }
            }
            PCM_32BIT -> {
                val intBuf = le.asIntBuffer()
                val frameCount = intBuf.remaining() / ch
                if (frameCount <= 0) return FloatArray(0)
                val invScale = 1.0 / (2_147_483_648.0 * ch)
                FloatArray(frameCount) {
                    var sum = 0.0
                    for (c in 0 until ch) sum += intBuf.get().toDouble()
                    (sum * invScale).toFloat().coerceIn(-1f, 1f)
                }
            }
            else -> {
                val shortBuf = le.asShortBuffer()
                val frameCount = shortBuf.remaining() / ch
                if (frameCount <= 0) return FloatArray(0)
                val invScale = 1f / (32768f * ch)
                FloatArray(frameCount) {
                    var sum = 0f
                    for (c in 0 until ch) sum += shortBuf.get().toFloat()
                    (sum * invScale).coerceIn(-1f, 1f)
                }
            }
        }
    }

    private fun resampleLinear(input: FloatArray, srcRate: Int, dstRate: Int): FloatArray {
        if (input.isEmpty() || srcRate <= 0 || srcRate == dstRate) return input
        val ratio = srcRate.toDouble() / dstRate.toDouble()
        val outLen = (input.size / ratio).toInt().coerceAtLeast(1)
        val output = FloatArray(outLen)
        val maxIdx = input.size - 1

        if (ratio > 1.05) {
            // Anti-aliased box-averaged downsampling (prevents 8kHz+ cymbals/hiss aliasing onto Persian sibilants)
            val halfWindow = ratio * 0.5
            for (i in 0 until outLen) {
                val center = i * ratio
                val start = (center - halfWindow).toInt().coerceIn(0, maxIdx)
                val end = (center + halfWindow).toInt().coerceIn(start, maxIdx)
                var sum = 0f
                for (k in start..end) {
                    sum += input[k]
                }
                output[i] = sum / (end - start + 1)
            }
        } else {
            for (i in 0 until outLen) {
                val srcPos = i * ratio
                val idx0 = srcPos.toInt().coerceIn(0, maxIdx)
                val idx1 = min(idx0 + 1, maxIdx)
                val frac = (srcPos - idx0).toFloat()
                output[i] = input[idx0] * (1f - frac) + input[idx1] * frac
            }
        }
        return output
    }

    companion object {
        const val TARGET_SAMPLE_RATE = 16_000
        // AudioFormat.ENCODING_PCM_24BIT_PACKED (API 31+) & ENCODING_PCM_32BIT (API 31+) numeric constants
        const val PCM_24BIT_PACKED = 21
        const val PCM_32BIT = 22
        private val VIDEO_EXTENSIONS = setOf("mp4", "mov", "mkv", "webm", "m4v", "avi", "3gp", "3gpp", "ts", "mts", "flv")
        private val AUDIO_EXTENSIONS = setOf("m4a", "mp3", "wav", "ogg", "opus", "aac", "flac", "amr", "3ga", "wma", "oga", "caf")

        /**
         * First-order ~60Hz high-pass filter (removes DC offset & wind/mic rumble) + gentle RMS
         * loudness normalization (-18 dBFS target) with soft peak protection so quiet mobile
         * videos achieve significantly higher Persian ASR & VAD accuracy.
         */
        fun enhanceSpeechForAsr(samples: FloatArray): FloatArray {
            if (samples.isEmpty()) return samples
            val out = FloatArray(samples.size)

            // 1. High-pass filter (~60Hz @ 16kHz, alpha = 0.977)
            val alpha = 0.977f
            var prevIn = 0f
            var prevOut = 0f
            var sumSq = 0.0
            var peak = 0f
            for (i in samples.indices) {
                val x = samples[i]
                val y = alpha * (prevOut + x - prevIn)
                prevIn = x
                prevOut = y
                out[i] = y
                sumSq += (y * y).toDouble()
                val absY = kotlin.math.abs(y)
                if (absY > peak) peak = absY
            }

            // 2. RMS loudness normalization (only boost meaningful speech, never amplify pure digital silence)
            val rms = kotlin.math.sqrt(sumSq / samples.size).toFloat()
            if (rms > 0.002f && peak > 0.01f) {
                val targetRms = 0.125f // ~ -18 dBFS
                val desiredGain = (targetRms / rms).coerceIn(0.6f, 6.0f)
                val maxSafeGain = 0.96f / peak
                val gain = kotlin.math.min(desiredGain, maxSafeGain)
                if (kotlin.math.abs(gain - 1f) > 0.05f) {
                    for (i in out.indices) {
                        out[i] = (out[i] * gain).coerceIn(-1f, 1f)
                    }
                }
            }
            return out
        }
    }
}
