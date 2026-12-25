package ir.zirnevis.app.engine.service

import android.content.Context
import android.net.Uri
import ir.zirnevis.app.data.repository.ProjectRepository
import ir.zirnevis.app.domain.model.ExportMode
import ir.zirnevis.app.domain.model.ExportQuality
import ir.zirnevis.app.domain.model.ProjectData
import ir.zirnevis.app.domain.model.TranscriptionOptions
import ir.zirnevis.app.engine.audio.TranscriptionPipeline
import ir.zirnevis.app.engine.audio.TranscriptionProgress
import ir.zirnevis.app.engine.audio.TranscriptionStage
import ir.zirnevis.app.engine.export.AudiogramGenerator
import ir.zirnevis.app.engine.export.ExportedVideoResult
import ir.zirnevis.app.engine.export.VideoExporter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

enum class TranscriptionJobMode {
    VIDEO,
    AUDIO_ONLY,
    AUDIOGRAM
}

sealed interface BackgroundTranscriptionState {
    data object Idle : BackgroundTranscriptionState
    data class Running(
        val videoUri: Uri,
        val options: TranscriptionOptions,
        val progress: TranscriptionProgress,
        val elapsedSeconds: Int,
        val mode: TranscriptionJobMode = TranscriptionJobMode.VIDEO
    ) : BackgroundTranscriptionState
    data class Completed(val projectId: String) : BackgroundTranscriptionState
    data class Error(
        val videoUri: Uri,
        val options: TranscriptionOptions,
        val message: String,
        val mode: TranscriptionJobMode = TranscriptionJobMode.VIDEO,
        val coverImageUri: Uri? = null
    ) : BackgroundTranscriptionState
}

sealed interface BackgroundExportState {
    data object Idle : BackgroundExportState
    data class ExportingVideo(
        val projectId: String,
        val quality: ExportQuality,
        val exportMode: ExportMode,
        val progress: Float
    ) : BackgroundExportState
    data class VideoSuccess(
        val projectId: String,
        val result: ExportedVideoResult
    ) : BackgroundExportState
    data class FileSuccess(
        val projectId: String,
        val fileName: String,
        val shareUri: Uri,
        val mimeType: String
    ) : BackgroundExportState
    data class Error(val projectId: String, val message: String) : BackgroundExportState
}

