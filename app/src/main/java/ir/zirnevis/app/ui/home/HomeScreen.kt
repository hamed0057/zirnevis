package ir.zirnevis.app.ui.home

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ir.zirnevis.app.R
import ir.zirnevis.app.data.repository.CustomVocabularyStore
import ir.zirnevis.app.domain.model.ProjectData
import ir.zirnevis.app.domain.model.SpeechLanguage
import ir.zirnevis.app.domain.model.TranscriptionAccuracyMode
import ir.zirnevis.app.domain.model.TranscriptionOptions
import ir.zirnevis.app.domain.model.WritingStyle
import ir.zirnevis.app.domain.text.SrtFormatter
import ir.zirnevis.app.engine.service.BackgroundExportState
import ir.zirnevis.app.engine.service.BackgroundTranscriptionState
import ir.zirnevis.app.engine.whisper.ResolvedModel
import ir.zirnevis.app.ui.theme.ZirnevisPalette
import ir.zirnevis.app.ui.theme.formatPersianPercent
import ir.zirnevis.app.ui.theme.toPersian
import ir.zirnevis.app.ui.theme.toPersianDigits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

private object VideoThumbnailCache {
    private val cache = LruCache<String, Bitmap>(24)
    fun get(uri: String): Bitmap? = cache.get(uri)
    fun put(uri: String, bmp: Bitmap) { cache.put(uri, bmp) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    projectsFlow: StateFlow<List<ProjectData>>,
    activeModelFlow: StateFlow<ResolvedModel?>,
    bgTranscriptionFlow: StateFlow<BackgroundTranscriptionState>,
    bgExportFlow: StateFlow<BackgroundExportState>,
    vocabularyStore: CustomVocabularyStore,
    pendingPickedVideoUri: Uri?,
    pendingPickedAudioUri: Uri?,
    pendingCoverImageUri: Uri?,
    options: TranscriptionOptions,
    onOptionsChange: (TranscriptionOptions) -> Unit,
    onPickVideoClick: () -> Unit,
    onPickVideoFromFileManagerClick: () -> Unit,
    onPickAudioClick: () -> Unit,
    onPickCoverImageClick: () -> Unit,
    onConfirmStartTranscription: (Uri, TranscriptionOptions) -> Unit,
    onConfirmStartAudioOnly: (Uri, TranscriptionOptions) -> Unit,
    onConfirmStartAudiogram: (Uri, Uri?, TranscriptionOptions) -> Unit,
    onImportSubtitleForPendingVideo: (Uri) -> Unit,
    onDismissPendingMedia: () -> Unit,
    onOpenActiveTranscription: () -> Unit,
    onOpenModelManager: () -> Unit,
    onOpenHelpGuide: () -> Unit,
    onOpenProject: (String) -> Unit,
    onRenameProject: (String, String) -> Unit,
    onDuplicateProject: (String) -> Unit,
    onDeleteProject: (String) -> Unit
) {
    val context = LocalContext.current
    val projects by projectsFlow.collectAsState()
    val activeModel by activeModelFlow.collectAsState()
    val bgTranscription by bgTranscriptionFlow.collectAsState()
    val bgExport by bgExportFlow.collectAsState()
    val vocab by vocabularyStore.vocabulary.collectAsState()

    var showVocabSheet by remember { mutableStateOf(false) }
    var renamingProject by remember { mutableStateOf<ProjectData?>(null) }

    val prefs = remember { context.getSharedPreferences("zirnevis_ui_prefs", Context.MODE_PRIVATE) }
    var showWelcomeTip by remember { mutableStateOf(!prefs.getBoolean("seen_welcome_tip_v1", false)) }

    Scaffold(containerColor = Color(0xFF06070B)) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Minimalist Video Editor Top Bar with Custom App Logo, Help Guide & Model Status
            item(span = { GridItemSpan(2) }) {
                EditorHomeTopBar(
                    activeModel = activeModel,
                    onOpenModelManager = onOpenModelManager,
                    onOpenHelpGuide = onOpenHelpGuide
                )
            }

            // 1b. Clean One-Time First-Run Quick Tip Card (dismissible in 1 tap)
            if (showWelcomeTip) {
                item(span = { GridItemSpan(2) }) {
                    FirstRunWelcomeTipCard(
                        onOpenGuide = {
                            prefs.edit().putBoolean("seen_welcome_tip_v1", true).apply()
                            showWelcomeTip = false
                            onOpenHelpGuide()
                        },
                        onDismiss = {
                            prefs.edit().putBoolean("seen_welcome_tip_v1", true).apply()
                            showWelcomeTip = false
                        }
                    )
                }
            }

            // 2. Live Background Job Banner
            if (bgTranscription is BackgroundTranscriptionState.Running ||
                bgTranscription is BackgroundTranscriptionState.Completed ||
                bgExport is BackgroundExportState.ExportingVideo
            ) {
                item(span = { GridItemSpan(2) }) {
                    BackgroundActivityBanner(
                        transcription = bgTranscription,
                        export = bgExport,
                        onOpenTranscription = onOpenActiveTranscription,
                        onOpenCompletedProject = onOpenProject
                    )
                }
            }

            // 3. CapCut-Style Big Clean "+ پروژه جدید" Creation Card (with Gallery + File Manager access!)
            item(span = { GridItemSpan(2) }) {
                NewProjectHeroTile(
                    modelReady = activeModel != null,
                    onPickGallery = {
                        if (activeModel != null) onPickVideoClick() else onOpenModelManager()
                    },
                    onPickFileManager = {
                        if (activeModel != null) onPickVideoFromFileManagerClick() else onOpenModelManager()
                    }
                )
            }

            // 4. Two Clean Creator Tool Tiles: Audio-to-Subtitle/Reels + Custom Page Dictionary
            item {
                QuickCreatorToolTile(
                    icon = Icons.Rounded.GraphicEq,
                    iconTint = ZirnevisPalette.AccentCyan,
                    title = "صدا به زیرنویس",
                    subtitle = "ویس، پرده‌سبز، SRT",
                    onClick = {
                        if (activeModel != null) onPickAudioClick() else onOpenModelManager()
                    }
                )
            }
            item {
                val totalEntries = vocab.terms.size + vocab.replacements.size
                QuickCreatorToolTile(
                    icon = Icons.Rounded.Book,
                    iconTint = ZirnevisPalette.AccentGold,
                    title = "واژه‌نامه پیج",
                    subtitle = if (totalEntries > 0) "${totalEntries.toPersian()} واژه ذخیره شده" else "دقت اسم‌ها و برند",
                    onClick = { showVocabSheet = true }
                )
            }

            // 5. Projects Section Header
            item(span = { GridItemSpan(2) }) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("پروژه‌ها", style = MaterialTheme.typography.titleLarge, color = Color.White)
                    Text("${projects.size.toPersian()} پروژه", style = MaterialTheme.typography.labelMedium, color = ZirnevisPalette.TextSecondary)
                }
            }

            if (projects.isEmpty()) {
                item(span = { GridItemSpan(2) }) {
                    EmptyStudioGridState()
                }
            } else {
                items(projects, key = { it.id }) { project ->
                    VideoProjectGridTile(
                        project = project,
                        onOpen = { onOpenProject(project.id) },
                        onRename = { renamingProject = project },
                        onDuplicate = { onDuplicateProject(project.id) },
                        onDelete = { onDeleteProject(project.id) }
                    )
                }
            }
        }
    }

    // Rename Project Dialog
    renamingProject?.let { target ->
        var draft by remember(target.id) { mutableStateOf(target.title) }
        AlertDialog(
            onDismissRequest = { renamingProject = null },
            containerColor = ZirnevisPalette.SurfaceElevated,
            title = { Text("تغییر نام پروژه", color = Color.White) },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("نام دلخواه پروژه") }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRenameProject(target.id, draft)
                        renamingProject = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ZirnevisPalette.Primary)
                ) { Text("ذخیره", color = Color.White) }
            },
            dismissButton = {
                TextButton(onClick = { renamingProject = null }) {
                    Text("انصراف", color = ZirnevisPalette.TextSecondary)
                }
            }
        )
    }

    // Pre-Transcribe Bottom Sheet (for Video OR Audio-to-Subtitle / Audiogram)
    if (pendingPickedVideoUri != null || pendingPickedAudioUri != null) {
        var createAudiogramVideo by remember(pendingPickedAudioUri) { mutableStateOf(false) }
        ModalBottomSheet(
            onDismissRequest = onDismissPendingMedia,
            containerColor = Color(0xFF141722),
            shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
        ) {
            PreTranscribeOptionsSheet(
                isAudioSource = pendingPickedAudioUri != null,
                createAudiogramVideo = createAudiogramVideo,
                onToggleAudiogramVideo = { createAudiogramVideo = it },
                hasCoverImage = pendingCoverImageUri != null,
                options = options,
                onOptionsChange = onOptionsChange,
                onPickCoverImage = onPickCoverImageClick,
                onImportSubtitleFile = if (pendingPickedVideoUri != null) {
                    { onImportSubtitleForPendingVideo(pendingPickedVideoUri) }
                } else null,
                onStart = {
                    if (pendingPickedAudioUri != null) {
                        if (createAudiogramVideo) {
                            onConfirmStartAudiogram(pendingPickedAudioUri, pendingCoverImageUri, options)
                        } else {
                            onConfirmStartAudioOnly(pendingPickedAudioUri, options)
                        }
                    } else if (pendingPickedVideoUri != null) {
                        onConfirmStartTranscription(pendingPickedVideoUri, options)
                    }
                }
            )
        }
    }

    // Custom Page Vocabulary Bottom Sheet
    if (showVocabSheet) {
        ModalBottomSheet(
            onDismissRequest = { showVocabSheet = false },
            containerColor = Color(0xFF141722),
            shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
        ) {
            CustomVocabularySheet(vocabularyStore = vocabularyStore)
        }
    }
}

