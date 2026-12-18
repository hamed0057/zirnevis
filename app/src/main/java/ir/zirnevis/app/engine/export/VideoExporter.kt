package ir.zirnevis.app.engine.export

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.core.content.FileProvider
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Clock
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Crop
import androidx.media3.effect.GaussianBlur
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.OverlaySettings
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.VideoCompositorSettings
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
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
import ir.zirnevis.app.domain.model.ExportAspectRatio
import ir.zirnevis.app.domain.model.ExportMode
import ir.zirnevis.app.domain.model.ExportQuality
import ir.zirnevis.app.domain.model.FrameFitMode
import ir.zirnevis.app.domain.model.ProjectData
import ir.zirnevis.app.domain.model.SubtitleCue
import ir.zirnevis.app.domain.text.SrtFormatter
import ir.zirnevis.app.engine.renderer.PersianFontRegistry
import ir.zirnevis.app.engine.renderer.SubtitleCanvasRenderer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

data class ExportedVideoResult(
    val shareUri: Uri,
    val galleryUri: Uri?,
    val localFile: File,
    val displayName: String,
    val outputWidth: Int,
    val outputHeight: Int,
    val exportMode: ExportMode
)

/**
 * Resilient hardware-accelerated H.264/AAC MP4 exporter engineered for 4K HEVC, rotated portrait
 * camera recordings, HDR10+, audio-only overlays, and low-RAM Android devices:
 *  - Disables aggressive KEY_OPERATING_RATE on VideoDecoder (eliminates 4K HEVC CodecException!)
 *  - Enables automatic Media3 decoder fallback AND encoder fallback
 *  - Caps SubtitleBitmapOverlay RAM to 1080p short-side (4x lower RAM on 4K videos with sharp GL scaling)
 *  - Automatic 3-tier fallback (Requested -> 1080p HDR-to-SDR -> 720p compatible) so export succeeds reliably!
 */