class BackgroundJobCoordinator(
    private val context: Context,
    private val pipeline: TranscriptionPipeline,
    private val repository: ProjectRepository,
    private val videoExporter: VideoExporter,
    private val audiogramGenerator: AudiogramGenerator
) {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _transcriptionState = MutableStateFlow<BackgroundTranscriptionState>(BackgroundTranscriptionState.Idle)
    val transcriptionState: StateFlow<BackgroundTranscriptionState> = _transcriptionState.asStateFlow()

    private val _exportState = MutableStateFlow<BackgroundExportState>(BackgroundExportState.Idle)
    val exportState: StateFlow<BackgroundExportState> = _exportState.asStateFlow()

    private var transcribeJob: Job? = null
    private var transcribeTimerJob: Job? = null
    private var transcribeCancelFlag = AtomicBoolean(false)
    @Volatile
    private var activeTranscribeRunId: Long = 0L

    private var exportJob: Job? = null
    private var lastNotifUpdateMs = 0L

    fun startTranscription(videoUri: Uri, options: TranscriptionOptions) {
        launchBackgroundProcessing(
            initialUri = videoUri,
            options = options,
            mode = TranscriptionJobMode.VIDEO,
            coverImageUri = null,
            initialMessage = "آماده‌سازی موتور آفلاین فارسی..."
        ) { cancelFlag, emitProgress ->
            pipeline.transcribeVideo(
                videoUri = videoUri,
                options = options,
                cancelFlag = cancelFlag,
                isAudioOnly = false,
                onProgress = emitProgress
            )
        }
    }

    /**
     * Direct Audio-to-Subtitle mode (fast, zero video encoding wait):
     * Transcribes any audio/voice file (.mp3, .m4a, .ogg, .wav) directly into a full styled
     * editable subtitle project supporting Green-Screen/Black-Screen overlay MP4 + SRT/VTT/TXT export!
     */
    fun startAudioOnlyTranscription(audioUri: Uri, options: TranscriptionOptions) {
        launchBackgroundProcessing(
            initialUri = audioUri,
            options = options,
            mode = TranscriptionJobMode.AUDIO_ONLY,
            coverImageUri = null,
            initialMessage = "تبدیل مستقیم فایل صوتی به زیرنویس هماهنگ..."
        ) { cancelFlag, emitProgress ->
            pipeline.transcribeVideo(
                videoUri = audioUri,
                options = options,
                cancelFlag = cancelFlag,
                isAudioOnly = true,
                onProgress = emitProgress
            )
        }
    }

    /**
     * Converts a voice/podcast audio file + optional cover photo into a 1080x1920 waveform MP4,
     * then immediately transcribes it offline into a full editable Reels project!
     */
    fun startAudiogramAndTranscription(
        audioUri: Uri,
        coverImageUri: Uri?,
        options: TranscriptionOptions
    ) {
        launchBackgroundProcessing(
            initialUri = audioUri,
            options = options,
            mode = TranscriptionJobMode.AUDIOGRAM,
            coverImageUri = coverImageUri,
            initialMessage = "در حال ساخت ویدیوی موج صوتی از ویس/پادکست..."
        ) { cancelFlag, emitProgress ->
            val generatedVideoUri = audiogramGenerator.generateAudiogramVideo(
                audioUri = audioUri,
                coverImageUri = coverImageUri,
                onProgress = { p ->
                    emitProgress(
                        TranscriptionProgress(
                            stage = TranscriptionStage.EXTRACTING_AUDIO,
                            overallProgress = (p * 0.25f).coerceIn(0.04f, 0.25f),
                            detailText = "ساخت ویدیوی ریلز با موج صوتی زنده: ${(p * 100).toInt()}٪"
                        )
                    )
                }
            )
            if (cancelFlag.get()) throw CancellationException("لغو شد")
            pipeline.transcribeVideo(
                videoUri = generatedVideoUri,
                options = options,
                cancelFlag = cancelFlag,
                onProgress = { prog ->
                    emitProgress(
                        prog.copy(overallProgress = (0.25f + prog.overallProgress * 0.75f).coerceIn(0.25f, 1f))
                    )
                }
            )
        }
    }

    fun retryTranscription(err: BackgroundTranscriptionState.Error) {
        when (err.mode) {
            TranscriptionJobMode.VIDEO -> startTranscription(err.videoUri, err.options)
            TranscriptionJobMode.AUDIO_ONLY -> startAudioOnlyTranscription(err.videoUri, err.options)
            TranscriptionJobMode.AUDIOGRAM -> startAudiogramAndTranscription(err.videoUri, err.coverImageUri, err.options)
        }
    }

    private fun launchBackgroundProcessing(
        initialUri: Uri,
        options: TranscriptionOptions,
        mode: TranscriptionJobMode,
        coverImageUri: Uri?,
        initialMessage: String,
        work: suspend (AtomicBoolean, (TranscriptionProgress) -> Unit) -> ProjectData
    ) {
        cancelTranscription()
        val myRunId = ++activeTranscribeRunId
        val cancelFlag = AtomicBoolean(false)
        transcribeCancelFlag = cancelFlag

        val initial = TranscriptionProgress(
            stage = TranscriptionStage.PREPARING_MODEL,
            overallProgress = 0.04f,
            detailText = initialMessage
        )
        _transcriptionState.value = BackgroundTranscriptionState.Running(
            videoUri = initialUri,
            options = options,
            progress = initial,
            elapsedSeconds = 0,
            mode = mode
        )

        ZirnevisProcessingService.startOrUpdate(
            context = context,
            title = "زیرنویس خودکار • در حال پردازش",
            text = initial.detailText,
            progressPercent = 4,
            indeterminate = true
        )

        transcribeTimerJob = appScope.launch {
            var sec = 0
            while (activeTranscribeRunId == myRunId && !cancelFlag.get()) {
                delay(1_000L)
                if (activeTranscribeRunId != myRunId || cancelFlag.get()) break
                sec++
                val cur = _transcriptionState.value
                if (cur is BackgroundTranscriptionState.Running) {
                    _transcriptionState.value = cur.copy(elapsedSeconds = sec)
                } else break
            }
        }

        transcribeJob = appScope.launch {
            try {
                val project = work(cancelFlag) { prog ->
                    if (cancelFlag.get() || activeTranscribeRunId != myRunId) return@work
                    val cur = _transcriptionState.value
                    val elapsed = (cur as? BackgroundTranscriptionState.Running)?.elapsedSeconds ?: 0
                    _transcriptionState.value = BackgroundTranscriptionState.Running(
                        videoUri = initialUri,
                        options = options,
                        progress = prog,
                        elapsedSeconds = elapsed,
                        mode = mode
                    )
                    throttledNotify(
                        title = "زیرنویس خودکار • در حال پردازش",
                        text = prog.detailText,
                        progressPercent = (prog.overallProgress * 100).toInt(),
                        indeterminate = prog.isIndeterminateEncoder
                    )
                }
                if (cancelFlag.get() || activeTranscribeRunId != myRunId) return@launch
                repository.saveProject(project)
                if (activeTranscribeRunId != myRunId) return@launch
                transcribeTimerJob?.cancel()
                _transcriptionState.value = BackgroundTranscriptionState.Completed(project.id)
                stopServiceIfNothingRunning()
                ZirnevisProcessingService.notifyCompleted(
                    context = context,
                    title = "زیرنویس آماده شد!",
                    message = "پروژه «${project.title}» آماده ویرایش و خروجی است."
                )
            } catch (_: CancellationException) {
                if (activeTranscribeRunId == myRunId) {
                    transcribeTimerJob?.cancel()
                    _transcriptionState.value = BackgroundTranscriptionState.Idle
                    stopServiceIfNothingRunning()
                }
            } catch (e: Exception) {
                if (activeTranscribeRunId == myRunId && !cancelFlag.get()) {
                    transcribeTimerJob?.cancel()
                    val msg = e.localizedMessage ?: "خطا در پردازش"
                    _transcriptionState.value = BackgroundTranscriptionState.Error(
                        videoUri = initialUri,
                        options = options,
                        message = msg,
                        mode = mode,
                        coverImageUri = coverImageUri
                    )
                    stopServiceIfNothingRunning()
                }
            }
        }
    }

    fun cancelTranscription() {
        activeTranscribeRunId++
        pipeline.requestCancel(transcribeCancelFlag)
        transcribeJob?.cancel()
        transcribeJob = null
        transcribeTimerJob?.cancel()
        transcribeTimerJob = null
        if (_transcriptionState.value is BackgroundTranscriptionState.Running) {
            _transcriptionState.value = BackgroundTranscriptionState.Idle
        }
        stopServiceIfNothingRunning()
    }

    fun consumeTranscriptionCompletion() {
        if (_transcriptionState.value is BackgroundTranscriptionState.Completed) {
            _transcriptionState.value = BackgroundTranscriptionState.Idle
        }
    }

    fun clearTranscriptionError() {
        if (_transcriptionState.value is BackgroundTranscriptionState.Error) {
            _transcriptionState.value = BackgroundTranscriptionState.Idle
        }
    }

    fun startVideoExport(
        project: ProjectData,
        quality: ExportQuality,
        exportMode: ExportMode = ExportMode.BURNED_VIDEO
    ) {
        cancelExport()
        exportJob = appScope.launch {
            repository.saveProject(project)
            _exportState.value = BackgroundExportState.ExportingVideo(project.id, quality, exportMode, 0.01f)
            // Let EditorScreen release ExoPlayer's hardware 4K HEVC decoder before Transformer acquires it!
            delay(260L)
            val title = when (exportMode) {
                ExportMode.GREEN_SCREEN -> "زیرنویس خودکار • ساخت پرده‌سبز"
                ExportMode.BLACK_SCREEN -> "زیرنویس خودکار • ساخت پس‌زمینه مشکی"
                ExportMode.BURNED_VIDEO -> "زیرنویس خودکار • ذخیره ویدیو"
            }
            ZirnevisProcessingService.startOrUpdate(
                context = context,
                title = title,
                text = "${project.aspectRatio.persianTitle} • ${quality.persianTitle}",
                progressPercent = 1,
                indeterminate = false
            )
            try {
                val res = videoExporter.exportBurnedVideo(
                    project = project,
                    quality = quality,
                    exportMode = exportMode,
                    onProgress = { pct ->
                        _exportState.value = BackgroundExportState.ExportingVideo(project.id, quality, exportMode, pct)
                        throttledNotify(
                            title = title,
                            text = "${project.title} (${project.aspectRatio.persianTitle})",
                            progressPercent = (pct * 100).toInt(),
                            indeterminate = false
                        )
                    }
                )
                _exportState.value = BackgroundExportState.VideoSuccess(project.id, res)
                stopServiceIfNothingRunning()
                ZirnevisProcessingService.notifyCompleted(
                    context = context,
                    title = "خروجی ویدیو آماده شد!",
                    message = "فایل ${res.displayName} در گالری (Movies/Zirnevis) ذخیره شد."
                )
            } catch (_: CancellationException) {
                _exportState.value = BackgroundExportState.Idle
                stopServiceIfNothingRunning()
            } catch (e: Exception) {
                _exportState.value = BackgroundExportState.Error(
                    project.id,
                    e.localizedMessage ?: "خطا در رندر ویدیو"
                )
                stopServiceIfNothingRunning()
            }
        }
    }

    fun exportSrt(project: ProjectData) {
        appScope.launch {
            try {
                val (uri, name) = videoExporter.exportSrtFile(project)
                _exportState.value = BackgroundExportState.FileSuccess(project.id, name, uri, "application/x-subrip")
            } catch (e: Exception) {
                _exportState.value = BackgroundExportState.Error(project.id, e.localizedMessage ?: "خطا در ساخت فایل SRT")
            }
        }
    }

    fun exportVtt(project: ProjectData) {
        appScope.launch {
            try {
                val (uri, name) = videoExporter.exportVttFile(project)
                _exportState.value = BackgroundExportState.FileSuccess(project.id, name, uri, "text/vtt")
            } catch (e: Exception) {
                _exportState.value = BackgroundExportState.Error(project.id, e.localizedMessage ?: "خطا در ساخت فایل VTT")
            }
        }
    }

    fun exportTranscript(project: ProjectData) {
        appScope.launch {
            try {
                val (uri, name) = videoExporter.exportTranscriptFile(project)
                _exportState.value = BackgroundExportState.FileSuccess(project.id, name, uri, "text/plain")
            } catch (e: Exception) {
                _exportState.value = BackgroundExportState.Error(project.id, e.localizedMessage ?: "خطا در استخراج متن کامل")
            }
        }
    }

    fun cancelExport() {
        exportJob?.cancel()
        exportJob = null
        if (_exportState.value is BackgroundExportState.ExportingVideo) {
            _exportState.value = BackgroundExportState.Idle
        }
        stopServiceIfNothingRunning()
    }

    fun resetExportState() {
        _exportState.value = BackgroundExportState.Idle
    }

    fun cancelAllActiveJobs() {
        cancelTranscription()
        cancelExport()
    }

    private fun throttledNotify(title: String, text: String, progressPercent: Int, indeterminate: Boolean) {
        val now = System.currentTimeMillis()
        if (now - lastNotifUpdateMs < 400L) return
        lastNotifUpdateMs = now
        ZirnevisProcessingService.startOrUpdate(context, title, text, progressPercent, indeterminate)
    }

    private fun stopServiceIfNothingRunning() {
        val tRunning = _transcriptionState.value is BackgroundTranscriptionState.Running
        val eRunning = _exportState.value is BackgroundExportState.ExportingVideo
        if (!tRunning && !eRunning) {
            ZirnevisProcessingService.stop(context)
        }
    }
}