@Composable
private fun EditorHomeTopBar(
    activeModel: ResolvedModel?,
    onOpenModelManager: () -> Unit,
    onOpenHelpGuide: () -> Unit
) {
    val isReady = activeModel != null
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(top = 10.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Image(
                painter = painterResource(R.drawable.app_logo_mark),
                contentDescription = "زیرنویس خودکار",
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
            )
            Column {
                Text(
                    text = "زیرنویس خودکار",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Black,
                    color = Color.White
                )
                Text(
                    text = "۱۰۰٪ رایگان و آفلاین",
                    style = MaterialTheme.typography.labelMedium,
                    color = ZirnevisPalette.TextSecondary
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(
                onClick = onOpenHelpGuide,
                shape = CircleShape,
                color = Color(0xFF161A26),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f))
            ) {
                Box(modifier = Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.AutoMirrored.Rounded.HelpOutline,
                        contentDescription = "راهنما",
                        tint = ZirnevisPalette.AccentCyan,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }

            Surface(
                onClick = onOpenModelManager,
                shape = RoundedCornerShape(50.dp),
                color = if (isReady) Color(0xFF12231D) else Color(0xFF282012),
                border = BorderStroke(
                    1.dp,
                    if (isReady) ZirnevisPalette.SuccessGreen.copy(alpha = 0.4f) else ZirnevisPalette.AccentGold.copy(alpha = 0.5f)
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (isReady) ZirnevisPalette.SuccessGreen else ZirnevisPalette.AccentGold)
                    )
                    Text(
                        text = if (isReady) "مدل آماده" else "نصب مدل",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (isReady) ZirnevisPalette.SuccessGreen else ZirnevisPalette.AccentGold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

@Composable
private fun FirstRunWelcomeTipCard(
    onOpenGuide: () -> Unit,
    onDismiss: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF131A29),
        border = BorderStroke(1.dp, ZirnevisPalette.AccentCyan.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "خوش آمدید! نکات سریع شروع کار ✨",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = ZirnevisPalette.AccentCyan
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(24.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "بستن", tint = ZirnevisPalette.TextSecondary, modifier = Modifier.size(16.dp))
                }
            }
            Text(
                text = "• روی متن زیرنویس روی ویدیو بزنید تا مستقیم ویرایشش کنید\n• با یک انگشت بکشید برای جابه‌جایی، با دو انگشت سایز و زاویه بدهید\n• مستقیم از گالری یا تلگرام می‌توانید ویدیو را به برنامه Share کنید",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.9f)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onOpenGuide,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    border = BorderStroke(1.dp, ZirnevisPalette.AccentCyan.copy(alpha = 0.5f))
                ) {
                    Text("راهنمای کامل با مثال", style = MaterialTheme.typography.labelMedium, color = ZirnevisPalette.AccentCyan)
                }
                TextButton(onClick = onDismiss) {
                    Text("متوجه شدم", style = MaterialTheme.typography.labelMedium, color = ZirnevisPalette.TextSecondary)
                }
            }
        }
    }
}

