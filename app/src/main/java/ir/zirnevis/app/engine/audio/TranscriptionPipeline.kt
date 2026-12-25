package ir.zirnevis.app.engine.audio

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import ir.zirnevis.app.data.repository.CustomVocabularyStore
import ir.zirnevis.app.domain.model.ExportAspectRatio
import ir.zirnevis.app.domain.model.ProjectData
import ir.zirnevis.app.domain.model.StyleConfig
import ir.zirnevis.app.domain.model.SubtitleStylePreset
import ir.zirnevis.app.domain.model.TranscriptionAccuracyMode
import ir.zirnevis.app.domain.model.TranscriptionOptions
import ir.zirnevis.app.domain.model.WhisperModelSpec
import ir.zirnevis.app.domain.text.PersianTextProcessor
import ir.zirnevis.app.domain.text.PersianTokenAligner
import ir.zirnevis.app.domain.text.SrtParser
import ir.zirnevis.app.engine.whisper.ModelManager
import ir.zirnevis.app.engine.whisper.NativeSegment
import ir.zirnevis.app.engine.whisper.NativeToken
import ir.zirnevis.app.engine.whisper.NativeWhisperCallback
import ir.zirnevis.app.engine.whisper.WhisperEnginePool
import ir.zirnevis.app.engine.whisper.WhisperNative
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max

