package ir.zirnevis.app.engine.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.OverlaySettings
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultAssetLoaderFactory
import androidx.media3.transformer.DefaultDecoderFactory
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import ir.zirnevis.app.engine.audio.VideoAudioExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Pure Android Audiogram / Voice-to-Reels generator:
 * Turns any voice note or podcast audio (.mp3, .m4a, .wav, .ogg) + optional cover photo into a
 * sleek 1080x1920 MP4 video with a live glowing audio waveform synced to real vocal amplitude!
 */
class AudiogramGenerator(
    private val context: Context,
    private val audioExtractor: VideoAudioExtractor
) {

    @OptIn(UnstableApi::class)
    suspend fun generateAudiogramVideo(
        audioUri: Uri,
        coverImageUri: Uri?,
        onProgress: (Float) -> Unit
    ): Uri {
        val (rmsEnvelope, durationMs) = withContext(Dispatchers.IO) {
            onProgress(0.08f)
            val extracted = audioExtractor.extract16kMonoAudio(audioUri)
            val samples = extracted.samples16kMono
            val durMs = ((samples.size / 16_000.0) * 1000.0).toLong().coerceAtLeast(1_500L)
            val binsPerSec = 30
            val totalBins = ((durMs / 1000.0) * binsPerSec).toInt().coerceAtLeast(1)
            val samplesPerBin = (samples.size / totalBins).coerceAtLeast(1)
            val env = FloatArray(totalBins) { b ->
                val start = b * samplesPerBin
                val end = min(samples.size, start + samplesPerBin)
                var sum = 0.0
                for (i in start until end) sum += (samples[i] * samples[i]).toDouble()
                val rms = sqrt(sum / max(1, end - start)).toFloat()
                (rms * 3.8f).coerceIn(0.06f, 1.0f)
            }
            env to durMs
        }

        val bgImageFile = withContext(Dispatchers.IO) {
            onProgress(0.18f)
            buildCoverCanvasPng(coverImageUri)
        }

        val audiogramsDir = File(context.filesDir, "audiograms").apply { mkdirs() }
        val outMp4 = File(audiogramsDir, "podcast_reel_${System.currentTimeMillis()}.mp4")

        val waveformOverlay = WaveformBitmapOverlay(
            rmsEnvelope = rmsEnvelope,
            binsPerSecond = 30,
            targetW = OUT_W,
            targetH = OUT_H
        )

        val coverMediaItem = MediaItem.Builder()
            .setUri(Uri.fromFile(bgImageFile))
            .setMimeType(MimeTypes.IMAGE_PNG)
            .setImageDurationMs(durationMs)
            .build()
        val imageEdited = EditedMediaItem.Builder(coverMediaItem)
            .setDurationUs(durationMs * 1000L)
            .setFrameRate(30)
            .setEffects(
                Effects(
                    emptyList(),
                    listOf(
                        Presentation.createForWidthAndHeight(OUT_W, OUT_H, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP),
                        OverlayEffect(listOf(waveformOverlay))
                    )
                )
            )
            .build()

        val audioEdited = EditedMediaItem.Builder(MediaItem.fromUri(audioUri))
            .setRemoveVideo(true)
            .build()

        val composition = Composition.Builder(
            listOf(
                EditedMediaItemSequence.Builder(imageEdited).build(),
                EditedMediaItemSequence.Builder(audioEdited).build()
            )
        ).build()

        try {
            withContext(Dispatchers.Main) {
                suspendCancellableCoroutine { cont ->
                    val mainHandler = Handler(Looper.getMainLooper())
                    val holder = ProgressHolder()
                    var poll: Runnable? = null

                    val decoderFactory = DefaultDecoderFactory.Builder(context)
                        .setEnableDecoderFallback(true)
                        .setShouldConfigureOperatingRate(false)
                        .build()
                    val assetLoaderFactory = DefaultAssetLoaderFactory(context, decoderFactory, Clock.DEFAULT)
                    val encoderFactory = DefaultEncoderFactory.Builder(context)
                        .setEnableFallback(true)
                        .build()

                    val transformer = Transformer.Builder(context)
                        .setAssetLoaderFactory(assetLoaderFactory)
                        .setEncoderFactory(encoderFactory)
                        .setVideoMimeType(MimeTypes.VIDEO_H264)
                        .setAudioMimeType(MimeTypes.AUDIO_AAC)
                        .addListener(object : Transformer.Listener {
                            override fun onCompleted(c: Composition, r: ExportResult) {
                                poll?.let { mainHandler.removeCallbacks(it) }
                                onProgress(1f)
                                if (cont.isActive) cont.resume(Unit)
                            }

                            override fun onError(c: Composition, r: ExportResult, e: ExportException) {
                                poll?.let { mainHandler.removeCallbacks(it) }
                                if (cont.isActive) {
                                    cont.resumeWithException(
                                        IllegalStateException("خطا در ساخت ویدیو از فایل صوتی: ${e.localizedMessage ?: e.errorCodeName}", e)
                                    )
                                }
                            }
                        })
                        .build()

                    poll = object : Runnable {
                        override fun run() {
                            if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                                onProgress(0.20f + (holder.progress / 100f) * 0.78f)
                            }
                            if (cont.isActive) mainHandler.postDelayed(this, 120L)
                        }
                    }

                    cont.invokeOnCancellation {
                        poll?.let { mainHandler.removeCallbacks(it) }
                        mainHandler.post { try { transformer.cancel() } catch (_: Exception) {} }
                    }

                    transformer.start(composition, outMp4.absolutePath)
                    mainHandler.post(poll)
                }
            }
        } finally {
            try {
                bgImageFile.delete()
            } catch (_: Exception) {
            }
        }
        return Uri.fromFile(outMp4)
    }

    private fun buildCoverCanvasPng(coverUri: Uri?): File {
        val bmp = Bitmap.createBitmap(OUT_W, OUT_H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        bgPaint.shader = LinearGradient(
            0f, 0f, OUT_W.toFloat(), OUT_H.toFloat(),
            intArrayOf(0xFF0E0B1A.toInt(), 0xFF1A1026.toInt(), 0xFF090B12.toInt()),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, OUT_W.toFloat(), OUT_H.toFloat(), bgPaint)

        if (coverUri != null) {
            try {
                // First measure dimensions so 50MP camera cover images never trigger OOM!
                val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(coverUri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, boundsOpts)
                }
                var sampleSize = 1
                while (boundsOpts.outWidth / sampleSize > OUT_H || boundsOpts.outHeight / sampleSize > OUT_H) {
                    sampleSize *= 2
                }
                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                context.contentResolver.openInputStream(coverUri)?.use { stream ->
                    val decoded = BitmapFactory.decodeStream(stream, null, decodeOpts)
                    if (decoded != null) {
                        val scale = max(OUT_W.toFloat() / decoded.width, OUT_H.toFloat() / decoded.height)
                        val drawW = decoded.width * scale
                        val drawH = decoded.height * scale
                        val left = (OUT_W - drawW) / 2f
                        val top = (OUT_H - drawH) / 2f
                        canvas.drawBitmap(decoded, null, RectF(left, top, left + drawW, top + drawH), null)
                        decoded.recycle()

                        // Subtle cinematic dark scrim so waveform & Persian captions stay crisp
                        val scrim = Paint().apply {
                            shader = LinearGradient(
                                0f, 0f, 0f, OUT_H.toFloat(),
                                intArrayOf(0x66000000, 0x44000000, 0xCC06070B.toInt()),
                                null,
                                Shader.TileMode.CLAMP
                            )
                        }
                        canvas.drawRect(0f, 0f, OUT_W.toFloat(), OUT_H.toFloat(), scrim)
                    }
                }
            } catch (_: Exception) {
            }
        }

        val tmpPng = File(context.cacheDir, "audiogram_cover_${System.currentTimeMillis()}.png")
        FileOutputStream(tmpPng).use { bmp.compress(Bitmap.CompressFormat.PNG, 95, it) }
        bmp.recycle()
        return tmpPng
    }

    @OptIn(UnstableApi::class)
    private class WaveformBitmapOverlay(
        private val rmsEnvelope: FloatArray,
        private val binsPerSecond: Int,
        private val targetW: Int,
        private val targetH: Int
    ) : BitmapOverlay() {

        private val bmpA = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        private val bmpB = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        private val cA = Canvas(bmpA)
        private val cB = Canvas(bmpB)
        private var toggle = false

        private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                targetW * 0.12f, 0f, targetW * 0.88f, 0f,
                intArrayOf(0xFFFF5733.toInt(), 0xFFFFD43B.toInt(), 0xFFFF2E7E.toInt()),
                null,
                Shader.TileMode.CLAMP
            )
        }
        private val settings = OverlaySettings.Builder().setAlphaScale(1f).build()

        override fun getBitmap(presentationTimeUs: Long): Bitmap {
            toggle = !toggle
            val bmp = if (toggle) bmpA else bmpB
            val canvas = if (toggle) cA else cB
            canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)

            val centerIdx = ((presentationTimeUs / 1_000_000.0) * binsPerSecond).toInt()
                .coerceIn(0, rmsEnvelope.lastIndex)

            val barCount = 31
            val halfBars = barCount / 2
            val totalW = targetW * 0.76f
            val step = totalW / barCount
            val barW = step * 0.56f
            val startX = (targetW - totalW) * 0.5f
            val centerY = targetH * 0.42f
            val maxBarH = targetH * 0.14f

            for (i in 0 until barCount) {
                val offset = i - halfBars
                val envIdx = (centerIdx + offset).coerceIn(0, rmsEnvelope.lastIndex)
                val distWeight = 1f - (kotlin.math.abs(offset).toFloat() / (halfBars + 2f)) * 0.45f
                val amp = (rmsEnvelope[envIdx] * distWeight).coerceIn(0.08f, 1.0f)
                val barH = (amp * maxBarH).coerceAtLeast(16f)
                val left = startX + i * step
                val rect = RectF(left, centerY - barH * 0.5f, left + barW, centerY + barH * 0.5f)
                canvas.drawRoundRect(rect, barW * 0.5f, barW * 0.5f, barPaint)
            }

            return bmp
        }

        override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings = settings

        override fun release() {
            super.release()
            if (!bmpA.isRecycled) bmpA.recycle()
            if (!bmpB.isRecycled) bmpB.recycle()
        }
    }

    companion object {
        private const val OUT_W = 1080
        private const val OUT_H = 1920
    }
}