@Composable
private fun NewProjectHeroTile(
    modelReady: Boolean,
    onPickGallery: () -> Unit,
    onPickFileManager: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(listOf(Color(0xFFFF5733), Color(0xFFFF2E7E))))
            .clickable(onClick = onPickGallery)
            .padding(horizontal = 16.dp, vertical = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(26.dp))
            }
            Text(
                text = if (modelReady) "پروژه جدید ویدیو" else "ابتدا مدل ۵۷۴ مگی را نصب کن",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Black,
                color = Color.White
            )
            if (modelReady) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        onClick = onPickGallery,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        color = Color.White.copy(alpha = 0.22f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.35f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("از گالری", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = Color.White)
                        }
                    }
                    Surface(
                        onClick = onPickFileManager,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        color = Color.Black.copy(alpha = 0.24f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.35f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("از فایل منیجر", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = Color.White)
                        }
                    }
                }
            } else {
                Text(
                    text = "انتخاب ویدیو از گالری یا فایل منیجر و تولید زیرنویس خودکار",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.88f)
                )
            }
        }
    }
}

@Composable
private fun QuickCreatorToolTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF131620),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.07f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(iconTint.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.labelLarge, color = Color.White, maxLines = 1)
                Text(subtitle, style = MaterialTheme.typography.labelMedium, color = ZirnevisPalette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun BackgroundActivityBanner(
    transcription: BackgroundTranscriptionState,
    export: BackgroundExportState,
    onOpenTranscription: () -> Unit,
    onOpenCompletedProject: (String) -> Unit
) {
    when {
        transcription is BackgroundTranscriptionState.Running -> {
            val pct = (transcription.progress.overallProgress * 100).toInt()
            Surface(
                onClick = onOpenTranscription,
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFF171C2B),
                border = BorderStroke(1.dp, ZirnevisPalette.Primary.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = ZirnevisPalette.AccentGold, modifier = Modifier.size(16.dp))
                            Text("در حال ساخت زیرنویس در پس‌زمینه...", style = MaterialTheme.typography.labelLarge, color = Color.White)
                        }
                        Text(formatPersianPercent(pct), style = MaterialTheme.typography.labelLarge, color = ZirnevisPalette.AccentGold)
                    }
                    LinearProgressIndicator(
                        progress = { transcription.progress.overallProgress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                        color = ZirnevisPalette.Primary,
                        trackColor = ZirnevisPalette.SurfaceHighlight
                    )
                }
            }
        }
        transcription is BackgroundTranscriptionState.Completed -> {
            Surface(
                onClick = { onOpenCompletedProject(transcription.projectId) },
                shape = RoundedCornerShape(16.dp),
                color = ZirnevisPalette.SuccessGreen.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, ZirnevisPalette.SuccessGreen.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = ZirnevisPalette.SuccessGreen)
                    Text("زیرنویس آماده شد! برای ویرایش لمس کنید", style = MaterialTheme.typography.labelLarge, color = Color.White, modifier = Modifier.weight(1f))
                }
            }
        }
        export is BackgroundExportState.ExportingVideo -> {
            val pct = (export.progress * 100).toInt()
            Surface(
                onClick = { onOpenCompletedProject(export.projectId) },
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFF171C2B),
                border = BorderStroke(1.dp, ZirnevisPalette.AccentCyan.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("در حال خروجی گرفتن ویدیو...", style = MaterialTheme.typography.labelLarge, color = Color.White)
                        Text(formatPersianPercent(pct), style = MaterialTheme.typography.labelLarge, color = ZirnevisPalette.AccentCyan)
                    }
                    LinearProgressIndicator(
                        progress = { export.progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                        color = ZirnevisPalette.AccentCyan
                    )
                }
            }
        }
    }
}

