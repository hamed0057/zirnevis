package ir.zirnevis.app

import android.app.Application
import android.content.ComponentCallbacks2
import ir.zirnevis.app.data.db.ZirnevisDatabase
import ir.zirnevis.app.data.repository.CustomVocabularyStore
import ir.zirnevis.app.data.repository.ProjectRepository
import ir.zirnevis.app.engine.audio.TranscriptionPipeline
import ir.zirnevis.app.engine.audio.VideoAudioExtractor
import ir.zirnevis.app.engine.export.AudiogramGenerator
import ir.zirnevis.app.engine.export.VideoExporter
import ir.zirnevis.app.engine.renderer.PersianFontRegistry
import ir.zirnevis.app.engine.renderer.SubtitleCanvasRenderer
import ir.zirnevis.app.engine.service.BackgroundJobCoordinator
import ir.zirnevis.app.engine.service.ZirnevisProcessingService
import ir.zirnevis.app.engine.tinyasr.TinyAsrEnginePool
import ir.zirnevis.app.engine.whisper.ModelManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class ZirnevisApp : Application() {

    lateinit var database: ZirnevisDatabase
        private set
    lateinit var projectRepository: ProjectRepository
        private set
    lateinit var vocabularyStore: CustomVocabularyStore
        private set
    lateinit var modelManager: ModelManager
        private set
    lateinit var enginePool: TinyAsrEnginePool
        private set
    lateinit var fontRegistry: PersianFontRegistry
        private set
    lateinit var subtitleRenderer: SubtitleCanvasRenderer
        private set
    lateinit var audioExtractor: VideoAudioExtractor
        private set
    lateinit var transcriptionPipeline: TranscriptionPipeline
        private set
    lateinit var audiogramGenerator: AudiogramGenerator
        private set
    lateinit var videoExporter: VideoExporter
        private set
    lateinit var jobCoordinator: BackgroundJobCoordinator
        private set

    override fun onCreate() {
        super.onCreate()
        ZirnevisProcessingService.ensureNotificationChannels(this)
        database = ZirnevisDatabase.create(this)
        projectRepository = ProjectRepository(
            projectDao = database.projectDao(),
            customStyleDao = database.customStyleDao()
        )
        vocabularyStore = CustomVocabularyStore(this)
        modelManager = ModelManager(this)
        enginePool = TinyAsrEnginePool()
        // Pre-unpack built-in TinyASR Persian v2 model asynchronously on first launch so even the very
        // first transcription starts with zero setup wait!
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                modelManager.ensureBundledTinyAsrReady()
            } catch (_: Exception) {
            }
        }
        fontRegistry = PersianFontRegistry(this)
        subtitleRenderer = SubtitleCanvasRenderer(fontRegistry)
        audioExtractor = VideoAudioExtractor(this)
        transcriptionPipeline = TranscriptionPipeline(
            context = this,
            modelManager = modelManager,
            audioExtractor = audioExtractor,
            enginePool = enginePool,
            vocabularyStore = vocabularyStore
        )
        audiogramGenerator = AudiogramGenerator(
            context = this,
            audioExtractor = audioExtractor
        )
        videoExporter = VideoExporter(
            context = this,
            fontRegistry = fontRegistry
        )
        jobCoordinator = BackgroundJobCoordinator(
            context = this,
            pipeline = transcriptionPipeline,
            repository = projectRepository,
            videoExporter = videoExporter,
            audiogramGenerator = audiogramGenerator
        )
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            enginePool.evictIfIdle()
        }
    }
}
