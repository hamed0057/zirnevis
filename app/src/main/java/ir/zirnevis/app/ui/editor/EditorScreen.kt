package ir.zirnevis.app.ui.editor

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.text.TextPaint
import android.view.LayoutInflater
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Forward5
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Replay5
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import ir.zirnevis.app.R
import ir.zirnevis.app.domain.model.ExportAspectRatio
import ir.zirnevis.app.domain.model.FrameFitMode
import ir.zirnevis.app.domain.model.PersianFontFamily
import ir.zirnevis.app.domain.model.SubtitleCue
import ir.zirnevis.app.domain.model.TimedWord
import ir.zirnevis.app.domain.text.SrtFormatter
import ir.zirnevis.app.engine.audio.AudioWaveformExtractor
import ir.zirnevis.app.engine.audio.VideoAudioExtractor
import ir.zirnevis.app.engine.export.VideoExporter
import ir.zirnevis.app.engine.renderer.PersianFontRegistry
import ir.zirnevis.app.engine.renderer.RenderedSubtitleHit
import ir.zirnevis.app.engine.renderer.SubtitleCanvasRenderer
import ir.zirnevis.app.engine.service.BackgroundExportState
import ir.zirnevis.app.ui.editor.components.AppearanceControlsSheet
import ir.zirnevis.app.ui.editor.components.ExportPanelSheet
import ir.zirnevis.app.ui.editor.components.FramingSheet
import ir.zirnevis.app.ui.editor.components.StyleGallerySheet
import ir.zirnevis.app.ui.editor.components.SubtitleTextEditorSheet
import ir.zirnevis.app.ui.theme.ZirnevisPalette
import ir.zirnevis.app.ui.theme.toPersian
import ir.zirnevis.app.ui.theme.toPersianDigits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class EditorTool(val title: String, val icon: ImageVector) {
    STYLES("طرح‌ها", Icons.Rounded.AutoAwesome),
    FRAMING("کادر و برش", Icons.Rounded.AspectRatio),
    TEXT("متن", Icons.Rounded.EditNote),
    APPEARANCE("ظاهر", Icons.Rounded.Palette),
    EXPORT("خروجی", Icons.Rounded.IosShare)
}