@Composable
private fun VideoProjectGridTile(
    project: ProjectData,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    var thumb by remember(project.videoUri) { mutableStateOf(VideoThumbnailCache.get(project.videoUri)) }
    var menuExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(project.videoUri, project.isAudioOnly) {
        if (!project.isAudioOnly && thumb == null) {
            val loaded = withContext(Dispatchers.IO) {
                try {
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(context, Uri.parse(project.videoUri))
                        retriever.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    } finally {
                        retriever.release()
                    }
                } catch (_: Exception) {
                    null
                }
            }
            if (loaded != null) {
                VideoThumbnailCache.put(project.videoUri, loaded)
                thumb = loaded
            }
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(onClick = onOpen),
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF131620),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.06f))
    ) {
        Column {
            Box(modifier = Modifier.fillMaxWidth().aspectRatio(1.1f).background(Color(0xFF0A0C12))) {
                if (project.isAudioOnly) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Brush.linearGradient(listOf(Color(0xFF131C31), Color(0xFF1C1230)))),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = ZirnevisPalette.AccentCyan,
                                modifier = Modifier.size(40.dp)
                            )
                            Text("فایل صوتی", style = MaterialTheme.typography.labelSmall, color = ZirnevisPalette.AccentCyan)
                        }
                    }
                } else if (thumb != null) {
                    Image(bitmap = thumb!!.asImageBitmap(), contentDescription = project.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = ZirnevisPalette.TextSecondary, modifier = Modifier.size(36.dp))
                    }
                }
                Box(
                    modifier = Modifier.fillMaxWidth().height(44.dp).align(Alignment.BottomCenter)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f))))
                )
                Surface(modifier = Modifier.align(Alignment.BottomStart).padding(8.dp), shape = RoundedCornerShape(8.dp), color = Color.Black.copy(alpha = 0.7f)) {
                    Text(SrtFormatter.formatCompactTime(project.durationMs).toPersianDigits(), modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp), style = MaterialTheme.typography.labelMedium, color = Color.White)
                }
                Surface(modifier = Modifier.align(Alignment.TopStart).padding(8.dp), shape = RoundedCornerShape(8.dp), color = Color.Black.copy(alpha = 0.65f)) {
                    Text(project.aspectRatio.ratioLabel, modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp), style = MaterialTheme.typography.labelMedium, color = ZirnevisPalette.AccentGold)
                }
                Box(modifier = Modifier.align(Alignment.TopEnd).padding(4.dp)) {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.size(30.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.58f))
                    ) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = "گزینه‌ها", tint = Color.White, modifier = Modifier.size(17.dp))
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        containerColor = ZirnevisPalette.SurfaceElevated
                    ) {
                        DropdownMenuItem(
                            text = { Text("تغییر نام", color = Color.White) },
                            leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null, tint = ZirnevisPalette.AccentCyan, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                menuExpanded = false
                                onRename()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("کپی پروژه", color = Color.White) },
                            leadingIcon = { Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = ZirnevisPalette.AccentGold, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                menuExpanded = false
                                onDuplicate()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("حذف", color = ZirnevisPalette.DangerRed) },
                            leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = ZirnevisPalette.DangerRed, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                menuExpanded = false
                                onDelete()
                            }
                        )
                    }
                }
            }
            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(project.title, style = MaterialTheme.typography.labelLarge, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${project.styleConfig.preset.persianTitle} • ${project.cues.size.toPersian()} خط", style = MaterialTheme.typography.labelMedium, color = ZirnevisPalette.TextSecondary, maxLines = 1)
            }
        }
    }
}