class VideoExporter(
    private val context: Context,
    private val fontRegistry: PersianFontRegistry
) {

    @OptIn(UnstableApi::class)
    suspend fun exportBurnedVideo(
        project: ProjectData,
        quality: ExportQuality,
        exportMode: ExportMode = ExportMode.BURNED_VIDEO,
        onProgress: (Float) -> Unit
    ): ExportedVideoResult {
        val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
        pruneOldCacheExports(exportsDir)
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val safeTitle = sanitizeFileName(project.title).ifBlank { "Zirnevis" }

        var (actualW, actualH) = computeOutputDimensions(
            srcWidth = project.videoWidth,
            srcHeight = project.videoHeight,
            aspectRatio = project.aspectRatio,
            quality = quality
        )

        val modeTag = when (exportMode) {
            ExportMode.GREEN_SCREEN -> "greenscreen"
            ExportMode.BLACK_SCREEN -> "blackscreen"
            ExportMode.BURNED_VIDEO -> if (quality == ExportQuality.ORIGINAL) "orig" else "${quality.shortSidePx}p"
        }
        val outFile = File(exportsDir, "${safeTitle}_${modeTag}_$stamp.mp4")
        if (outFile.exists()) outFile.delete()

        if (project.isAudioOnly) {
            try {
                runAudioOnlyOverlayExport(project, exportMode, actualW, actualH, outFile, onProgress)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                // Safe 720p retry for low-memory SoCs
                if (outFile.exists()) outFile.delete()
                val (w720, h720) = computeOutputDimensions(project.videoWidth, project.videoHeight, project.aspectRatio, ExportQuality.HD_720P)
                actualW = w720
                actualH = h720
                runAudioOnlyOverlayExport(project, exportMode, actualW, actualH, outFile, onProgress)
            }
        } else {
            val useBlurBg = exportMode == ExportMode.BURNED_VIDEO &&
                project.aspectRatio != ExportAspectRatio.ORIGINAL &&
                project.frameFitMode == FrameFitMode.BLUR_BG

            var succeeded = false
            var lastError: Throwable? = null

            // Tier 1: Requested resolution & framing (Blur BG if enabled; single-stream otherwise)
            try {
                if (useBlurBg) {
                    runBlurBgComposition(project, actualW, actualH, outFile, onProgress)
                } else {
                    runSingleStreamExport(
                        project = project,
                        quality = quality,
                        exportMode = exportMode,
                        targetW = actualW,
                        targetH = actualH,
                        hdrMode = Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL,
                        forceScalePresentation = false,
                        outFile = outFile,
                        onProgress = onProgress
                    )
                }
                succeeded = true
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                lastError = e
                if (outFile.exists()) outFile.delete()
            }

            // Tier 2: Crisp 1080p Single-Stream Fallback (handles 4K H.264 portrait limits & dual-decoder limits!)
            if (!succeeded) {
                try {
                    val (w1080, h1080) = computeOutputDimensions(
                        srcWidth = project.videoWidth,
                        srcHeight = project.videoHeight,
                        aspectRatio = project.aspectRatio,
                        quality = ExportQuality.FULL_HD_1080P
                    )
                    actualW = w1080
                    actualH = h1080
                    runSingleStreamExport(
                        project = project,
                        quality = ExportQuality.FULL_HD_1080P,
                        exportMode = exportMode,
                        targetW = actualW,
                        targetH = actualH,
                        hdrMode = Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL,
                        forceScalePresentation = true,
                        outFile = outFile,
                        onProgress = onProgress
                    )
                    succeeded = true
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    lastError = e
                    if (outFile.exists()) outFile.delete()
                }
            }

            // Tier 3: Ultra-Compatible 720p Fallback (handles exotic 10-bit HDR / strict SoC encoders)
            if (!succeeded) {
                try {
                    val (w720, h720) = computeOutputDimensions(
                        srcWidth = project.videoWidth,
                        srcHeight = project.videoHeight,
                        aspectRatio = project.aspectRatio,
                        quality = ExportQuality.HD_720P
                    )
                    actualW = w720
                    actualH = h720
                    runSingleStreamExport(
                        project = project,
                        quality = ExportQuality.HD_720P,
                        exportMode = exportMode,
                        targetW = actualW,
                        targetH = actualH,
                        hdrMode = Composition.HDR_MODE_EXPERIMENTAL_FORCE_INTERPRET_HDR_AS_SDR,
                        forceScalePresentation = true,
                        preferSoftwareVideoDecoder = true,
                        enableVfrGapFill = false,
                        outFile = outFile,
                        onProgress = onProgress
                    )
                    succeeded = true
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    lastError = e
                    if (outFile.exists()) outFile.delete()
                }
            }

            if (!succeeded) {
                throw IllegalStateException(
                    buildFriendlyExportError(lastError),
                    lastError
                )
            }
        }

        val finalFileName = "${safeTitle}_${actualW}x${actualH}_${modeTag}_$stamp.mp4"
        val galleryUri = withContext(Dispatchers.IO) {
            saveVideoToGallery(outFile, finalFileName)
        }
        val shareUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            outFile
        )

        return ExportedVideoResult(
            shareUri = shareUri,
            galleryUri = galleryUri,
            localFile = outFile,
            displayName = finalFileName,
            outputWidth = actualW,
            outputHeight = actualH,
            exportMode = exportMode
        )
    }

    @OptIn(UnstableApi::class)
    private suspend fun runSingleStreamExport(
        project: ProjectData,
        quality: ExportQuality,
        exportMode: ExportMode,
        targetW: Int,
        targetH: Int,
        hdrMode: Int,
        forceScalePresentation: Boolean,
        preferSoftwareVideoDecoder: Boolean = false,
        enableVfrGapFill: Boolean = true,
        outFile: File,
        onProgress: (Float) -> Unit
    ) {
        val (ovW, ovH) = computeSafeOverlayDimensions(targetW, targetH)
        val exportCues = buildTrimmedCues(project)
        val solidBg = when (exportMode) {
            ExportMode.GREEN_SCREEN -> SubtitleBitmapOverlay.CHROMA_GREEN
            ExportMode.BLACK_SCREEN -> SubtitleBitmapOverlay.PURE_BLACK
            ExportMode.BURNED_VIDEO -> null
        }
        val overlay = SubtitleBitmapOverlay(
            renderer = SubtitleCanvasRenderer(fontRegistry),
            cues = exportCues,
            styleConfig = project.styleConfig,
            targetWidth = ovW,
            targetHeight = ovH,
            solidBackgroundColor = solidBg
        )

        val hasZoom = exportMode == ExportMode.BURNED_VIDEO && project.videoZoom.coerceIn(1.0f, 1.8f) > 1.01f
        val needsPresentation = forceScalePresentation || hasZoom || !(project.aspectRatio == ExportAspectRatio.ORIGINAL &&
            quality == ExportQuality.ORIGINAL &&
            targetW == project.videoWidth &&
            targetH == project.videoHeight)

        val layoutMode = when (project.frameFitMode) {
            FrameFitMode.CROP_FILL -> Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
            FrameFitMode.FIT, FrameFitMode.BLUR_BG -> Presentation.LAYOUT_SCALE_TO_FIT
        }

        val startMs = if (project.isTrimmed()) project.trimStartMs.coerceAtLeast(0L) else 0L
        val endMs = if (project.isTrimmed()) project.effectiveTrimEndMs() else project.durationMs
        val exportDurationUs = (endMs - startMs).coerceAtLeast(500L) * 1_000L

        val videoEffects = mutableListOf<Effect>()
        if (exportMode == ExportMode.BURNED_VIDEO) {
            videoEffects.addAll(buildZoomAndMirrorEffects(project))
        }
        if (needsPresentation) {
            videoEffects.add(Presentation.createForWidthAndHeight(targetW, targetH, layoutMode))
        }
        if (enableVfrGapFill) {
            videoEffects.add(VfrGapFillerEffect(targetFps = 30f, expectedDurationUs = exportDurationUs))
        }
        videoEffects.add(OverlayEffect(listOf(overlay)))

        val editedItem = EditedMediaItem.Builder(buildSourceMediaItem(project))
            .setEffects(Effects(emptyList(), videoEffects))
            .build()

        val composition = Composition.Builder(listOf(EditedMediaItemSequence.Builder(editedItem).build()))
            .setHdrMode(hdrMode)
            .build()

        executeTransformer(
            outFile = outFile,
            preferSoftwareVideoDecoder = preferSoftwareVideoDecoder,
            onProgress = onProgress
        ) { transformer ->
            transformer.start(composition, outFile.absolutePath)
        }
    }

    @OptIn(UnstableApi::class)
    private suspend fun runBlurBgComposition(
        project: ProjectData,
        targetW: Int,
        targetH: Int,
        outFile: File,
        onProgress: (Float) -> Unit
    ) {
        val mediaItem = buildSourceMediaItem(project)

        // Cap Blur BG dual-decode composition to 1080p max short side so 4K cameras never exhaust hardware decoders
        val (safeW, safeH) = if (min(targetW, targetH) > 1080) {
            computeOutputDimensions(project.videoWidth, project.videoHeight, project.aspectRatio, ExportQuality.FULL_HD_1080P)
        } else {
            targetW to targetH
        }

        val srcW = project.videoWidth.coerceAtLeast(16).toFloat()
        val srcH = project.videoHeight.coerceAtLeast(16).toFloat()
        val scaleToFit = min(safeW / srcW, safeH / srcH)
        val fgW = toEven((srcW * scaleToFit).roundToInt())
        val fgH = toEven((srcH * scaleToFit).roundToInt())

        val fgEffects = mutableListOf<Effect>()
        fgEffects.addAll(buildZoomAndMirrorEffects(project))
        fgEffects.add(Presentation.createForWidthAndHeight(fgW, fgH, Presentation.LAYOUT_SCALE_TO_FIT))

        val fgItem = EditedMediaItem.Builder(mediaItem)
            .setEffects(Effects(emptyList(), fgEffects))
            .build()

        val blurSigma = project.blurBgRadius.coerceIn(8f, 36f)
        val bgItem = EditedMediaItem.Builder(mediaItem)
            .setRemoveAudio(true)
            .setEffects(
                Effects(
                    emptyList(),
                    listOf(
                        Presentation.createForWidthAndHeight(
                            safeW,
                            safeH,
                            Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
                        ),
                        GaussianBlur(blurSigma)
                    )
                )
            )
            .build()

        val (ovW, ovH) = computeSafeOverlayDimensions(safeW, safeH)
        val subtitleOverlay = SubtitleBitmapOverlay(
            renderer = SubtitleCanvasRenderer(fontRegistry),
            cues = buildTrimmedCues(project),
            styleConfig = project.styleConfig,
            targetWidth = ovW,
            targetHeight = ovH,
            solidBackgroundColor = null
        )

        val compositorSettings = object : VideoCompositorSettings {
            override fun getOutputSize(inputSizes: List<Size>): Size = Size(safeW, safeH)
            override fun getOverlaySettings(inputId: Int, presentationTimeUs: Long): OverlaySettings {
                return OverlaySettings.Builder().build()
            }
        }

        val startMs = if (project.isTrimmed()) project.trimStartMs.coerceAtLeast(0L) else 0L
        val endMs = if (project.isTrimmed()) project.effectiveTrimEndMs() else project.durationMs
        val exportDurationUs = (endMs - startMs).coerceAtLeast(500L) * 1_000L

        val composition = Composition.Builder(
            listOf(
                EditedMediaItemSequence.Builder(fgItem).build(),
                EditedMediaItemSequence.Builder(bgItem).build()
            )
        )
            .setVideoCompositorSettings(compositorSettings)
            .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
            .setEffects(
                Effects(
                    emptyList(),
                    listOf(
                        VfrGapFillerEffect(targetFps = 30f, expectedDurationUs = exportDurationUs),
                        OverlayEffect(listOf(subtitleOverlay))
                    )
                )
            )
            .build()

        executeTransformer(
            outFile = outFile,
            preferSoftwareVideoDecoder = false,
            onProgress = onProgress
        ) { transformer ->
            transformer.start(composition, outFile.absolutePath)
        }
    }

    /**
     * Renders a crisp 30fps Green-Screen (#00FF00) or Black-Screen (#000000) animated Persian
     * subtitle MP4 directly synced to an audio-only project (ready for CapCut, InShot, Premiere, VN!).
     */
    @OptIn(UnstableApi::class)
    private suspend fun runAudioOnlyOverlayExport(
        project: ProjectData,
        exportMode: ExportMode,
        targetW: Int,
        targetH: Int,
        outFile: File,
        onProgress: (Float) -> Unit
    ) {
        val bgColor = if (exportMode == ExportMode.BLACK_SCREEN) {
            SubtitleBitmapOverlay.PURE_BLACK
        } else {
            SubtitleBitmapOverlay.CHROMA_GREEN
        }
        val solidPng = withContext(Dispatchers.IO) {
            val tmp = File(context.cacheDir, "overlay_bg_${System.currentTimeMillis()}.png")
            val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(bgColor) }
            FileOutputStream(tmp).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
            tmp
        }

        try {
            val startMs = if (project.isTrimmed()) project.trimStartMs.coerceAtLeast(0L) else 0L
            val endMs = if (project.isTrimmed()) project.effectiveTrimEndMs() else project.durationMs
            val exportDurationMs = (endMs - startMs).coerceAtLeast(1_000L)

            val (ovW, ovH) = computeSafeOverlayDimensions(targetW, targetH)
            val subtitleOverlay = SubtitleBitmapOverlay(
                renderer = SubtitleCanvasRenderer(fontRegistry),
                cues = buildTrimmedCues(project),
                styleConfig = project.styleConfig,
                targetWidth = ovW,
                targetHeight = ovH,
                solidBackgroundColor = bgColor
            )

            val imageMediaItem = MediaItem.Builder()
                .setUri(Uri.fromFile(solidPng))
                .setMimeType(MimeTypes.IMAGE_PNG)
                .setImageDurationMs(exportDurationMs)
                .build()
            val imageEdited = EditedMediaItem.Builder(imageMediaItem)
                .setDurationUs(exportDurationMs * 1_000L)
                .setFrameRate(30)
                .setEffects(
                    Effects(
                        emptyList(),
                        listOf(
                            Presentation.createForWidthAndHeight(targetW, targetH, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP),
                            OverlayEffect(listOf(subtitleOverlay))
                        )
                    )
                )
                .build()

            val audioEdited = EditedMediaItem.Builder(buildSourceMediaItem(project))
                .setRemoveVideo(true)
                .build()

            val composition = Composition.Builder(
                listOf(
                    EditedMediaItemSequence.Builder(imageEdited).build(),
                    EditedMediaItemSequence.Builder(audioEdited).build()
                )
            ).build()

            executeTransformer(
                outFile = outFile,
                preferSoftwareVideoDecoder = false,
                onProgress = onProgress
            ) { transformer ->
                transformer.start(composition, outFile.absolutePath)
            }
        } finally {
            try {
                solidPng.delete()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Media3-verified zoom & horizontal mirror effects:
     * - Horizontal mirror uses ScaleAndRotateTransformation(-1f, 1f) (preserves exact texture size).
     * - Video zoom uses Crop(-1/zoom, 1/zoom, -1/zoom, 1/zoom) so Presentation actually zooms in
     *   instead of expanding & shrinking back!
     */
    @OptIn(UnstableApi::class)
    private fun buildZoomAndMirrorEffects(project: ProjectData): List<Effect> {
        val effects = mutableListOf<Effect>()
        if (project.mirrorVideoHorizontally) {
            effects.add(
                ScaleAndRotateTransformation.Builder()
                    .setScale(-1f, 1f)
                    .build()
            )
        }
        val zoom = project.videoZoom.coerceIn(1.0f, 1.8f)
        if (zoom > 1.01f) {
            val halfSpan = (1f / zoom).coerceIn(0.5f, 0.99f)
            effects.add(Crop(-halfSpan, halfSpan, -halfSpan, halfSpan))
        }
        return effects
    }

    @OptIn(UnstableApi::class)
    private suspend fun executeTransformer(
        outFile: File,
        preferSoftwareVideoDecoder: Boolean = false,
        onProgress: (Float) -> Unit,
        starter: (Transformer) -> Unit
    ) {
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val mainHandler = Handler(Looper.getMainLooper())
                val progressHolder = ProgressHolder()
                var pollRunnable: Runnable? = null

                // CRITICAL: setShouldConfigureOperatingRate(false) + setEnableDecoderFallback(true)
                // eliminates 4K HEVC VideoDecoder CodecException on Snapdragon/Exynos/MediaTek phones!
                val codecSelector = if (preferSoftwareVideoDecoder) {
                    MediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
                        val all = MediaCodecSelector.DEFAULT.getDecoderInfos(
                            mimeType,
                            requiresSecureDecoder,
                            requiresTunnelingDecoder
                        )
                        if (mimeType.startsWith("video/")) {
                            all.sortedByDescending { it.softwareOnly || !it.hardwareAccelerated }
                        } else {
                            all
                        }
                    }
                } else {
                    MediaCodecSelector.DEFAULT
                }

                val decoderFactory = DefaultDecoderFactory.Builder(context)
                    .setEnableDecoderFallback(true)
                    .setShouldConfigureOperatingRate(false)
                    .setMediaCodecSelector(codecSelector)
                    .build()
                val assetLoaderFactory = DefaultAssetLoaderFactory(
                    context,
                    decoderFactory,
                    Clock.DEFAULT
                )
                val encoderFactory = DefaultEncoderFactory.Builder(context)
                    .setEnableFallback(true)
                    .build()

                val transformer = Transformer.Builder(context)
                    .setAssetLoaderFactory(assetLoaderFactory)
                    .setEncoderFactory(encoderFactory)
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            pollRunnable?.let { mainHandler.removeCallbacks(it) }
                            onProgress(1f)
                            if (cont.isActive) cont.resume(Unit)
                        }

                        override fun onError(
                            composition: Composition,
                            exportResult: ExportResult,
                            exportException: ExportException
                        ) {
                            pollRunnable?.let { mainHandler.removeCallbacks(it) }
                            if (cont.isActive) {
                                cont.resumeWithException(exportException)
                            }
                        }
                    })
                    .build()

                pollRunnable = object : Runnable {
                    override fun run() {
                        val state = transformer.getProgress(progressHolder)
                        if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                            onProgress((progressHolder.progress / 100f).coerceIn(0f, 0.98f))
                        }
                        if (cont.isActive) {
                            mainHandler.postDelayed(this, 120L)
                        }
                    }
                }

                cont.invokeOnCancellation {
                    pollRunnable?.let { mainHandler.removeCallbacks(it) }
                    mainHandler.post {
                        try {
                            transformer.cancel()
                        } catch (_: Exception) {
                        }
                    }
                }

                starter(transformer)
                mainHandler.post(pollRunnable)
            }
        }
    }

    private fun buildFriendlyExportError(err: Throwable?): String {
        val raw = err?.localizedMessage.orEmpty()
        return when {
            raw.contains("Codec", ignoreCase = true) || raw.contains("Decoder", ignoreCase = true) ->
                "کدک سخت‌افزاری گوشی در رندر این ویدیو به خطا خورد. لطفاً کیفیت ۷۲۰p یا ۱۰۸۰p را انتخاب کنید و دوباره تلاش کنید."
            raw.contains("space", ignoreCase = true) || raw.contains("ENOSPC", ignoreCase = true) ->
                "حافظه آزاد گوشی برای ذخیره ویدیو کافی نیست. لطفاً مقداری فضا خالی کنید."
            raw.contains("FileNotFound", ignoreCase = true) || raw.contains("Permission", ignoreCase = true) ->
                "دسترسی به فایل اصلی ویدیو وجود ندارد. لطفاً ویدیو را دوباره انتخاب کنید."
            else ->
                "خطا در رندر ویدیو. لطفاً کیفیت ۱۰۸۰p یا ۷۲۰p را امتحان کنید."
        }
    }

    suspend fun exportSrtFile(project: ProjectData): Pair<Uri, String> = withContext(Dispatchers.IO) {
        val srtContent = "\uFEFF" + SrtFormatter.toSrt(buildTrimmedCues(project))
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "${sanitizeFileName(project.title)}_$stamp.srt"
        saveAndShareTextFile(fileName, "application/x-subrip", srtContent)
    }

    suspend fun exportVttFile(project: ProjectData): Pair<Uri, String> = withContext(Dispatchers.IO) {
        val vttContent = "\uFEFF" + SrtFormatter.toWebVtt(buildTrimmedCues(project))
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "${sanitizeFileName(project.title)}_$stamp.vtt"
        saveAndShareTextFile(fileName, "text/vtt", vttContent)
    }

    suspend fun exportTranscriptFile(project: ProjectData): Pair<Uri, String> = withContext(Dispatchers.IO) {
        val fullText = SrtFormatter.toFullPlainText(buildTrimmedCues(project))
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "${sanitizeFileName(project.title)}_$stamp.txt"
        saveAndShareTextFile(fileName, "text/plain", fullText)
    }

    private fun buildSourceMediaItem(project: ProjectData): MediaItem {
        val builder = MediaItem.Builder().setUri(Uri.parse(project.videoUri))
        if (project.isTrimmed()) {
            val start = project.trimStartMs.coerceAtLeast(0L)
            val end = project.effectiveTrimEndMs().coerceAtLeast(start + 500L)
            builder.setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(start)
                    .setEndPositionMs(end)
                    .build()
            )
        }
        return builder.build()
    }

    private fun saveAndShareTextFile(fileName: String, mimeType: String, content: String): Pair<Uri, String> {
        val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val localFile = File(exportsDir, fileName)
        localFile.writeText(content, Charsets.UTF_8)
        saveDocumentToDownloads(fileName, mimeType, content.toByteArray(Charsets.UTF_8))
        val shareUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", localFile)
        return shareUri to fileName
    }

    fun buildShareVideoIntent(uri: Uri): Intent {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, "ارسال به اینستاگرام، CapCut، InShot و برنامه‌های دیگر")
    }

    fun buildShareFileIntent(uri: Uri, mimeType: String, chooserTitle: String): Intent {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, chooserTitle)
    }

    private fun saveVideoToGallery(sourceFile: File, displayName: String): Uri? {
        return try {
            val resolver = context.contentResolver
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Zirnevis")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val itemUri = resolver.insert(collection, values) ?: return null
                resolver.openOutputStream(itemUri)?.use { out ->
                    FileInputStream(sourceFile).use { input -> input.copyTo(out, 256 * 1024) }
                }
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(itemUri, values, null, null)
                itemUri
            } else {
                @Suppress("DEPRECATION")
                val moviesDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                    "Zirnevis"
                ).apply { mkdirs() }
                val dest = File(moviesDir, displayName)
                sourceFile.copyTo(dest, overwrite = true)
                MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf("video/mp4"), null)
                Uri.fromFile(dest)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun saveDocumentToDownloads(fileName: String, mimeType: String, bytes: ByteArray) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        try {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Zirnevis")
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return
            context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
        } catch (_: Exception) {
        }
    }

    private fun pruneOldCacheExports(exportsDir: File) {
        try {
            val cutoffMs = System.currentTimeMillis() - 24L * 60L * 60L * 1000L
            exportsDir.listFiles()?.forEach { file ->
                if (file.isFile && file.lastModified() < cutoffMs) {
                    file.delete()
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun sanitizeFileName(raw: String): String {
        return raw.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_").take(36)
    }

    companion object {
        /**
         * Caps overlay bitmap backing memory to 1080p short-side while preserving exact aspect ratio
         * (cuts 4K overlay RAM from ~66MB to ~16MB with zero visible quality loss!).
         */
        fun computeSafeOverlayDimensions(targetW: Int, targetH: Int): Pair<Int, Int> {
            val shortSide = min(targetW, targetH).coerceAtLeast(16)
            if (shortSide <= 1080) return toEven(targetW) to toEven(targetH)
            val scale = 1080f / shortSide.toFloat()
            return toEven((targetW * scale).roundToInt()) to toEven((targetH * scale).roundToInt())
        }

        /**
         * Shifts and clips subtitle cues by [-trimStartMs] when the user trimmed the start/end of
         * the video so burned subtitles & exported SRT/VTT stay 100% locked to the clipped timeline!
         */
        fun buildTrimmedCues(project: ProjectData): List<SubtitleCue> {
            if (!project.isTrimmed()) return project.cues
            val start = project.trimStartMs.coerceAtLeast(0L)
            val end = project.effectiveTrimEndMs().coerceAtLeast(start + 200L)
            val trimmedDuration = end - start
            return project.cues.mapNotNull { cue ->
                if (cue.endMs <= start || cue.startMs >= end) return@mapNotNull null
                val shiftedWords = cue.words.mapNotNull { w ->
                    if (w.endMs <= start || w.startMs >= end) return@mapNotNull null
                    val ws = (w.startMs - start).coerceIn(0L, trimmedDuration)
                    val we = (w.endMs - start).coerceIn(ws + 40L, trimmedDuration.coerceAtLeast(ws + 40L))
                    w.copy(startMs = ws, endMs = we)
                }
                if (shiftedWords.isEmpty()) return@mapNotNull null
                cue.copy(
                    words = shiftedWords,
                    startMs = shiftedWords.first().startMs,
                    endMs = shiftedWords.last().endMs
                )
            }
        }

        fun computeOutputDimensions(
            srcWidth: Int,
            srcHeight: Int,
            aspectRatio: ExportAspectRatio,
            quality: ExportQuality
        ): Pair<Int, Int> {
            val safeW = srcWidth.coerceAtLeast(16)
            val safeH = srcHeight.coerceAtLeast(16)
            val srcShort = min(safeW, safeH)

            if (aspectRatio == ExportAspectRatio.ORIGINAL) {
                if (quality == ExportQuality.ORIGINAL) {
                    return toEven(safeW) to toEven(safeH)
                }
                val ratio = quality.shortSidePx.toFloat() / srcShort.toFloat()
                return toEven((safeW * ratio).roundToInt()) to toEven((safeH * ratio).roundToInt())
            }

            val targetShort = if (quality == ExportQuality.ORIGINAL) {
                srcShort.coerceIn(720, 1080)
            } else {
                quality.shortSidePx
            }

            return when (aspectRatio) {
                ExportAspectRatio.REELS_9_16 -> toEven(targetShort) to toEven((targetShort * 16f / 9f).roundToInt())
                ExportAspectRatio.POST_4_5 -> toEven(targetShort) to toEven((targetShort * 5f / 4f).roundToInt())
                ExportAspectRatio.PORTRAIT_3_4 -> toEven(targetShort) to toEven((targetShort * 4f / 3f).roundToInt())
                ExportAspectRatio.SQUARE_1_1 -> toEven(targetShort) to toEven(targetShort)
                ExportAspectRatio.CLASSIC_4_3 -> toEven((targetShort * 4f / 3f).roundToInt()) to toEven(targetShort)
                ExportAspectRatio.YOUTUBE_16_9 -> toEven((targetShort * 16f / 9f).roundToInt()) to toEven(targetShort)
                ExportAspectRatio.CINEMA_21_9 -> toEven((targetShort * 21f / 9f).roundToInt()) to toEven(targetShort)
                ExportAspectRatio.ORIGINAL -> toEven(safeW) to toEven(safeH)
            }
        }

        private fun toEven(value: Int): Int = ((value.coerceAtLeast(16) + 1) / 2) * 2
    }
}