@Composable
fun EditorScreen(
    viewModel: EditorViewModel,
    subtitleRenderer: SubtitleCanvasRenderer,
    fontRegistry: PersianFontRegistry,
    audioExtractor: VideoAudioExtractor,
    videoExporter: VideoExporter,
    onOpenHelp: () -> Unit,
    onBack: () -> Unit
) {
    val project by viewModel.project.collectAsState()
    val customStyles by viewModel.customStyles.collectAsState()
    val exportState by viewModel.exportState.collectAsState()
    val canUndo by viewModel.canUndo.collectAsState()
    val canRedo by viewModel.canRedo.collectAsState()

    // Starts collapsed (null) so the video preview stage stays LARGE (CapCut-style)!
    // Opens on tapping any dock icon, and collapses automatically when playing video or tapping again.
    var activeTool by remember { mutableStateOf<EditorTool?>(null) }
    var currentPosMs by remember { mutableLongStateOf(0L) }
    var isPlaying by remember { mutableStateOf(false) }
    var isDraggingSubtitle by remember { mutableStateOf(false) }
    var lastTransformTickMs by remember { mutableLongStateOf(0L) }
    var showSafeZone by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var timelineZoom by remember { mutableFloatStateOf(1f) }
    var waveformPeaks by remember(project?.videoUri) {
        mutableStateOf(project?.videoUri?.let { AudioWaveformExtractor.getCached(it) } ?: FloatArray(0))
    }
    var previewBoxSize by remember { mutableStateOf(IntSize.Zero) }
    var blurPreviewBackdrop by remember { mutableStateOf<Bitmap?>(null) }
    var editingOnCanvasCueId by remember { mutableStateOf<String?>(null) }
    var playerErrorMsg by remember { mutableStateOf<String?>(null) }
    val lastRenderedHit = remember { AtomicReference<RenderedSubtitleHit?>(null) }

    val context = LocalContext.current
    val density = LocalDensity.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // Clear any stale completed/error export state left over from a previous project
    LaunchedEffect(project?.id) {
        val pid = project?.id ?: return@LaunchedEffect
        val st = exportState
        val belongsToOther = when (st) {
            is BackgroundExportState.VideoSuccess -> st.projectId != pid
            is BackgroundExportState.FileSuccess -> st.projectId != pid
            is BackgroundExportState.Error -> st.projectId != pid
            else -> false
        }
        if (belongsToOther) {
            viewModel.resetExportState()
        }
    }

    // Auto-clear dragging HUD state smoothly 240ms after fingers lift from transform gesture
    LaunchedEffect(lastTransformTickMs) {
        if (lastTransformTickMs > 0L) {
            isDraggingSubtitle = true
            delay(240L)
            isDraggingSubtitle = false
        }
    }

    // Load real audio waveform peaks asynchronously for the zoomable Editor timeline
    LaunchedEffect(project?.videoUri) {
        val uri = project?.videoUri ?: return@LaunchedEffect
        if (waveformPeaks.isEmpty()) {
            waveformPeaks = AudioWaveformExtractor.extractOrCached(uri, audioExtractor)
        }
    }

    val hintPillTextPaint = remember(fontRegistry, density) {
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = with(density) { 11.5.dp.toPx() }
            textAlign = Paint.Align.CENTER
            typeface = fontRegistry.getTypeface(PersianFontFamily.VAZIRMATN_BOLD)
        }
    }
    val hintPillBgPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = 0xD90E111B.toInt()
        }
    }
    val hintPillBorderPaint = remember(density) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = with(density) { 1.dp.toPx() }
            color = 0xCC38BDF8.toInt()
        }
    }

    // CRITICAL FOR 4K HEVC PHONES: Release ExoPlayer's hardware video decoder while Transformer is exporting
    // so Android never runs out of 4K hardware decoder instances (eliminates VideoDecoder CodecException!).
    val isExportingVideoNow = exportState is BackgroundExportState.ExportingVideo

    val exoPlayer = remember(project?.videoUri, isExportingVideoNow) {
        playerErrorMsg = null
        if (isExportingVideoNow) {
            null
        } else {
            project?.let { p ->
                val isForegroundNow = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                ExoPlayer.Builder(context).build().apply {
                    setMediaItem(MediaItem.fromUri(Uri.parse(p.videoUri)))
                    repeatMode = Player.REPEAT_MODE_ONE
                    if (currentPosMs > 0L) seekTo(currentPosMs)
                    prepare()
                    // CRITICAL: NEVER auto-play audio if Activity is in background / screen off!
                    playWhenReady = isForegroundNow
                }
            }
        }
    }

    // Automatically pause playback & flush project save whenever app leaves foreground
    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                exoPlayer?.pause()
                viewModel.saveNow()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Load a lightweight cover frame for live Blur Background preview in Editor
    LaunchedEffect(project?.videoUri, project?.frameFitMode, project?.isAudioOnly) {
        val p = project
        if (p != null && !p.isAudioOnly && p.frameFitMode == FrameFitMode.BLUR_BG && blurPreviewBackdrop == null) {
            blurPreviewBackdrop = withContext(Dispatchers.IO) {
                try {
                    val r = MediaMetadataRetriever()
                    try {
                        r.setDataSource(context, Uri.parse(p.videoUri))
                        r.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    } finally {
                        r.release()
                    }
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlayerError(error: PlaybackException) {
                playerErrorMsg = "فایل ویدیوی اصلی در حافظه گوشی پیدا نشد یا دسترسی آن منقضی شده است."
                isPlaying = false
            }
        }
        exoPlayer?.addListener(listener)
        onDispose {
            viewModel.saveNow()
            exoPlayer?.removeListener(listener)
            exoPlayer?.release()
        }
    }

    LaunchedEffect(exoPlayer, lifecycleOwner) {
        while (exoPlayer != null) {
            if (!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && exoPlayer.isPlaying) {
                exoPlayer.pause()
            }
            val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
            val curProj = viewModel.project.value
            if (curProj != null && curProj.isTrimmed() && exoPlayer.isPlaying) {
                val tStart = curProj.trimStartMs
                val tEnd = curProj.effectiveTrimEndMs()
                if (pos < tStart || pos >= tEnd) {
                    exoPlayer.seekTo(tStart)
                }
            }
            currentPosMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            isPlaying = exoPlayer.isPlaying
            delay(16L)
        }
    }

    val currentProject = project
    if (currentProject == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(color = ZirnevisPalette.Primary)
        }
        return
    }

    val durationMs = (currentProject.durationMs.takeIf { it > 0L }
        ?: exoPlayer?.duration?.coerceAtLeast(1L)
        ?: 1L)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // 1. Minimal CapCut Top Header: Back + Tappable Title (Rename) + Undo/Redo + Safe Zone + Help + Save
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                IconButton(
                    onClick = {
                        viewModel.saveNow()
                        onBack()
                    },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "بازگشت", tint = Color.White)
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showRenameDialog = true }
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = currentProject.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Icon(
                            Icons.Rounded.Edit,
                            contentDescription = "تغییر نام",
                            tint = ZirnevisPalette.TextSecondary,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                    Text(
                        text = "کادر: ${currentProject.aspectRatio.ratioLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = ZirnevisPalette.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                // Undo / Redo buttons
                IconButton(
                    onClick = viewModel::undo,
                    enabled = canUndo,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.Undo,
                        contentDescription = "برگشت",
                        tint = if (canUndo) Color.White else ZirnevisPalette.TextSecondary.copy(alpha = 0.35f),
                        modifier = Modifier.size(19.dp)
                    )
                }
                IconButton(
                    onClick = viewModel::redo,
                    enabled = canRedo,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.Redo,
                        contentDescription = "جلو",
                        tint = if (canRedo) Color.White else ZirnevisPalette.TextSecondary.copy(alpha = 0.35f),
                        modifier = Modifier.size(19.dp)
                    )
                }

                // Safe Zone Overlay Toggle
                Surface(
                    onClick = { showSafeZone = !showSafeZone },
                    shape = RoundedCornerShape(9.dp),
                    color = if (showSafeZone) ZirnevisPalette.AccentCyan.copy(alpha = 0.22f) else Color(0xFF181B26),
                    border = BorderStroke(
                        1.dp,
                        if (showSafeZone) ZirnevisPalette.AccentCyan else Color.White.copy(alpha = 0.1f)
                    )
                ) {
                    Box(modifier = Modifier.padding(6.dp), contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Rounded.GridOn,
                            contentDescription = "منطقه امن ریلز",
                            tint = if (showSafeZone) ZirnevisPalette.AccentCyan else ZirnevisPalette.TextSecondary,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }

                // Quick Help Guide Icon
                IconButton(
                    onClick = {
                        exoPlayer?.pause()
                        onOpenHelp()
                    },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.HelpOutline,
                        contentDescription = "راهنما",
                        tint = ZirnevisPalette.TextSecondary,
                        modifier = Modifier.size(19.dp)
                    )
                }

                // Export CTA
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(11.dp))
                        .background(Brush.horizontalGradient(listOf(ZirnevisPalette.Primary, ZirnevisPalette.PrimaryMagenta)))
                        .clickable { activeTool = EditorTool.EXPORT }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Text("ذخیره", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = Color.White)
                }
            }
        }

        // 2. Cinema Black Stage with Pixel-Exact 8-Ratio Fitting, Live Blur BG, Zoom/Mirror & Safe Zone
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 14.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            val frameRatio = currentProject.aspectRatio.computeFloatRatio(
                srcWidth = currentProject.videoWidth,
                srcHeight = currentProject.videoHeight
            ).coerceIn(0.35f, 2.8f)
            val resizeMode = when (currentProject.frameFitMode) {
                FrameFitMode.CROP_FILL -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                FrameFitMode.FIT, FrameFitMode.BLUR_BG -> AspectRatioFrameLayout.RESIZE_MODE_FIT
            }

            // Compute exact aspect-preserving stage box inside available maxWidth x maxHeight
            // (prevents 16:9 & 21:9 overflow when the bottom tool drawer is collapsed!)
            val availW = maxWidth.value.coerceAtLeast(1f)
            val availH = maxHeight.value.coerceAtLeast(1f)
            val stageW = if (availW / availH > frameRatio) (availH * frameRatio).dp else maxWidth
            val stageH = if (availW / availH > frameRatio) maxHeight else (availW / frameRatio).dp

            Box(
                modifier = Modifier
                    .size(width = stageW, height = stageH)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF0A0A0E))
                    .onSizeChanged { previewBoxSize = it }
                    .pointerInput(currentProject.id, exoPlayer) {
                        val sidePadPx = with(density) { 24.dp.toPx() }
                        val verticalPillPadPx = with(density) { 48.dp.toPx() }
                        detectTapGestures(
                            onTap = { tapOffset ->
                                val hit = lastRenderedHit.get()
                                if (hit != null) {
                                    val expanded = RectF(
                                        hit.bounds.left - sidePadPx,
                                        hit.bounds.top - verticalPillPadPx,
                                        hit.bounds.right + sidePadPx,
                                        hit.bounds.bottom + verticalPillPadPx
                                    )
                                    if (expanded.contains(tapOffset.x, tapOffset.y)) {
                                        exoPlayer?.pause()
                                        editingOnCanvasCueId = hit.cue.id
                                        return@detectTapGestures
                                    }
                                }
                                exoPlayer?.let { p ->
                                    if (p.isPlaying) {
                                        p.pause()
                                    } else {
                                        // Automatically collapse tool drawer when pressing Play for full-size viewing!
                                        if (activeTool != EditorTool.EXPORT) activeTool = null
                                        p.play()
                                    }
                                }
                            }
                        )
                    }
                    .pointerInput(currentProject.id) {
                        // panZoomLock = true prevents accidental rotation while moving or pinching!
                        detectTransformGestures(panZoomLock = true) { _, pan, zoom, rotation ->
                            val w = previewBoxSize.width.coerceAtLeast(1).toFloat()
                            val h = previewBoxSize.height.coerceAtLeast(1).toFloat()
                            val style = viewModel.project.value?.styleConfig ?: return@detectTransformGestures

                            var nextX = (style.positionX + pan.x / w).coerceIn(0.12f, 0.88f)
                            val nextY = (style.positionY + pan.y / h).coerceIn(0.10f, 0.92f)
                            if (abs(nextX - 0.5f) < 0.025f) nextX = 0.5f

                            val nextSize = if (abs(zoom - 1f) > 0.008f) {
                                (style.fontSizeSp * zoom).coerceIn(18f, 72f)
                            } else style.fontSizeSp

                            var nextRot = if (abs(rotation) > 1.8f) {
                                (style.rotationDegrees + rotation).coerceIn(-25f, 25f)
                            } else style.rotationDegrees
                            if (abs(nextRot) < 5f && abs(rotation) > 1.8f) nextRot = 0f

                            lastTransformTickMs = System.currentTimeMillis()
                            viewModel.updateSubtitleTransform(nextX, nextY, nextSize, nextRot)
                        }
                    }
            ) {
                // Live Blur Background Layer when BLUR_BG is selected
                if (!currentProject.isAudioOnly &&
                    currentProject.aspectRatio != ExportAspectRatio.ORIGINAL &&
                    currentProject.frameFitMode == FrameFitMode.BLUR_BG &&
                    blurPreviewBackdrop != null
                ) {
                    Image(
                        bitmap = blurPreviewBackdrop!!.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .blur(currentProject.blurBgRadius.coerceIn(8f, 36f).dp)
                    )
                }

                // Foreground Video OR Studio Audio-Only Backdrop Stage OR Hardware-Release Export Stage
                if (isExportingVideoNow) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0xFF0A0D16)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(16.dp)
                        ) {
                            CircularProgressIndicator(color = ZirnevisPalette.Primary)
                            Text(
                                text = "در حال رندر ویدیو با حداکثر قدرت سخت‌افزار...",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                } else if (currentProject.isAudioOnly) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color(0xFF101728), Color(0xFF0C101B), Color(0xFF070910))
                                )
                            )
                    ) {
                        Surface(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 12.dp),
                            shape = RoundedCornerShape(20.dp),
                            color = Color(0x99121826),
                            border = BorderStroke(1.dp, ZirnevisPalette.AccentCyan.copy(alpha = 0.35f))
                        ) {
                            Text(
                                text = "🎙️ حالت صدا به زیرنویس • آماده خروجی پرده‌سبز / SRT",
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = ZirnevisPalette.AccentCyan
                            )
                        }
                    }
                } else if (exoPlayer != null) {
                    val srcRatio = (currentProject.videoWidth.coerceAtLeast(1).toFloat() /
                        currentProject.videoHeight.coerceAtLeast(1).toFloat()).coerceIn(0.35f, 2.8f)
                    val videoZoom = currentProject.videoZoom.coerceIn(1.0f, 1.8f)
                    val mirrorSign = if (currentProject.mirrorVideoHorizontally) -1f else 1f
                    val isBlurBgMode = currentProject.aspectRatio != ExportAspectRatio.ORIGINAL &&
                        currentProject.frameFitMode == FrameFitMode.BLUR_BG

                    val fgContainerModifier = if (isBlurBgMode) {
                        val sW = stageW.value.coerceAtLeast(1f)
                        val sH = stageH.value.coerceAtLeast(1f)
                        val fgW = if (sW / sH > srcRatio) (sH * srcRatio).dp else stageW
                        val fgH = if (sW / sH > srcRatio) stageH else (sW / srcRatio).dp
                        Modifier
                            .align(Alignment.Center)
                            .size(width = fgW, height = fgH)
                            .clipToBounds()
                    } else {
                        Modifier
                            .fillMaxSize()
                            .clipToBounds()
                    }
                    Box(modifier = fgContainerModifier) {
                        AndroidView(
                            factory = { ctx ->
                                (LayoutInflater.from(ctx).inflate(R.layout.view_texture_player, null) as PlayerView).apply {
                                    this.resizeMode = resizeMode
                                    this.player = exoPlayer
                                }
                            },
                            update = { view ->
                                view.player = exoPlayer
                                view.resizeMode = resizeMode
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = videoZoom * mirrorSign
                                    scaleY = videoZoom
                                }
                        )
                    }
                }

                // Live Subtitle Canvas + Interactive Selection Frame + Magnetic Snap + Safe Zone Guide
                if (!isExportingVideoNow) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val fallbackCue = if (!isPlaying) {
                        SubtitleCanvasRenderer.findNearestCue(currentProject.cues, currentPosMs)
                    } else null
                    val hit = subtitleRenderer.drawFrame(
                        canvas = drawContext.canvas.nativeCanvas,
                        canvasWidth = size.width,
                        canvasHeight = size.height,
                        timeMs = currentPosMs,
                        cues = currentProject.cues,
                        config = currentProject.styleConfig,
                        previewFallbackCue = fallbackCue
                    )
                    lastRenderedHit.set(hit)

                    // CapCut-style interactive dashed selection frame + crisp non-clipping Edit badge (preview only!)
                    if (hit != null && (!isPlaying || isDraggingSubtitle)) {
                        val framePad = 8.dp.toPx()
                        val boxLeft = (hit.bounds.left - framePad).coerceAtLeast(4f)
                        val boxTop = (hit.bounds.top - framePad).coerceAtLeast(4f)
                        val boxRight = (hit.bounds.right + framePad).coerceAtMost(size.width - 4f)
                        val boxBottom = (hit.bounds.bottom + framePad).coerceAtMost(size.height - 4f)
                        val boxW = (boxRight - boxLeft).coerceAtLeast(20f)
                        val boxH = (boxBottom - boxTop).coerceAtLeast(20f)
                        val rotDeg = currentProject.styleConfig.rotationDegrees

                        withTransform({
                            if (abs(rotDeg) > 0.25f) {
                                rotate(rotDeg, pivot = Offset(hit.bounds.centerX(), hit.bounds.centerY()))
                            }
                        }) {
                            drawRoundRect(
                                color = if (isDraggingSubtitle) Color(0xE6FFD43B) else Color(0xCCFFFFFF),
                                topLeft = Offset(boxLeft, boxTop),
                                size = Size(boxW, boxH),
                                cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx()),
                                style = androidx.compose.ui.graphics.drawscope.Stroke(
                                    width = 1.6.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 7f))
                                )
                            )
                        }

                        val rotInt = rotDeg.roundToInt()
                        val pillLabel = if (isDraggingSubtitle) {
                            if (rotInt != 0) {
                                "سایز ${currentProject.styleConfig.fontSizeSp.roundToInt().toPersian()} • ${rotInt.toPersian()}°"
                            } else {
                                "سایز ${currentProject.styleConfig.fontSizeSp.roundToInt().toPersian()}"
                            }
                        } else {
                            "✎ ویرایش متن"
                        }
                        val baseTextSize = 11.dp.toPx()
                        hintPillTextPaint.textSize = baseTextSize
                        val maxPillW = (size.width - 14f).coerceAtLeast(60f)
                        val pillPadH = 10.dp.toPx()
                        var pillTextW = hintPillTextPaint.measureText(pillLabel)
                        if (pillTextW + pillPadH * 2f > maxPillW) {
                            val shrink = ((maxPillW - pillPadH * 2f) / pillTextW.coerceAtLeast(1f)).coerceIn(0.65f, 1f)
                            hintPillTextPaint.textSize = baseTextSize * shrink
                            pillTextW = hintPillTextPaint.measureText(pillLabel)
                        }
                        val pillH = 23.dp.toPx()
                        val pillW = (pillTextW + pillPadH * 2f).coerceAtMost(maxPillW)
                        val pillCenterX = ((boxLeft + boxRight) * 0.5f)
                            .coerceIn(pillW * 0.5f + 6f, (size.width - pillW * 0.5f - 6f).coerceAtLeast(pillW * 0.5f + 6f))
                        val placeAbove = boxTop > pillH + 10.dp.toPx()
                        val pillTop = if (placeAbove) {
                            boxTop - pillH - 6.dp.toPx()
                        } else {
                            (boxBottom + 6.dp.toPx()).coerceAtMost(size.height - pillH - 4f)
                        }
                        val pillRect = RectF(
                            pillCenterX - pillW * 0.5f,
                            pillTop,
                            pillCenterX + pillW * 0.5f,
                            pillTop + pillH
                        )
                        val nativeCanvas = drawContext.canvas.nativeCanvas
                        val radius = pillH * 0.5f
                        nativeCanvas.drawRoundRect(pillRect, radius, radius, hintPillBgPaint)
                        nativeCanvas.drawRoundRect(pillRect, radius, radius, hintPillBorderPaint)
                        val fm = hintPillTextPaint.fontMetrics
                        val textY = pillRect.centerY() - (fm.ascent + fm.descent) * 0.5f
                        nativeCanvas.drawText(pillLabel, pillRect.centerX(), textY, hintPillTextPaint)
                    }

                    if (isDraggingSubtitle && abs(currentProject.styleConfig.positionX - 0.5f) < 0.01f) {
                        drawLine(
                            color = Color(0xCCFFD43B),
                            start = Offset(size.width * 0.5f, 0f),
                            end = Offset(size.width * 0.5f, size.height),
                            strokeWidth = 2f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f))
                        )
                    }

                    // Instagram Reels & TikTok Safe Zone Danger Overlays
                    if (showSafeZone) {
                        val dangerFill = Color(0x45EF4444)
                        val guideStroke = Color(0xCC38BDF8)
                        val topBarH = size.height * 0.11f
                        val bottomCaptionH = size.height * 0.21f
                        val sideButtonsW = size.width * 0.17f

                        // Top camera / reels bar danger zone
                        drawRect(dangerFill, Offset.Zero, Size(size.width, topBarH))
                        // Bottom username + caption danger zone
                        drawRect(dangerFill, Offset(0f, size.height - bottomCaptionH), Size(size.width, bottomCaptionH))
                        // Right-edge like/comment/share buttons danger zone (standard Instagram Reels)
                        drawRect(
                            dangerFill,
                            Offset(size.width - sideButtonsW, size.height * 0.48f),
                            Size(sideButtonsW, size.height - bottomCaptionH - size.height * 0.48f)
                        )
                        // Crisp Safe Zone dashed perimeter box
                        drawRect(
                            color = guideStroke,
                            topLeft = Offset(size.width * 0.05f, topBarH),
                            size = Size(size.width * 0.78f, size.height - topBarH - bottomCaptionH),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(
                                width = 2f,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
                            )
                        )
                    }
                }
                }

                if (playerErrorMsg != null && !isExportingVideoNow) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(16.dp),
                        shape = RoundedCornerShape(14.dp),
                        color = Color(0xE6141722),
                        border = BorderStroke(1.dp, ZirnevisPalette.DangerRed.copy(alpha = 0.6f))
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = ZirnevisPalette.DangerRed, modifier = Modifier.size(30.dp))
                            Text(
                                text = playerErrorMsg.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                } else if (!isExportingVideoNow && !isPlaying && currentProject.styleConfig.positionY !in 0.38f..0.62f) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.48f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = "پخش", tint = Color.White, modifier = Modifier.size(28.dp))
                    }
                }
            }
        }

        // 3. Transport Bar & Visual CapCut Subtitle Timeline Rail (always LTR so timestamps & -5s/+5s align with playhead!)
        Surface(color = Color(0xFF0D0F16), modifier = Modifier.fillMaxWidth()) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = SrtFormatter.formatCompactTime(currentPosMs).toPersianDigits(),
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White
                        )

                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            IconButton(
                                onClick = {
                                    val target = (currentPosMs - 5_000L).coerceAtLeast(0L)
                                    currentPosMs = target
                                    exoPlayer?.seekTo(target)
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Rounded.Replay5, contentDescription = "-5s", tint = ZirnevisPalette.TextSecondary)
                            }

                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(Color.White)
                                    .clickable {
                                        exoPlayer?.let { p ->
                                            if (p.isPlaying) {
                                                p.pause()
                                            } else {
                                                // Auto-close tool panel when user hits Play so video expands full-size!
                                                if (activeTool != EditorTool.EXPORT) activeTool = null
                                                p.play()
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    tint = Color.Black,
                                    modifier = Modifier.size(22.dp)
                                )
                            }

                            IconButton(
                                onClick = {
                                    val target = (currentPosMs + 5_000L).coerceAtMost(durationMs)
                                    currentPosMs = target
                                    exoPlayer?.seekTo(target)
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Rounded.Forward5, contentDescription = "+5s", tint = ZirnevisPalette.TextSecondary)
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            // Timeline zoom cycler: 1x -> 2x -> 4x
                            Surface(
                                onClick = {
                                    timelineZoom = when {
                                        timelineZoom < 1.5f -> 2f
                                        timelineZoom < 3f -> 4f
                                        else -> 1f
                                    }
                                },
                                shape = RoundedCornerShape(7.dp),
                                color = if (timelineZoom > 1.1f) ZirnevisPalette.AccentCyan.copy(alpha = 0.2f) else ZirnevisPalette.SurfaceElevated,
                                border = BorderStroke(
                                    1.dp,
                                    if (timelineZoom > 1.1f) ZirnevisPalette.AccentCyan else ZirnevisPalette.Divider
                                )
                            ) {
                                Text(
                                    text = "${timelineZoom.toInt().toPersian()}x",
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (timelineZoom > 1.1f) ZirnevisPalette.AccentCyan else ZirnevisPalette.TextSecondary
                                )
                            }
                            Text(
                                text = SrtFormatter.formatCompactTime(durationMs).toPersianDigits(),
                                style = MaterialTheme.typography.labelMedium,
                                color = ZirnevisPalette.TextSecondary
                            )
                        }
                    }

                    VisualCueTimelineTrack(
                        cues = currentProject.cues,
                        waveformPeaks = waveformPeaks,
                        currentPosMs = currentPosMs,
                        durationMs = durationMs,
                        trimStartMs = currentProject.trimStartMs,
                        trimEndMs = currentProject.effectiveTrimEndMs(),
                        zoomLevel = timelineZoom,
                        onSeek = { targetMs ->
                            currentPosMs = targetMs
                            exoPlayer?.seekTo(targetMs)
                        }
                    )
                }
            }
        }

        // 4. Collapsible CapCut Studio Tool Drawer + Always-Accessible 5-Icon Bottom Dock
        Surface(
            color = ZirnevisPalette.Surface,
            shape = RoundedCornerShape(topStart = if (activeTool != null) 22.dp else 0.dp, topEnd = if (activeTool != null) 22.dp else 0.dp),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.06f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.navigationBarsPadding()) {
                AnimatedVisibility(
                    visible = activeTool != null,
                    enter = expandVertically(expandFrom = Alignment.Bottom) + fadeIn(),
                    exit = shrinkVertically(shrinkTowards = Alignment.Bottom) + fadeOut()
                ) {
                    val openTool = activeTool
                    if (openTool != null) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            // Sleek collapse handle header bar so user can close drawer in 1 tap
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { activeTool = null }
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = openTool.icon,
                                        contentDescription = null,
                                        tint = ZirnevisPalette.Primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = openTool.title,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = Color(0xFF1A1E2C)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Text("بستن", style = MaterialTheme.typography.labelSmall, color = ZirnevisPalette.TextSecondary)
                                        Icon(
                                            Icons.Rounded.KeyboardArrowDown,
                                            contentDescription = "بستن پنل",
                                            tint = ZirnevisPalette.TextSecondary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }

                            when (openTool) {
                                EditorTool.STYLES -> {
                                    StyleGallerySheet(
                                        currentStyle = currentProject.styleConfig,
                                        customStyles = customStyles,
                                        onApplyStylePack = viewModel::applyStylePack,
                                        onSelectPreset = viewModel::selectPreset,
                                        onSelectCustomStyle = viewModel::applyCustomStyle,
                                        onSaveCustomStyle = viewModel::saveCurrentAsCustomStyle,
                                        onDeleteCustomStyle = viewModel::deleteCustomStyle
                                    )
                                }
                                EditorTool.FRAMING -> {
                                    FramingSheet(
                                        project = currentProject,
                                        onSelectAspectRatio = viewModel::updateAspectRatio,
                                        onSelectFitMode = viewModel::updateFrameFitMode,
                                        onUpdateVideoZoom = viewModel::updateVideoZoom,
                                        onUpdateMirrorVideo = viewModel::updateMirrorVideo,
                                        onUpdateBlurBgRadius = viewModel::updateBlurBgRadius,
                                        onResetFraming = viewModel::resetFramingControls,
                                        onUpdateTrimRange = viewModel::updateTrimRange
                                    )
                                }
                                EditorTool.TEXT -> {
                                    SubtitleTextEditorSheet(
                                        project = currentProject,
                                        currentPlaybackMs = currentPosMs,
                                        onSeekTo = { ms ->
                                            currentPosMs = ms
                                            exoPlayer?.seekTo(ms)
                                        },
                                        onEditWord = viewModel::updateWord,
                                        onUpdateSecondaryText = viewModel::updateSecondaryText,
                                        onFindAndReplaceAll = viewModel::findAndReplaceAll,
                                        onSplitCue = viewModel::splitCue,
                                        onMergeCueWithNext = viewModel::mergeCueWithNext,
                                        onShiftCueTiming = viewModel::shiftCueTiming,
                                        onShiftAllTimings = viewModel::shiftAllTimings,
                                        onImportSrtContent = viewModel::importSubtitlesFromContent,
                                        onDeleteCue = viewModel::deleteCue,
                                        onAddManualCue = viewModel::addManualCue,
                                        onApplyWritingOptions = viewModel::applyWritingStyleAndFillers
                                    )
                                }
                                EditorTool.APPEARANCE -> {
                                    AppearanceControlsSheet(
                                        style = currentProject.styleConfig,
                                        fontRegistry = fontRegistry,
                                        onUpdateStyle = viewModel::updateStyleConfig,
                                        onResetPosition = viewModel::resetSubtitlePosition
                                    )
                                }
                                EditorTool.EXPORT -> {
                                    ExportPanelSheet(
                                        project = currentProject,
                                        exportState = exportState,
                                        videoExporter = videoExporter,
                                        onExportVideo = viewModel::exportVideo,
                                        onExportSrt = viewModel::exportSrt,
                                        onExportVtt = viewModel::exportVtt,
                                        onExportTranscript = viewModel::exportTranscript,
                                        onCancelExport = viewModel::cancelExport,
                                        onResetExportState = viewModel::resetExportState
                                    )
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF0A0C12))
                        .padding(horizontal = 6.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceAround,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    EditorTool.entries.forEach { tool ->
                        val selected = activeTool == tool
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) ZirnevisPalette.PrimarySoft else Color.Transparent)
                                .clickable {
                                    // Clicking active tool collapses it; clicking another opens it smoothly!
                                    activeTool = if (activeTool == tool) null else tool
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = tool.icon,
                                contentDescription = tool.title,
                                tint = if (selected) ZirnevisPalette.Primary else ZirnevisPalette.TextSecondary,
                                modifier = Modifier.size(21.dp)
                            )
                            Text(
                                text = tool.title,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) ZirnevisPalette.Primary else ZirnevisPalette.TextSecondary
                            )
                        }
                    }
                }
            }
        }
    }

    if (showRenameDialog) {
        var draftTitle by remember(currentProject.title) { mutableStateOf(currentProject.title) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            containerColor = ZirnevisPalette.SurfaceElevated,
            title = { Text("تغییر نام پروژه", color = Color.White) },
            text = {
                OutlinedTextField(
                    value = draftTitle,
                    onValueChange = { draftTitle = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("نام دلخواه پروژه") }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.renameProject(draftTitle)
                        showRenameDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ZirnevisPalette.Primary)
                ) { Text("ذخیره", color = Color.White) }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
                    Text("انصراف", color = ZirnevisPalette.TextSecondary)
                }
            }
        )
    }

    // Direct On-Video Quick Subtitle Editor Dialog (opens immediately on tapping subtitle on video!)
    val liveEditingCue = editingOnCanvasCueId?.let { id ->
        currentProject.cues.firstOrNull { it.id == id }
    }
    if (liveEditingCue != null) {
        OnCanvasCueEditDialog(
            cue = liveEditingCue,
            globalPositionY = currentProject.styleConfig.positionY,
            onDismiss = { editingOnCanvasCueId = null },
            onSaveFullCue = { newText, newSecondary ->
                viewModel.updateCueFullText(
                    cueId = liveEditingCue.id,
                    newFullText = newText,
                    secondaryText = newSecondary,
                    updateSecondary = true
                )
                editingOnCanvasCueId = null
            },
            onEditSingleWord = { word, newWordText, colorArgb, scale ->
                viewModel.updateWord(liveEditingCue.id, word.id, newWordText, colorArgb, scale)
            },
            onUpdateCuePosition = { customX, customY ->
                viewModel.updateCuePositionOverride(liveEditingCue.id, customX, customY)
            },
            onShiftTiming = { dStart, dEnd ->
                viewModel.shiftCueTiming(liveEditingCue.id, dStart, dEnd)
            },
            onDeleteCue = {
                viewModel.deleteCue(liveEditingCue.id)
                editingOnCanvasCueId = null
            }
        )
    }
}