@Composable
private fun EmptyStudioGridState() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = Color(0xFF11131B),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.06f))
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp, horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Rounded.Movie, contentDescription = null, tint = ZirnevisPalette.TextSecondary, modifier = Modifier.size(36.dp))
            Text("هنوز پروژه‌ای نساخته‌اید", style = MaterialTheme.typography.titleMedium, color = Color.White)
            Text("ویدیو یا ویس خود را انتخاب کنید تا زیرنویس متحرک فارسی آماده شود.", style = MaterialTheme.typography.bodyMedium, color = ZirnevisPalette.TextSecondary, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun PreTranscribeOptionsSheet(
    isAudioSource: Boolean,
    createAudiogramVideo: Boolean,
    onToggleAudiogramVideo: (Boolean) -> Unit,
    hasCoverImage: Boolean,
    options: TranscriptionOptions,
    onOptionsChange: (TranscriptionOptions) -> Unit,
    onPickCoverImage: () -> Unit,
    onImportSubtitleFile: (() -> Unit)?,
    onStart: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = if (isAudioSource) "تبدیل فایل صدا به زیرنویس" else "تنظیمات ساخت زیرنویس",
            style = MaterialTheme.typography.titleLarge,
            color = Color.White
        )

        if (isAudioSource) {
            // Clean 2-mode picker for audio files: Fast Subtitle Only (Green/Black Overlay + SRT) vs Audiogram Video
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("نوع خروجی فایل صوتی", style = MaterialTheme.typography.labelLarge, color = ZirnevisPalette.TextSecondary)
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(Color(0xFF0A0C12)).padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(
                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                            .background(if (!createAudiogramVideo) ZirnevisPalette.Primary else Color.Transparent)
                            .clickable { onToggleAudiogramVideo(false) }
                            .padding(horizontal = 6.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "زیرنویس مستقیم (سریع)",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (!createAudiogramVideo) Color.White else ZirnevisPalette.TextSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                    Box(
                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                            .background(if (createAudiogramVideo) ZirnevisPalette.Primary else Color.Transparent)
                            .clickable { onToggleAudiogramVideo(true) }
                            .padding(horizontal = 6.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "ریلز با موج صدا و عکس",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (createAudiogramVideo) Color.White else ZirnevisPalette.TextSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                Text(
                    text = if (!createAudiogramVideo) {
                        "سریع بدون رندر ویدیو • خروجی با طرح دلخواه (پرده‌سبز CapCut، مشکی Overlay، فایل SRT و متن)"
                    } else {
                        "ساخت ویدیوی عمودی ۹:۱۶ با موج صدای زنده + عکس پس‌زمینه و زیرنویس"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = ZirnevisPalette.AccentCyan
                )
            }

            if (createAudiogramVideo) {
                OutlinedButton(
                    onClick = onPickCoverImage,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, if (hasCoverImage) ZirnevisPalette.SuccessGreen else ZirnevisPalette.AccentCyan)
                ) {
                    Icon(Icons.Rounded.Image, contentDescription = null, tint = if (hasCoverImage) ZirnevisPalette.SuccessGreen else ZirnevisPalette.AccentCyan)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (hasCoverImage) "عکس پس‌زمینه انتخاب شد (تغییر عکس)" else "انتخاب عکس پس‌زمینه (اختیاری)",
                        color = Color.White
                    )
                }
            }
        }

        // Speech Language selector (Persian / English / Auto-Detect)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = if (isAudioSource) "زبان گفتار داخل فایل صوتی" else "زبان گفتار داخل ویدیو",
                style = MaterialTheme.typography.labelLarge,
                color = ZirnevisPalette.TextSecondary
            )
            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(Color(0xFF0A0C12)).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                SpeechLanguage.entries.forEach { lang ->
                    val selected = options.speechLanguage == lang
                    Box(
                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                            .background(if (selected) ZirnevisPalette.AccentCyan.copy(alpha = 0.22f) else Color.Transparent)
                            .clickable { onOptionsChange(options.copy(speechLanguage = lang)) }
                            .padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = lang.persianTitle,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) ZirnevisPalette.AccentCyan else ZirnevisPalette.TextSecondary
                        )
                    }
                }
            }
            if (options.speechLanguage == SpeechLanguage.ENGLISH) {
                Text(
                    text = "تبدیل گفتار انگلیسی به زیرنویس انگلیسی (برای ویدیوهای فارسیِ دارای کلمات انگلیسی، گزینه «فارسی» را انتخاب کنید)",
                    style = MaterialTheme.typography.labelSmall,
                    color = ZirnevisPalette.AccentCyan
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("کیفیت تشخیص گفتار", style = MaterialTheme.typography.labelLarge, color = ZirnevisPalette.TextSecondary)
            Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(Color(0xFF0A0C12)).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TranscriptionAccuracyMode.entries.forEach { mode ->
                    val selected = options.accuracyMode == mode
                    Box(
                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                            .background(if (selected) ZirnevisPalette.Primary else Color.Transparent)
                            .clickable { onOptionsChange(options.copy(accuracyMode = mode)) }
                            .padding(horizontal = 6.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = mode.persianTitle,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) Color.White else ZirnevisPalette.TextSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }

        if (options.speechLanguage != SpeechLanguage.ENGLISH) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("حالت نوشتار فارسی", style = MaterialTheme.typography.labelLarge, color = ZirnevisPalette.TextSecondary)
                Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(Color(0xFF0A0C12)).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    WritingStyle.entries.forEach { style ->
                        val selected = options.writingStyle == style
                        Box(
                            modifier = Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                                .background(if (selected) ZirnevisPalette.SurfaceHighlight else Color.Transparent)
                                .clickable { onOptionsChange(options.copy(writingStyle = style)) }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(style.persianTitle, style = MaterialTheme.typography.labelLarge, color = if (selected) Color.White else ZirnevisPalette.TextSecondary)
                        }
                    }
                }
            }
        }

        OptionToggleRow("حذف نویز و موسیقی پس‌زمینه", "فقط برای ویدیوهای پرنویز یا دارای موسیقی بلند روشن کنید", options.enableDenoiser) {
            onOptionsChange(options.copy(enableDenoiser = it))
        }
        OptionToggleRow("حذف خودکار تکیه‌کلام‌ها", "پاکسازی «اِمم»، «اِاِ» و مکث‌های اضافی", options.removeFillers) {
            onOptionsChange(options.copy(removeFillers = it))
        }
        OptionToggleRow("همگام‌سازی استودیویی کلمات (DTW)", "دقت بالاتر در زمان‌بندی کلمه‌ها (کمی زمان‌برتر)", options.useDtwWordSync) {
            onOptionsChange(options.copy(useDtwWordSync = it))
        }

        Button(
            onClick = onStart,
            modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = ZirnevisPalette.Primary)
        ) {
            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                text = when {
                    isAudioSource && createAudiogramVideo -> "ساخت ویدیوی ریلز و زیرنویس"
                    isAudioSource -> "تبدیل سریع صدا به زیرنویس"
                    else -> "شروع ساخت زیرنویس خودکار"
                },
                style = MaterialTheme.typography.titleMedium,
                color = Color.White
            )
        }

        if (onImportSubtitleFile != null) {
            OutlinedButton(
                onClick = onImportSubtitleFile,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, ZirnevisPalette.AccentCyan.copy(alpha = 0.5f))
            ) {
                Icon(Icons.Rounded.Subtitles, contentDescription = null, tint = ZirnevisPalette.AccentCyan, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("یا چسباندن فایل زیرنویس آماده (.srt / .vtt)", style = MaterialTheme.typography.labelLarge, color = ZirnevisPalette.AccentCyan)
            }
        }

        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun OptionToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = Color.White)
            Text(subtitle, style = MaterialTheme.typography.labelMedium, color = ZirnevisPalette.TextSecondary)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = ZirnevisPalette.Primary)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomVocabularySheet(vocabularyStore: CustomVocabularyStore) {
    val data by vocabularyStore.vocabulary.collectAsState()
    var newTerm by remember { mutableStateOf("") }
    var wrongWord by remember { mutableStateOf("") }
    var rightWord by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("واژه‌نامه اختصاصی پیج من", style = MaterialTheme.typography.titleLarge, color = Color.White)
        Text(
            text = "اسم برند، آیدی پیج یا اصطلاحات تخصصی خود را اینجا اضافه کنید تا هوش مصنوعی دقیق‌تر تشخیص دهد.",
            style = MaterialTheme.typography.bodyMedium,
            color = ZirnevisPalette.TextSecondary
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = newTerm,
                onValueChange = { newTerm = it },
                placeholder = { Text("مثلاً: کپ‌کات، پراپ، آیدی پیج") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = {
                    vocabularyStore.addTerm(newTerm)
                    newTerm = ""
                },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ZirnevisPalette.Primary)
            ) { Text("افزودن") }
        }

        if (data.terms.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                data.terms.forEach { term ->
                    Surface(shape = RoundedCornerShape(10.dp), color = ZirnevisPalette.SurfaceElevated, border = BorderStroke(1.dp, ZirnevisPalette.Divider)) {
                        Row(modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(term, style = MaterialTheme.typography.labelLarge, color = Color.White)
                            IconButton(onClick = { vocabularyStore.removeTerm(term) }, modifier = Modifier.size(22.dp)) {
                                Icon(Icons.Rounded.Close, contentDescription = null, tint = ZirnevisPalette.TextSecondary, modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                }
            }
        }

        Text("اصلاح خودکار دائمی (غلط ← درست)", style = MaterialTheme.typography.titleMedium, color = Color.White)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(value = wrongWord, onValueChange = { wrongWord = it }, placeholder = { Text("غلط") }, singleLine = true, modifier = Modifier.weight(1f))
            OutlinedTextField(value = rightWord, onValueChange = { rightWord = it }, placeholder = { Text("درست") }, singleLine = true, modifier = Modifier.weight(1f))
            Button(
                onClick = {
                    vocabularyStore.addReplacement(wrongWord, rightWord)
                    wrongWord = ""
                    rightWord = ""
                },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ZirnevisPalette.SurfaceHighlight)
            ) { Text("ثبت") }
        }

        data.replacements.forEach { rule ->
            Surface(shape = RoundedCornerShape(10.dp), color = ZirnevisPalette.SurfaceElevated, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("${rule.wrong}  ←  ${rule.correct}", style = MaterialTheme.typography.bodyMedium, color = ZirnevisPalette.AccentGold)
                    IconButton(onClick = { vocabularyStore.removeReplacement(rule.wrong) }, modifier = Modifier.size(26.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = null, tint = ZirnevisPalette.TextSecondary, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
    }
}
