package ir.zirnevis.app.ui.navigation

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import ir.zirnevis.app.SharedIncomingMedia
import ir.zirnevis.app.ZirnevisApp
import ir.zirnevis.app.domain.model.TranscriptionOptions
import ir.zirnevis.app.engine.audio.PickedMediaKind
import ir.zirnevis.app.ui.editor.EditorScreen
import ir.zirnevis.app.ui.editor.EditorViewModel
import ir.zirnevis.app.ui.help.HelpGuideScreen
import ir.zirnevis.app.ui.home.HomeScreen
import ir.zirnevis.app.ui.models.ModelManagerScreen
import ir.zirnevis.app.ui.transcribe.TranscribeScreen
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private object Routes {
    const val HOME = "home"
    const val MODELS = "models"
    const val HELP = "help"
    const val TRANSCRIBE = "transcribe"
    const val EDITOR = "editor/{projectId}"
    fun editor(projectId: String) = "editor/$projectId"
}

@Composable
fun ZirnevisNavGraph(
    app: ZirnevisApp,
    sharedMediaFlow: StateFlow<SharedIncomingMedia?>,
    onConsumeSharedMedia: (Long) -> Unit
) {
    val navController = rememberNavController()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    fun safePopBack() {
        if (navController.previousBackStackEntry != null) {
            navController.popBackStack()
        }
    }

    fun safePopBackToHome() {
        navController.popBackStack(Routes.HOME, inclusive = false)
    }

    val projectsStateFlow = remember(app) {
        app.projectRepository.observeProjects()
            .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())
    }

    var transcriptionOptions by remember { mutableStateOf(TranscriptionOptions()) }
    var pendingPickedVideoUri by remember { mutableStateOf<Uri?>(null) }
    var pendingPickedAudioUri by remember { mutableStateOf<Uri?>(null) }
    var pendingCoverImageUri by remember { mutableStateOf<Uri?>(null) }
    var pendingSrtVideoUri by remember { mutableStateOf<Uri?>(null) }

    // Handle direct video/audio shared from Gallery, Telegram, or File Manager!
    // CRITICAL: Run async inspection/copy in `scope.launch` AFTER consuming the event so recomposition
    // when sharedMediaFlow resets to null NEVER cancels the in-flight ensureStableVideoUri() copy!
    val incomingShare by sharedMediaFlow.collectAsState()
    LaunchedEffect(incomingShare?.eventId) {
        val shared = incomingShare ?: return@LaunchedEffect
        onConsumeSharedMedia(shared.eventId)
        scope.launch {
            val activeModel = app.modelManager.activeModel.value
                ?: withContext(Dispatchers.IO) { app.modelManager.refreshInstalledModels() }
            if (activeModel == null) {
                Toast.makeText(
                    context,
                    "برای ساخت زیرنویس فایل اشتراک‌گذاری‌شده، ابتدا مدل آفلاین فارسی را نصب کنید.",
                    Toast.LENGTH_LONG
                ).show()
                safePopBackToHome()
                navController.navigate(Routes.MODELS) { launchSingleTop = true }
                return@launch
            }

            if (!shared.hasPersistableGrant) {
                Toast.makeText(context, "در حال آماده‌سازی فایل اشتراک‌گذاری‌شده...", Toast.LENGTH_SHORT).show()
            }

            val detectedKind = app.audioExtractor.inspectPickedMedia(shared.uri)
            val isAudio = when (detectedKind) {
                PickedMediaKind.AUDIO_ONLY -> true
                PickedMediaKind.VIDEO -> false
                PickedMediaKind.UNSUPPORTED -> {
                    val hint = shared.mimeHint
                    if (hint.startsWith("audio/") || hint == "application/ogg") {
                        true
                    } else if (hint.startsWith("video/")) {
                        false
                    } else {
                        Toast.makeText(
                            context,
                            "فایل اشتراک‌گذاری‌شده ویدیو یا فایل صوتی قابل پشتیبانی نیست.",
                            Toast.LENGTH_LONG
                        ).show()
                        return@launch
                    }
                }
            }

            if (isAudio) {
                val stableAudio = app.audioExtractor.ensureStableAudioUri(shared.uri, shared.hasPersistableGrant)
                pendingPickedVideoUri = null
                pendingCoverImageUri = null
                pendingPickedAudioUri = stableAudio
            } else {
                val stableVideo = app.audioExtractor.ensureStableVideoUri(shared.uri, shared.hasPersistableGrant)
                pendingPickedAudioUri = null
                pendingCoverImageUri = null
                pendingPickedVideoUri = stableVideo
            }
            safePopBackToHome()
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    fun ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    fun handlePickedDocumentFromFileManager(uri: Uri) {
        val persistableGranted = try {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            true
        } catch (_: Exception) {
            false
        }
        scope.launch {
            when (app.audioExtractor.inspectPickedMedia(uri)) {
                PickedMediaKind.VIDEO -> {
                    val stableVideoUri = app.audioExtractor.ensureStableVideoUri(uri, persistableGranted)
                    pendingPickedAudioUri = null
                    pendingCoverImageUri = null
                    pendingPickedVideoUri = stableVideoUri
                }
                PickedMediaKind.AUDIO_ONLY -> {
                    val stableAudioUri = app.audioExtractor.ensureStableAudioUri(uri, persistableGranted)
                    pendingPickedVideoUri = null
                    pendingCoverImageUri = null
                    pendingPickedAudioUri = stableAudioUri
                }
                PickedMediaKind.UNSUPPORTED -> {
                    Toast.makeText(
                        context,
                        "فایل انتخاب‌شده ویدیو یا فایل صوتی معتبر نیست. لطفاً یک فایل ویدیو یا صدا (M4A, MP3, WAV, OGG, MP4) انتخاب کنید.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    val videoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            val persistable = try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                true
            } catch (_: Exception) {
                false
            }
            scope.launch {
                val stableUri = app.audioExtractor.ensureStableVideoUri(uri, persistable)
                pendingPickedAudioUri = null
                pendingCoverImageUri = null
                pendingPickedVideoUri = stableUri
            }
        }
    }

    // Universal System File Manager picker ("*/*" so Samsung Voice Recorder .m4a, Telegram .ogg/.opus,
    // WhatsApp voices, and .mkv/.mp4 videos are NEVER greyed out — auto-detects Video vs Audio!)
    val videoFileManagerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) handlePickedDocumentFromFileManager(uri)
    }

    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) handlePickedDocumentFromFileManager(uri)
    }

    val coverImagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            pendingCoverImageUri = uri
        }
    }

    val srtForVideoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { subtitleUri: Uri? ->
        val vidUri = pendingSrtVideoUri
        pendingSrtVideoUri = null
        if (subtitleUri != null && vidUri != null) {
            scope.launch {
                try {
                    val created = app.transcriptionPipeline.createProjectFromSubtitleFile(
                        videoUri = vidUri,
                        subtitleUri = subtitleUri,
                        initialPreset = transcriptionOptions.initialPreset
                    )
                    app.projectRepository.saveProject(created)
                    navController.navigate(Routes.editor(created.id))
                } catch (e: Exception) {
                    Toast.makeText(
                        context,
                        e.localizedMessage ?: "خطا در خواندن فایل زیرنویس",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    NavHost(
        navController = navController,
        startDestination = Routes.HOME
    ) {
        composable(Routes.HOME) {
            HomeScreen(
                projectsFlow = projectsStateFlow,
                activeModelFlow = app.modelManager.activeModel,
                bgTranscriptionFlow = app.jobCoordinator.transcriptionState,
                bgExportFlow = app.jobCoordinator.exportState,
                vocabularyStore = app.vocabularyStore,
                pendingPickedVideoUri = pendingPickedVideoUri,
                pendingPickedAudioUri = pendingPickedAudioUri,
                pendingCoverImageUri = pendingCoverImageUri,
                options = transcriptionOptions,
                onOptionsChange = { transcriptionOptions = it },
                onPickVideoClick = {
                    try {
                        videoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                        )
                    } catch (_: ActivityNotFoundException) {
                        Toast.makeText(context, "گالری گوشی در دسترس نیست؛ از گزینه «فایل منیجر» استفاده کنید", Toast.LENGTH_SHORT).show()
                    }
                },
                onPickVideoFromFileManagerClick = {
                    try {
                        videoFileManagerLauncher.launch(arrayOf("*/*"))
                    } catch (_: ActivityNotFoundException) {
                        Toast.makeText(context, "فایل منیجر سیستمی روی این دستگاه یافت نشد", Toast.LENGTH_SHORT).show()
                    }
                },
                onPickAudioClick = {
                    try {
                        audioPickerLauncher.launch(arrayOf("*/*"))
                    } catch (_: ActivityNotFoundException) {
                        Toast.makeText(context, "فایل منیجر سیستمی برای انتخاب فایل صوتی یافت نشد", Toast.LENGTH_SHORT).show()
                    }
                },
                onPickCoverImageClick = {
                    try {
                        coverImagePickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    } catch (_: ActivityNotFoundException) {
                        Toast.makeText(context, "انتخاب‌گر عکس روی این دستگاه در دسترس نیست", Toast.LENGTH_SHORT).show()
                    }
                },
                onConfirmStartTranscription = { uri, opts ->
                    pendingPickedVideoUri = null
                    ensureNotificationPermission()
                    app.jobCoordinator.startTranscription(uri, opts)
                    navController.navigate(Routes.TRANSCRIBE)
                },
                onConfirmStartAudioOnly = { audioUri, opts ->
                    pendingPickedAudioUri = null
                    pendingCoverImageUri = null
                    ensureNotificationPermission()
                    app.jobCoordinator.startAudioOnlyTranscription(audioUri, opts)
                    navController.navigate(Routes.TRANSCRIBE)
                },
                onConfirmStartAudiogram = { audioUri, coverUri, opts ->
                    pendingPickedAudioUri = null
                    pendingCoverImageUri = null
                    ensureNotificationPermission()
                    app.jobCoordinator.startAudiogramAndTranscription(audioUri, coverUri, opts)
                    navController.navigate(Routes.TRANSCRIBE)
                },
                onImportSubtitleForPendingVideo = { vidUri ->
                    pendingPickedVideoUri = null
                    pendingSrtVideoUri = vidUri
                    try {
                        srtForVideoLauncher.launch(arrayOf("*/*"))
                    } catch (_: ActivityNotFoundException) {
                        pendingSrtVideoUri = null
                        Toast.makeText(context, "فایل منیجر سیستمی برای انتخاب فایل زیرنویس یافت نشد", Toast.LENGTH_SHORT).show()
                    }
                },
                onDismissPendingMedia = {
                    pendingPickedVideoUri = null
                    pendingPickedAudioUri = null
                    pendingCoverImageUri = null
                },
                onOpenActiveTranscription = {
                    navController.navigate(Routes.TRANSCRIBE)
                },
                onOpenModelManager = {
                    navController.navigate(Routes.MODELS)
                },
                onOpenHelpGuide = {
                    navController.navigate(Routes.HELP)
                },
                onOpenProject = { projectId ->
                    app.jobCoordinator.consumeTranscriptionCompletion()
                    navController.navigate(Routes.editor(projectId))
                },
                onRenameProject = { projectId, newTitle ->
                    scope.launch { app.projectRepository.renameProject(projectId, newTitle) }
                },
                onDuplicateProject = { projectId ->
                    scope.launch { app.projectRepository.duplicateProject(projectId) }
                },
                onDeleteProject = { projectId ->
                    scope.launch {
                        val deleting = app.projectRepository.getProject(projectId)
                        app.projectRepository.deleteProject(projectId)
                        // Clean up orphaned private imported media/audio/audiogram file if no other project uses it
                        val uriStr = deleting?.videoUri
                        if (uriStr != null && uriStr.startsWith("file://")) {
                            val stillUsed = projectsStateFlow.value.any { it.id != projectId && it.videoUri == uriStr }
                            if (!stillUsed) {
                                withContext(Dispatchers.IO) {
                                    try {
                                        val file = Uri.parse(uriStr).path?.let { File(it) }
                                        val privRoot = app.filesDir.canonicalPath
                                        if (file != null && file.exists() && file.canonicalPath.startsWith(privRoot)) {
                                            file.delete()
                                        }
                                    } catch (_: Exception) {
                                    }
                                }
                            }
                        }
                    }
                }
            )
        }

        composable(Routes.MODELS) {
            ModelManagerScreen(
                modelManager = app.modelManager,
                onBack = { safePopBack() }
            )
        }

        composable(Routes.HELP) {
            HelpGuideScreen(
                onBack = { safePopBack() }
            )
        }

        composable(Routes.TRANSCRIBE) {
            TranscribeScreen(
                jobCoordinator = app.jobCoordinator,
                onCompleted = { projectId ->
                    navController.navigate(Routes.editor(projectId)) {
                        popUpTo(Routes.HOME) { inclusive = false }
                    }
                },
                onMinimizeToBackground = { safePopBackToHome() },
                onCancelAndBack = { safePopBackToHome() },
                onOpenModelManager = { navController.navigate(Routes.MODELS) }
            )
        }

        composable(
            route = Routes.EDITOR,
            arguments = listOf(navArgument("projectId") { type = NavType.StringType })
        ) { backStackEntry ->
            val projectId = backStackEntry.arguments?.getString("projectId") ?: return@composable
            val vm: EditorViewModel = viewModel(
                key = projectId,
                factory = EditorViewModel.Factory(
                    projectId = projectId,
                    repository = app.projectRepository,
                    jobCoordinator = app.jobCoordinator
                )
            )
            EditorScreen(
                viewModel = vm,
                subtitleRenderer = app.subtitleRenderer,
                fontRegistry = app.fontRegistry,
                audioExtractor = app.audioExtractor,
                videoExporter = app.videoExporter,
                onOpenHelp = { navController.navigate(Routes.HELP) },
                onBack = { safePopBackToHome() }
            )
        }
    }
}