enum class TranscriptionStage(val persianTitle: String) {
    PREPARING_MODEL("بارگذاری مدل آفلاین فارسی"),
    EXTRACTING_AUDIO("استخراج و پاکسازی صدای ویدیو"),
    RUNNING_WHISPER("تحلیل صدا و تبدیل گفتار به متن"),
    POST_PROCESSING("جمله‌بندی و هماهنگ‌سازی کلمات")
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
    private val enginePool: WhisperEnginePool,
    private val vocabularyStore: CustomVocabularyStore
) {

    fun requestCancel(cancelFlag: AtomicBoolean) {
        cancelFlag.set(true)
        try {
            WhisperNative.ensureLoaded()
            WhisperNative.nativeRequestCancel()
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
        // Strictly monotonic progress guard so percentage NEVER jumps backward on multi-chunk videos!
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
            rawProgress = 0.03f,
            detailText = "بررسی مدل آفلاین ۵۷۴ مگابایتی..."
        )

        val resolvedModel = modelManager.prepareObbIfZipped()
            ?: modelManager.refreshInstalledModels()
            ?: throw IllegalStateException("مدل آفلاین فارسی (۵۷۴ مگابایت) هنوز نصب نشده است. لطفاً از صفحه «مدل آفلاین» آن را آماده کنید.")

        if (cancelFlag.get()) throw CancellationException("عملیات لغو شد")

        // 1. Extract 16kHz Mono PCM audio (locked to MP4 container PTS clock)
        emitProgress(
            stage = TranscriptionStage.EXTRACTING_AUDIO,
            rawProgress = 0.05f,
            detailText = "در حال جداسازی صدای ویدیو..."
        )

        val extracted = audioExtractor.extract16kMonoAudio(videoUri) { audioProgress ->
            emitProgress(
                stage = TranscriptionStage.EXTRACTING_AUDIO,
                rawProgress = 0.05f + audioProgress * 0.08f,
                detailText = "استخراج صدا: ${(audioProgress * 100).toInt()}٪"
            )
        }

        if (cancelFlag.get()) throw CancellationException("عملیات لغو شد")

        // 2. Optional offline spectral denoiser (off by default so clean/colloquial speech is never clipped)
        val speechSamples = if (options.enableDenoiser) {
            emitProgress(
                stage = TranscriptionStage.EXTRACTING_AUDIO,
                rawProgress = 0.14f,
                detailText = "پاکسازی نویز محیط برای وضوح بیشتر..."
            )
            SpeechDenoiser.denoise16kMono(extracted.samples16kMono)
        } else {
            extracted.samples16kMono
        }

        if (cancelFlag.get()) throw CancellationException("عملیات لغو شد")

        // 3. Acquire exclusively locked warm-cached native Whisper context (waits cleanly if a prior cancel is winding down)
        emitProgress(
            stage = TranscriptionStage.PREPARING_MODEL,
            rawProgress = 0.16f,
            detailText = "آماده‌سازی موتور هوشمند فارسی..."
        )

        WhisperNative.ensureLoaded()
        val dtwCode = if (options.useDtwWordSync) WhisperModelSpec.DTW_LARGE_V3_TURBO else WhisperModelSpec.DTW_NONE

        // Split long audio into natural-pause 9..15s chunks on the EXACT original timeline
        // so high-density Persian speech NEVER hits Whisper's token limit or drifts out of sync!
        val chunks = AudioChunkSplitter.splitOnNaturalPauses(speechSamples)
        val totalChunks = chunks.size.coerceAtLeast(1)
        val livePreviewBuilder = StringBuilder()
        // Android app is dedicated to high-accuracy offline Persian (with mixed English brand/tech words)
        val langCode = "fa"
        val initialPrompt = vocabularyStore.buildWhisperInitialPrompt()
        val allShiftedSegments = ArrayList<NativeSegment>()

        enginePool.withLockedContext(
            modelPath = resolvedModel.file.absolutePath,
            dtwPresetCode = dtwCode,
            fallbackDtwPresetCode = WhisperModelSpec.DTW_NONE
        ) { ctxPtr ->
            if (cancelFlag.get()) throw CancellationException("عملیات لغو شد")
            if (ctxPtr == 0L) {
                throw IllegalStateException("حافظه رم آزاد گوشی برای بارگذاری مدل ۵۷۴ مگابایتی کافی نبود. لطفاً چند برنامه پس‌زمینه را ببندید و دوباره تلاش کنید.")
            }

            // Reset native cancel flag ONLY inside the exclusive mutex AFTER confirming this job is still active
            WhisperNative.nativeResetCancel()
            if (cancelFlag.get()) {
                WhisperNative.nativeRequestCancel()
                throw CancellationException("عملیات لغو شد")
            }

            val threadCount = WhisperNative.preferredBigCoreThreads()
            val useHighAccuracy = options.accuracyMode == TranscriptionAccuracyMode.HIGH_ACCURACY

            emitProgress(
                stage = TranscriptionStage.RUNNING_WHISPER,
                rawProgress = 0.18f,
                detailText = if (totalChunks > 1) {
                    "شروع تحلیل $totalChunks بخش با $threadCount هسته سریع (${WhisperNative.loadedVariantName})..."
                } else {
                    "در حال تحلیل گفتار با $threadCount هسته سریع (${WhisperNative.loadedVariantName})..."
                }
            )

            // Progress band [0.18 .. 0.93] split evenly across chunks (proportional to sample duration)
            val totalSamplesAcrossChunks = chunks.sumOf { it.samples.size.toLong() }.coerceAtLeast(1L)
            var processedSamplesBeforeChunk = 0L

            for ((chunkIdx, chunk) in chunks.withIndex()) {
                if (cancelFlag.get()) throw CancellationException("عملیات لغو شد")

                val chunkBase = 0.18f + (processedSamplesBeforeChunk.toFloat() / totalSamplesAcrossChunks) * 0.75f
                val chunkWeight = (chunk.samples.size.toFloat() / totalSamplesAcrossChunks) * 0.75f
                val chunkDurationMs = ((chunk.samples.size / 16_000.0) * 1000.0).toLong().coerceAtLeast(500L)
                val chunkLabel = if (totalChunks > 1) "بخش ${chunkIdx + 1} از $totalChunks • " else ""

                emitProgress(
                    stage = TranscriptionStage.RUNNING_WHISPER,
                    rawProgress = chunkBase,
                    detailText = "${chunkLabel}در حال پردازش صدا...",
                    liveText = livePreviewBuilder.toString().trim()
                )

                val callback = object : NativeWhisperCallback {
                    override fun onProgress(progressPercent: Int) {
                        if (cancelFlag.get()) return
                        val clamped = progressPercent.coerceIn(0, 100)
                        val mapped = chunkBase + (clamped / 100f) * chunkWeight * 0.96f
                        emitProgress(
                            stage = TranscriptionStage.RUNNING_WHISPER,
                            rawProgress = mapped,
                            detailText = if (clamped == 0) {
                                "${chunkLabel}تحلیل لایه‌های صوتی..."
                            } else {
                                "${chunkLabel}تشخیص گفتار..."
                            },
                            liveText = livePreviewBuilder.toString().trim()
                        )
                    }

                    override fun onEncoderBegin() {
                        if (cancelFlag.get()) return
                        emitProgress(
                            stage = TranscriptionStage.RUNNING_WHISPER,
                            rawProgress = chunkBase + chunkWeight * 0.18f,
                            detailText = "${chunkLabel}در حال رمزگشایی صدای گوینده...",
                            liveText = livePreviewBuilder.toString().trim()
                        )
                    }

                    override fun onSegmentPreview(textBytes: ByteArray, segmentEndMs: Long) {
                        if (cancelFlag.get()) return
                        val text = PersianTextProcessor.normalizePersianCharacters(String(textBytes, Charsets.UTF_8)).trim()
                        if (text.isNotEmpty()) {
                            if (livePreviewBuilder.isNotEmpty()) livePreviewBuilder.append(" ")
                            livePreviewBuilder.append(text)
                        }
                        val chunkFrac = (segmentEndMs.toFloat() / chunkDurationMs.toFloat()).coerceIn(0.25f, 0.96f)
                        emitProgress(
                            stage = TranscriptionStage.RUNNING_WHISPER,
                            rawProgress = chunkBase + chunkFrac * chunkWeight,
                            detailText = "${chunkLabel}استخراج و زمان‌بندی کلمات فارسی...",
                            liveText = livePreviewBuilder.toString().trim()
                        )
                    }
                }

                // Always pass vadModelPath = null so whisper.cpp NEVER stitches audio or clips quiet speech!
                val chunkSegments = WhisperNative.nativeTranscribe(
                    contextPtr = ctxPtr,
                    audioSamples = chunk.samples,
                    numThreads = threadCount,
                    language = langCode,
                    vadModelPath = null,
                    useGreedyNoFallback = true,
                    highAccuracyMode = useHighAccuracy,
                    initialPrompt = initialPrompt,
                    callback = callback
                )

                if (cancelFlag.get()) throw CancellationException("عملیات لغو شد")

                if (chunkSegments != null) {
                    for (seg in chunkSegments) {
                        allShiftedSegments.add(shiftSegmentByOffset(seg, chunk.offsetMs))
                    }
                }

                processedSamplesBeforeChunk += chunk.samples.size.toLong()
                emitProgress(
                    stage = TranscriptionStage.RUNNING_WHISPER,
                    rawProgress = chunkBase + chunkWeight,
                    detailText = if (totalChunks > 1) {
                        "بخش ${chunkIdx + 1} از $totalChunks تکمیل شد"
                    } else {
                        "تشخیص گفتار تکمیل شد"
                    },
                    liveText = livePreviewBuilder.toString().trim()
                )
            }

            // Fallback: if denoised audio yielded nothing on an unusually quiet clip, retry raw audio directly
            if (!cancelFlag.get() && allShiftedSegments.isEmpty() && options.enableDenoiser) {
                emitProgress(
                    stage = TranscriptionStage.RUNNING_WHISPER,
                    rawProgress = 0.88f,
                    detailText = "بررسی مجدد صدای اصلی بدون فیلتر نویز..."
                )
                val rawChunks = AudioChunkSplitter.splitOnNaturalPauses(extracted.samples16kMono)
                for (chunk in rawChunks) {
                    if (cancelFlag.get()) throw CancellationException("عملیات لغو شد")
                    val retrySegments = WhisperNative.nativeTranscribe(
                        contextPtr = ctxPtr,
                        audioSamples = chunk.samples,
                        numThreads = threadCount,
                        language = langCode,
                        vadModelPath = null,
                        useGreedyNoFallback = true,
                        highAccuracyMode = false,
                        initialPrompt = initialPrompt,
                        callback = object : NativeWhisperCallback {
                            override fun onProgress(progressPercent: Int) = Unit
                            override fun onEncoderBegin() = Unit
                            override fun onSegmentPreview(textBytes: ByteArray, segmentEndMs: Long) = Unit
                        }
                    )
                    if (cancelFlag.get()) throw CancellationException("عملیات لغو شد")
                    if (retrySegments != null) {
                        for (seg in retrySegments) {
                            allShiftedSegments.add(shiftSegmentByOffset(seg, chunk.offsetMs))
                        }
                    }
                }
            }
        }

        if (cancelFlag.get()) {
            throw CancellationException("عملیات توسط کاربر لغو شد")
        }

        // 4. Align Persian words, snap word boundaries to real 10ms vocal energy, apply dictionary & style
        emitProgress(
            stage = TranscriptionStage.POST_PROCESSING,
            rawProgress = 0.95f,
            detailText = "همگام‌سازی دقیق کلمات با موج صدای گوینده...",
            liveText = livePreviewBuilder.toString().trim()
        )

        val alignedWords = PersianTokenAligner.alignSegments(allShiftedSegments)
        val energySyncedWords = AudioEnergySyncRefiner.refineWordTimings(
            words = alignedWords,
            samples16kMono = extracted.samples16kMono,
            pauseSplitMs = options.pauseSplitThresholdMs
        )
        val vocabApplied = vocabularyStore.applyReplacements(energySyncedWords)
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

    private fun shiftSegmentByOffset(seg: NativeSegment, offsetMs: Long): NativeSegment {
        if (offsetMs == 0L) return seg
        val shiftedTokens = Array(seg.tokens.size) { idx ->
            val t = seg.tokens[idx]
            NativeToken(
                id = t.id,
                bytes = t.bytes,
                t0Ms = t.t0Ms + offsetMs,
                t1Ms = t.t1Ms + offsetMs,
                tDtwMs = if (t.tDtwMs >= 0L) t.tDtwMs + offsetMs else -1L,
                probability = t.probability
            )
        }
        return NativeSegment(
            t0Ms = seg.t0Ms + offsetMs,
            t1Ms = seg.t1Ms + offsetMs,
            textBytes = seg.textBytes,
            noSpeechProb = seg.noSpeechProb,
            tokens = shiftedTokens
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

        // Fallback for file:// URIs (imported audio, shared media copies, audiograms)
        val rawSeg = uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.')
        val cleaned = rawSeg
            ?.replace(Regex("_\\d{13}$"), "") // strip trailing epoch timestamp from imported copies
            ?.replace('_', ' ')
            ?.trim()
        return cleaned?.takeIf { it.isNotBlank() } ?: "پروژه جدید"
    }
}
