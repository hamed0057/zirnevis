package ir.zirnevis.app.engine.audio

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import ir.zirnevis.app.data.repository.CustomVocabularyStore
import ir.zirnevis.app.domain.model.ExportAspectRatio
import ir.zirnevis.app.domain.model.ProjectData
import ir.zirnevis.app.domain.model.StyleConfig
import ir.zirnevis.app.domain.model.SubtitleStylePreset
import ir.zirnevis.app.domain.model.TimedWord
import ir.zirnevis.app.domain.model.TranscriptionAccuracyMode
import ir.zirnevis.app.domain.model.TranscriptionOptions
import ir.zirnevis.app.domain.text.PersianTextProcessor
import ir.zirnevis.app.domain.text.SrtParser
import ir.zirnevis.app.engine.tinyasr.NativeTinyAsrCallback
import ir.zirnevis.app.engine.tinyasr.TinyAsrEnginePool
import ir.zirnevis.app.engine.tinyasr.TinyAsrNative
import ir.zirnevis.app.engine.tinyasr.TinyAsrWordParser
import ir.zirnevis.app.engine.whisper.ModelManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max

enum class TranscriptionStage(val persianTitle: String) {
    PREPARING_MODEL("آماده‌سازی موتور هوشمند فارسی"),
    EXTRACTING_AUDIO("استخراج و پاکسازی صدای ویدیو"),
    RUNNING_WHISPER("تبدیل فوق‌سریع گفتار فارسی به متن"),
    POST_PROCESSING("جمله‌بندی و تنظیم زیرنویس متحرک")
}

data class TranscriptionProgress(
    val stage: TranscriptionStage,
    val overallProgress: Float,
    val detailText: String,
    val liveRecognizedText: String = "",
    val isIndeterminateEncoder: Boolean = false
)