private val ON_CANVAS_WORD_COLORS = listOf<Long?>(
    null,        // Default style color
    0xFFFF3B5CL, // Coral Red
    0xFFFFE135L, // Gold
    0xFF22C55EL, // Neon Green
    0xFF38BDF8L, // Cyan
    0xFFFF5733L  // Orange
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OnCanvasCueEditDialog(
    cue: SubtitleCue,
    globalPositionY: Float,
    onDismiss: () -> Unit,
    onSaveFullCue: (newFullText: String, newSecondary: String) -> Unit,
    onEditSingleWord: (word: TimedWord, newText: String, colorArgb: Long?, scale: Float) -> Unit,
    onUpdateCuePosition: (customX: Float?, customY: Float?) -> Unit,
    onShiftTiming: (deltaStartMs: Long, deltaEndMs: Long) -> Unit,
    onDeleteCue: () -> Unit
) {
    var fullText by remember(cue.id) { mutableStateOf(cue.fullText) }
    var secondaryText by remember(cue.id) { mutableStateOf(cue.secondaryText.orEmpty()) }
    var selectedWordId by remember(cue.id) { mutableStateOf<String?>(null) }

    val selectedWord = selectedWordId?.let { id -> cue.words.firstOrNull { it.id == id } }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ZirnevisPalette.SurfaceElevated,
        shape = RoundedCornerShape(22.dp),
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        Icons.Rounded.Edit,
                        contentDescription = null,
                        tint = ZirnevisPalette.Primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text("ویرایش مستقیم زیرنویس", style = MaterialTheme.typography.titleMedium, color = Color.White)
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = ZirnevisPalette.Surface
                ) {
                    Text(
                        text = "${SrtFormatter.formatCompactTime(cue.startMs)} - ${SrtFormatter.formatCompactTime(cue.endMs)}".toPersianDigits(),
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = ZirnevisPalette.AccentCyan
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = fullText,
                    onValueChange = { fullText = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("متن زیرنویس") },
                    placeholder = { Text("متن این صحنه را بنویسید...") },
                    minLines = 2,
                    maxLines = 4
                )

                // Individual word chips for quick color / emphasis highlight
                if (cue.words.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "رنگ یا تأکید اختصاصی روی هر کلمه (اختیاری):",
                            style = MaterialTheme.typography.labelMedium,
                            color = ZirnevisPalette.TextSecondary
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            cue.words.forEach { w ->
                                val isSel = w.id == selectedWordId
                                val hasEmp = w.emphasisColorArgb != null || w.emphasisScale > 1.05f
                                Surface(
                                    shape = RoundedCornerShape(9.dp),
                                    color = if (isSel) ZirnevisPalette.PrimarySoft else ZirnevisPalette.Surface,
                                    border = BorderStroke(
                                        width = if (isSel) 1.5.dp else 1.dp,
                                        color = when {
                                            isSel -> ZirnevisPalette.Primary
                                            w.emphasisColorArgb != null -> Color(w.emphasisColorArgb)
                                            else -> ZirnevisPalette.Divider
                                        }
                                    ),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(9.dp))
                                        .clickable { selectedWordId = if (isSel) null else w.id }
                                ) {
                                    Text(
                                        text = w.text,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = w.emphasisColorArgb?.let { Color(it) }
                                            ?: if (hasEmp) ZirnevisPalette.AccentGold else Color.White
                                    )
                                }
                            }
                        }

                        if (selectedWord != null) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = ZirnevisPalette.Surface,
                                border = BorderStroke(1.dp, ZirnevisPalette.Divider),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "تنظیم کلمه «${selectedWord.text}»:",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = ZirnevisPalette.AccentGold
                                    )
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        ON_CANVAS_WORD_COLORS.forEach { argb ->
                                            val isColorSel = selectedWord.emphasisColorArgb == argb
                                            Box(
                                                modifier = Modifier
                                                    .size(26.dp)
                                                    .clip(CircleShape)
                                                    .background(if (argb != null) Color(argb) else ZirnevisPalette.SurfaceHighlight)
                                                    .border(
                                                        width = if (isColorSel) 2.5.dp else 1.dp,
                                                        color = if (isColorSel) Color.White else ZirnevisPalette.Divider,
                                                        shape = CircleShape
                                                    )
                                                    .clickable {
                                                        onEditSingleWord(
                                                            selectedWord,
                                                            selectedWord.text,
                                                            argb,
                                                            selectedWord.emphasisScale
                                                        )
                                                    },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (argb == null) {
                                                    Text("×", color = Color.White, style = MaterialTheme.typography.labelSmall)
                                                }
                                            }
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text("بزرگ‌تر کردن کلمه (۱.۲۵x)", style = MaterialTheme.typography.labelMedium, color = Color.White)
                                        Switch(
                                            checked = selectedWord.emphasisScale > 1.05f,
                                            onCheckedChange = { big ->
                                                onEditSingleWord(
                                                    selectedWord,
                                                    selectedWord.text,
                                                    selectedWord.emphasisColorArgb,
                                                    if (big) 1.25f else 1f
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = secondaryText,
                    onValueChange = { secondaryText = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("خط دوم (اختیاری - دوزبانه / انگلیسی)") }
                )

                // Per-Cue Custom Position Override (move ONLY this sentence if it covers a face or graphic!)
                Surface(
                    shape = RoundedCornerShape(11.dp),
                    color = ZirnevisPalette.Surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "موقعیت اختصاصی فقط برای این جمله:",
                            style = MaterialTheme.typography.labelMedium,
                            color = ZirnevisPalette.TextSecondary
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            val presets = listOf(
                                "پیش‌فرض" to null,
                                "بالا" to 0.22f,
                                "وسط" to 0.50f,
                                "پایین" to 0.80f
                            )
                            presets.forEach { (label, targetY) ->
                                val isSelected = if (targetY == null) {
                                    cue.customPositionY == null
                                } else {
                                    cue.customPositionY != null && abs(cue.customPositionY - targetY) < 0.08f
                                }
                                Surface(
                                    onClick = { onUpdateCuePosition(null, targetY) },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (isSelected) ZirnevisPalette.PrimarySoft else ZirnevisPalette.SurfaceElevated,
                                    border = BorderStroke(
                                        1.dp,
                                        if (isSelected) ZirnevisPalette.Primary else ZirnevisPalette.Divider
                                    )
                                ) {
                                    Text(
                                        text = label,
                                        modifier = Modifier.padding(vertical = 5.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isSelected) ZirnevisPalette.Primary else Color.White,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                        if (cue.customPositionY != null) {
                            Slider(
                                value = cue.customPositionY,
                                onValueChange = { y -> onUpdateCuePosition(cue.customPositionX, y) },
                                valueRange = 0.12f..0.90f,
                                colors = SliderDefaults.colors(
                                    thumbColor = ZirnevisPalette.Primary,
                                    activeTrackColor = ZirnevisPalette.Primary
                                )
                            )
                        }
                    }
                }

                // Quick timing fine-tune for this cue
                Surface(
                    shape = RoundedCornerShape(11.dp),
                    color = ZirnevisPalette.Surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("شروع:", style = MaterialTheme.typography.labelSmall, color = ZirnevisPalette.TextSecondary)
                            IconButton(onClick = { onShiftTiming(-100L, 0L) }, modifier = Modifier.size(26.dp)) {
                                Icon(Icons.Rounded.Remove, contentDescription = "-0.1s", modifier = Modifier.size(15.dp))
                            }
                            Text(SrtFormatter.formatCompactTime(cue.startMs).toPersianDigits(), style = MaterialTheme.typography.labelSmall, color = ZirnevisPalette.AccentCyan)
                            IconButton(onClick = { onShiftTiming(100L, 0L) }, modifier = Modifier.size(26.dp)) {
                                Icon(Icons.Rounded.Add, contentDescription = "+0.1s", modifier = Modifier.size(15.dp))
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("پایان:", style = MaterialTheme.typography.labelSmall, color = ZirnevisPalette.TextSecondary)
                            IconButton(onClick = { onShiftTiming(0L, -100L) }, modifier = Modifier.size(26.dp)) {
                                Icon(Icons.Rounded.Remove, contentDescription = "-0.1s", modifier = Modifier.size(15.dp))
                            }
                            Text(SrtFormatter.formatCompactTime(cue.endMs).toPersianDigits(), style = MaterialTheme.typography.labelSmall, color = ZirnevisPalette.AccentCyan)
                            IconButton(onClick = { onShiftTiming(0L, 100L) }, modifier = Modifier.size(26.dp)) {
                                Icon(Icons.Rounded.Add, contentDescription = "+0.1s", modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSaveFullCue(fullText, secondaryText) },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ZirnevisPalette.Primary)
            ) {
                Text("ذخیره تغییرات", color = Color.White)
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDeleteCue) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = ZirnevisPalette.DangerRed, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("حذف", color = ZirnevisPalette.DangerRed)
                }
                TextButton(onClick = onDismiss) {
                    Text("انصراف", color = ZirnevisPalette.TextSecondary)
                }
            }
        }
    )
}

@Composable
private fun VisualCueTimelineTrack(
    cues: List<SubtitleCue>,
    waveformPeaks: FloatArray,
    currentPosMs: Long,
    durationMs: Long,
    trimStartMs: Long,
    trimEndMs: Long,
    zoomLevel: Float,
    onSeek: (Long) -> Unit
) {
    val safeDuration = durationMs.coerceAtLeast(1L)
    val scrollState = rememberScrollState()

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF141824))
    ) {
        val trackWidthDp = maxWidth * zoomLevel.coerceIn(1f, 4f)
        val scrubModifier = if (zoomLevel <= 1.05f) {
            Modifier
                .width(trackWidthDp)
                .fillMaxHeight()
                .pointerInput(safeDuration) {
                    detectTapGestures { offset ->
                        val frac = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        onSeek((frac * safeDuration).toLong())
                    }
                }
                .pointerInput(safeDuration) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        val frac = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        onSeek((frac * safeDuration).toLong())
                    }
                }
        } else {
            Modifier
                .width(trackWidthDp)
                .fillMaxHeight()
                .pointerInput(safeDuration) {
                    detectTapGestures { offset ->
                        val frac = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        onSeek((frac * safeDuration).toLong())
                    }
                }
        }

        Row(modifier = Modifier.horizontalScroll(scrollState)) {
            Canvas(modifier = scrubModifier) {
                val w = size.width
                val h = size.height

                // 1. Real Audio Waveform Bars behind subtitle blocks
                if (waveformPeaks.isNotEmpty()) {
                    val stepX = w / waveformPeaks.size
                    val barW = (stepX * 0.58f).coerceAtLeast(1.5f)
                    val centerY = h * 0.5f
                    val maxBarH = h * 0.78f
                    for (i in waveformPeaks.indices) {
                        val amp = waveformPeaks[i].coerceIn(0.06f, 1f)
                        val barH = (amp * maxBarH).coerceAtLeast(3f)
                        val x = i * stepX
                        drawRoundRect(
                            color = Color(0x4538BDF8),
                            topLeft = Offset(x, centerY - barH * 0.5f),
                            size = Size(barW, barH),
                            cornerRadius = CornerRadius(2f, 2f)
                        )
                    }
                }

                // 2. Subtitle cue blocks
                for (cue in cues) {
                    val left = (cue.startMs.toFloat() / safeDuration) * w
                    val right = (cue.endMs.toFloat() / safeDuration) * w
                    val blockW = (right - left).coerceAtLeast(6f)
                    val isActive = currentPosMs in cue.startMs..cue.endMs
                    drawRoundRect(
                        color = if (isActive) Color(0xCCFF5733) else Color(0x99334155),
                        topLeft = Offset(left, 6f),
                        size = Size(blockW, h - 12f),
                        cornerRadius = CornerRadius(6f, 6f)
                    )
                }

                // 3. Dimmed overlays for trimmed-out video start / end regions
                if (trimStartMs > 50L) {
                    val cutLeftW = ((trimStartMs.toFloat() / safeDuration) * w).coerceIn(0f, w)
                    drawRect(Color(0xB306070B), Offset.Zero, Size(cutLeftW, h))
                    drawLine(Color(0xFF38BDF8), Offset(cutLeftW, 0f), Offset(cutLeftW, h), strokeWidth = 3f)
                }
                if (trimEndMs in 1L until (safeDuration - 50L)) {
                    val cutRightX = ((trimEndMs.toFloat() / safeDuration) * w).coerceIn(0f, w)
                    drawRect(Color(0xB306070B), Offset(cutRightX, 0f), Size(w - cutRightX, h))
                    drawLine(Color(0xFF38BDF8), Offset(cutRightX, 0f), Offset(cutRightX, h), strokeWidth = 3f)
                }

                // 4. Crisp white Playhead
                val playheadX = ((currentPosMs.toFloat() / safeDuration) * w).coerceIn(2f, w - 2f)
                drawLine(Color.White, Offset(playheadX, 0f), Offset(playheadX, h), strokeWidth = 3.5f)
                drawCircle(Color.White, radius = 5f, center = Offset(playheadX, 5f))
            }
        }
    }
}