class TranscriptionPipeline(
    private val context: Context,
    private val modelManager: ModelManager,
    private val audioExtractor: VideoAudioExtractor,
    private val enginePool: TinyAsrEnginePool,
    private val vocabularyStore: CustomVocabularyStore
) {

    fun requestCancel(cancelFlag: AtomicBoolean) {
        cancelFlag.set(true)
        try {
            TinyAsrNative.ensureLoaded()
            TinyAsrNative.nativeRequestCancel()
        } catch (_: Throwable) {
        }
    }

    suspend fun transcribeVideo(
        videoUri: Uri,
        options: TranscriptionOptions,
        cancelFlag: AtomicBoolean,
        isAudioOnly: Boolean = false,
        onProgress: (TranscriptionProgress) -> Unit
    ): ProjectData = withContext(Dispatchers.Default) {
        // Strictly monotonic progress guard so percentage NEVER jumps backward!
        var maxEmittedProgress = 0f
        fun emitProgress(
            stage: TranscriptionStage,
            rawProgress: Float,
            detailText: String,
            liveText: String = "",
            indeterminate: Boolean = false
        ) {
            if (cancelFlag.get()) return
            val clamped = rawProgress.coerceIn(0f, 1f)
            val monotonic = max(maxEmittedProgress, clamped)
            maxEmittedProgress = monotonic
            onProgress(
                TranscriptionProgress(
                    stage = stage,
                    overallProgress = monotonic,
                    detailText = detailText,
                    liveRecognizedText = liveText,
                    isIndeterminateEncoder = indeterminate
                )
            )
        }

        emitProgress(
            stage = TranscriptionStage.PREPARING_MODEL,
            rawProgress = 0.04f,
            detailText = "آماده‌سازی مدل داخلی فارسی (TinyASR v2)..."
        )

        val resolvedModel = modelManager.ensureBundledTinyAsrReady()
        val vadFile = resolvedModel.vadFile
            ?: throw IllegalStateException("فایل تشخیص گفتار داخلی (VAD) در دسترس نیست.")

        if (cancelFlag.get()) throw CancellationException("عملیات لغو شد")

        // 1. Extract 16kHz Mono PCM audio (locked to MP4 container PTS clock)
        emitProgress(
            stage = TranscriptionStage.EXTRACTING_AUDIO,
            rawProgress = 0.08f,
            detailText = "در حال جداسازی صدای ویدیو..."
        )

        val extracted = audioExtractor.extract16kMonoAudio(videoUri) { audioProgress ->
            emitProgress(
                stage = TranscriptionStage.EXTRACTING_AUDIO,
                rawProgress = 0.08f + audioProgress * 0.14f,
                detailText = "استخراج صدا: ${(audioProgress * 100).toInt()}٪"
            )
        }

        if (cancelFlag.get()) throw CancellationException("عملیات لغو شد")

        // 2. Optional offline spectral denoiser (off by default so clean/colloquial speech stays natural)
        val speechSamples = if (options.enableDenoiser) {
            emitProgress(
                stage = TranscriptionStage.EXTRACTING_AUDIO,
                rawProgress = 0.24f,
                detailText = "پاکسازی نویز محیط برای وضوح بیشتر..."
            )
            SpeechDenoiser.denoise16kMono(extracted.samples16kMono)
        } else {
            extracted.samples16kMono
        }

        if (cancelFlag.get()) throw CancellationException("عملیات لغو شد")

        // 3. Run ultra-fast TinyASR Persian v2 with built-in Silero VAD & native acoustic word timestamps
        emitProgress(
            stage = TranscriptionStage.PREPARING_MODEL,
            rawProgress = 0.26f,
            detailText = "بارگذاری موتور هوشمند فارسی..."
        )

        val allWords = ArrayList<TimedWord>()
        val livePreviewBuilder = StringBuilder()
        // Custom Page Vocabulary feeds TinyASR's native shallow-fusion context biasing!
        val contextTerms = vocabularyStore.buildWhisperInitialPrompt()
        // beam=4 is TinyASR's optimal sweet spot (10x-20x faster than Whisper with crisp accuracy);
        // HIGH_ACCURACY deepens beam search to 8 for challenging noisy / fast colloquial Reels.
        val beamWidth = if (options.accuracyMode == TranscriptionAccuracyMode.HIGH_ACCURACY) 8 else 4

        enginePool.withLockedModel(
            asrPath = resolvedModel.file.absolutePath,
            vadPath = vadFile.absolutePath
        ) { modelPtr ->
            if (cancelFlag.get()) throw CancellationException("عملیات لغو شد")
            if (modelPtr == 0L) {
                throw IllegalStateException("خطا در بارگذاری موتور داخلی فارسی. لطفاً فضای خالی گوشی را بررسی کنید و دوباره تلاش کنید.")
            }

            TinyAsrNative.nativeResetCancel()
            if (cancelFlag.get()) {
                TinyAsrNative.nativeRequestCancel()
                throw CancellationException("عملیات لغو شد")
            }

            emitProgress(
                stage = TranscriptionStage.RUNNING_WHISPER,
                rawProgress = 0.28f,
                detailText = "تحلیل فوق‌سریع گفتار فارسی و استخراج زمان کلمات..."
            )

            val callback = object : NativeTinyAsrCallback {
                override fun onWordsJson(jsonBytes: ByteArray, positionSec: Float) {
                    if (cancelFlag.get()) return
                    val jsonStr = String(jsonBytes, Charsets.UTF_8)
                    val parsed = TinyAsrWordParser.parseWordsChunk(jsonStr)
                    if (parsed.isNotEmpty()) {
                        allWords.addAll(parsed)
                        for (w in parsed) {
                            if (livePreviewBuilder.isNotEmpty()) livePreviewBuilder.append(' ')
                            livePreviewBuilder.append(w.text)
                        }
                        if (livePreviewBuilder.length > 260) {
                            livePreviewBuilder.delete(0, livePreviewBuilder.length - 220)
                        }
                        emitProgress(
                            stage = TranscriptionStage.RUNNING_WHISPER,
                            rawProgress = maxEmittedProgress,
                            detailText = "در حال استخراج و زمان‌بندی کلمات فارسی...",
                            liveText = livePreviewBuilder.toString().trim()
                        )
                    }
                }

                override fun onProgress(fraction: Float) {
                    if (cancelFlag.get()) return
                    val mapped = 0.28f + fraction.coerceIn(0f, 1f) * 0.66f
                    emitProgress(
                        stage = TranscriptionStage.RUNNING_WHISPER,
                        rawProgress = mapped,
                        detailText = "تشخیص گفتار فارسی (${(fraction.coerceIn(0f, 1f) * 100).toInt()}٪)...",
                        liveText = livePreviewBuilder.toString().trim()
                    )
                }
            }

            val ok = TinyAsrNative.nativeTranscribeFile(
                modelPtr = modelPtr,
                audioSamples = speechSamples,
                language = "fa",
                beamWidth = beamWidth,
                contextTerms = contextTerms,
                callback = callback
            )

            if (cancelFlag.get()) throw CancellationException("عملیات لغو شد")
            if (!ok) {
                throw IllegalStateException("خطا در پردازش گفتار فایل انتخاب‌شده. لطفاً دوباره تلاش کنید.")
            }

            // Fallback: if denoised audio yielded zero words on an unusually quiet clip, retry raw audio directly
            if (!cancelFlag.get() && allWords.isEmpty() && options.enableDenoiser) {
                emitProgress(
                    stage = TranscriptionStage.RUNNING_WHISPER,
                    rawProgress = 0.88f,
                    detailText = "بررسی مجدد صدای اصلی بدون فیلتر نویز..."
                )
                TinyAsrNative.nativeTranscribeFile(
                    modelPtr = modelPtr,
                    audioSamples = extracted.samples16kMono,
                    language = "fa",
                    beamWidth = beamWidth,
                    contextTerms = contextTerms,
                    callback = callback
                )
            }
        }

        if (cancelFlag.get()) {
            throw CancellationException("عملیات توسط کاربر لغو شد")
        }

        // 4. Finalize native acoustic word timestamps, apply custom page dictionary & Persian style
        emitProgress(
            stage = TranscriptionStage.POST_PROCESSING,
            rawProgress = 0.96f,
            detailText = "جمله‌بندی هوشمند و آماده‌سازی زیرنویس متحرک...",
            liveText = livePreviewBuilder.toString().trim()
        )

        val monotonicWords = TinyAsrWordParser.finalizeMonotonicWords(allWords)
        val vocabApplied = vocabularyStore.applyReplacements(monotonicWords)
        val processedWords = PersianTextProcessor.processWords(
            words = vocabApplied,
            removeFillers = options.removeFillers,
            writingStyle = options.writingStyle
        )

        val defaultStyle = StyleConfig.defaultFor(options.initialPreset)
        val cues = PersianTextProcessor.buildCues(
            words = processedWords,
            maxWordsPerCue = defaultStyle.maxWordsPerCue,
            pauseSplitThresholdMs = options.pauseSplitThresholdMs
        )

        val videoTitle = resolveDisplayTitle(videoUri)

        emitProgress(
            stage = TranscriptionStage.POST_PROCESSING,
            rawProgress = 1.0f,
            detailText = "آماده شد! ${processedWords.size} کلمه تشخیص داده شد."
        )

        val resolvedDurationMs = if (extracted.metadata.durationMs > 0L) {
            extracted.metadata.durationMs
        } else {
            ((extracted.samples16kMono.size / 16_000.0) * 1000.0).toLong().coerceAtLeast(1_000L)
        }

        ProjectData(
            id = UUID.randomUUID().toString(),
            title = videoTitle,
            videoUri = videoUri.toString(),
            durationMs = resolvedDurationMs,
            videoWidth = if (isAudioOnly) 1080 else extracted.metadata.displayWidth,
            videoHeight = if (isAudioOnly) 1920 else extracted.metadata.displayHeight,
            rawWords = vocabApplied,
            cues = cues,
            styleConfig = defaultStyle,
            options = options,
            aspectRatio = if (isAudioOnly) ExportAspectRatio.REELS_9_16 else ExportAspectRatio.ORIGINAL,
            isAudioOnly = isAudioOnly,
            updatedAtEpochMs = System.currentTimeMillis()
        )
    }

    /**
     * Instantly creates a full editable animated subtitle project from a video + ready-made .srt / .vtt file!
     */
    suspend fun createProjectFromSubtitleFile(
        videoUri: Uri,
        subtitleUri: Uri,
        initialPreset: SubtitleStylePreset = SubtitleStylePreset.INSTAGRAM
    ): ProjectData = withContext(Dispatchers.IO) {
        val rawText = context.contentResolver.openInputStream(subtitleUri)?.use { input ->
            input.bufferedReader(Charsets.UTF_8).readText()
        } ?: throw IllegalStateException("امکان خواندن فایل زیرنویس انتخاب‌شده وجود ندارد.")

        val parsedCues = SrtParser.parse(rawText)
        if (parsedCues.isEmpty()) {
            throw IllegalStateException("هیچ خط زیرنویس معتبری داخل فایل SRT/VTT یافت نشد.")
        }

        val metadata = audioExtractor.readMetadata(videoUri)
        val style = StyleConfig.defaultFor(initialPreset)
        ProjectData(
            id = UUID.randomUUID().toString(),
            title = resolveDisplayTitle(videoUri),
            videoUri = videoUri.toString(),
            durationMs = metadata.durationMs,
            videoWidth = metadata.displayWidth,
            videoHeight = metadata.displayHeight,
            rawWords = parsedCues.flatMap { it.words },
            cues = parsedCues,
            styleConfig = style,
            options = TranscriptionOptions(initialPreset = initialPreset),
            updatedAtEpochMs = System.currentTimeMillis()
        )
    }

    private fun resolveDisplayTitle(uri: Uri): String {
        val fromContentResolver = try {
            if (uri.scheme == "content") {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            if (idx >= 0) {
                                cursor.getString(idx)?.substringBeforeLast('.')?.takeIf { it.isNotBlank() }
                            } else null
                        } else null
                    }
            } else null
        } catch (_: Exception) {
            null
        }
        if (!fromContentResolver.isNullOrBlank()) return fromContentResolver

        val rawSeg = uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.')
        val cleaned = rawSeg
            ?.replace(Regex("_\\d{13}$"), "")
            ?.replace('_', ' ')
            ?.trim()
        return cleaned?.takeIf { it.isNotBlank() } ?: "پروژه جدید"
    }
}
