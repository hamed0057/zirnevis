package ir.zirnevis.app.ui.models

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ir.zirnevis.app.domain.model.WhisperModelSpec
import ir.zirnevis.app.engine.whisper.ModelDownloadState
import ir.zirnevis.app.engine.whisper.ModelLocationSource
import ir.zirnevis.app.engine.whisper.ModelManager
import ir.zirnevis.app.ui.theme.ZirnevisPalette
import ir.zirnevis.app.ui.theme.formatMbDecimal
import ir.zirnevis.app.ui.theme.toPersian
import ir.zirnevis.app.ui.theme.toPersianDigits
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelManagerScreen(
    modelManager: ModelManager,
    onBack: () -> Unit
) {
    val downloadState by modelManager.downloadState.collectAsState()
    val activeModel by modelManager.activeModel.collectAsState()
    val scope = rememberCoroutineScope()
    var activeJob by remember { mutableStateOf<Job?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            statusMessage = "در حال کپی و اعتبارسنجی فایل مدل..."
            scope.launch {
                val res = modelManager.importModelFromUri(uri, WhisperModelSpec.PERSIAN_TURBO_Q5)
                statusMessage = res.fold(
                    onSuccess = { "مدل آفلاین با موفقیت وارد و فعال شد!" },
                    onFailure = { it.localizedMessage ?: "خطا در وارد کردن فایل مدل" }
                )
            }
        }
    }

    Scaffold(
        containerColor = ZirnevisPalette.Background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = ZirnevisPalette.Background,
                    titleContentColor = ZirnevisPalette.TextPrimary
                ),
                title = {
                    Text(
                        text = "مدل آفلاین فارسی",
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "بازگشت")
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            scope.launch {
                                val found = modelManager.prepareObbIfZipped()
                                statusMessage = if (found != null) {
                                    "مدل شناسایی شد: ${found.spec.persianName} (${found.source.persianLabel})"
                                } else {
                                    "فایل OBB در پوشه دیتا یافت نشد. می‌توانید از زیر دانلود یا انتخاب کنید."
                                }
                            }
                        }
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "بررسی مجدد")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (statusMessage != null) {
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = ZirnevisPalette.PrimarySoft,
                        border = BorderStroke(1.dp, ZirnevisPalette.Primary.copy(alpha = 0.5f))
                    ) {
                        Text(
                            text = statusMessage!!,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = ZirnevisPalette.TextPrimary
                        )
                    }
                }
            }

            // Models list — clean stacked header (badges NEVER squish vertically!)
            items(WhisperModelSpec.ALL_MODELS, key = { it.id }) { spec ->
                val installed = activeModel?.takeIf { it.spec.id == spec.id }
                val isDownloadingThis = (downloadState as? ModelDownloadState.Downloading)?.specId == spec.id
                val isVerifyingThis = (downloadState as? ModelDownloadState.Verifying)?.specId == spec.id
                val isBusyOther = (downloadState is ModelDownloadState.Downloading && !isDownloadingThis) ||
                    (downloadState is ModelDownloadState.Verifying && !isVerifyingThis)

                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = ZirnevisPalette.Surface,
                    border = BorderStroke(
                        width = if (installed != null || spec.isRecommended) 1.5.dp else 1.dp,
                        color = when {
                            installed != null -> ZirnevisPalette.SuccessGreen.copy(alpha = 0.55f)
                            spec.isRecommended -> ZirnevisPalette.Primary.copy(alpha = 0.55f)
                            else -> ZirnevisPalette.Divider
                        }
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Top metadata pills row (always clean single line!)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (spec.isRecommended) {
                                    Surface(
                                        color = ZirnevisPalette.AccentGold.copy(alpha = 0.16f),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text(
                                            text = "پیشنهادی ★",
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = ZirnevisPalette.AccentGold,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                                Surface(
                                    color = ZirnevisPalette.AccentCyan.copy(alpha = 0.13f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = "${spec.sizeMb.toPersian()} مگابایت",
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = ZirnevisPalette.AccentCyan,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }

                            if (installed != null) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.CheckCircle,
                                        contentDescription = "فعال",
                                        tint = ZirnevisPalette.SuccessGreen,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "نصب‌شده",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = ZirnevisPalette.SuccessGreen,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }

                        // Full-width crisp model title
                        Text(
                            text = spec.persianName,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )

                        Text(
                            text = spec.description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = ZirnevisPalette.TextSecondary
                        )

                        when {
                            isDownloadingThis -> {
                                val dl = downloadState as ModelDownloadState.Downloading
                                val speedMb = dl.speedBytesPerSec / 1_000_000f

                                LinearProgressIndicator(
                                    progress = { dl.progress },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(4.dp)),
                                    color = ZirnevisPalette.Primary,
                                    trackColor = ZirnevisPalette.SurfaceHighlight
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${formatMbDecimal(dl.downloadedBytes)} از ${formatMbDecimal(dl.totalBytes)} مگابایت (${String.format(java.util.Locale.US, "%.1f", speedMb).toPersianDigits()} MB/s)",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = ZirnevisPalette.TextSecondary
                                    )
                                    OutlinedButton(
                                        onClick = {
                                            activeJob?.cancel()
                                            activeJob = null
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                    ) {
                                        Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("توقف", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }

                            isVerifyingThis -> {
                                LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(4.dp)),
                                    color = ZirnevisPalette.AccentGold
                                )
                                Text(
                                    text = "در حال تأیید سلامت فایل مدل...",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ZirnevisPalette.AccentGold
                                )
                            }

                            installed != null -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = installed.source.persianLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = ZirnevisPalette.SuccessGreen,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (installed.source == ModelLocationSource.INTERNAL_STORAGE) {
                                        IconButton(
                                            onClick = {
                                                modelManager.deleteInternalModel(spec)
                                                statusMessage = "فایل مدل حذف شد."
                                            }
                                        ) {
                                            Icon(
                                                Icons.Rounded.DeleteOutline,
                                                contentDescription = "حذف مدل",
                                                tint = ZirnevisPalette.DangerRed
                                            )
                                        }
                                    }
                                }
                            }

                            else -> {
                                Button(
                                    onClick = {
                                        statusMessage = null
                                        activeJob = scope.launch {
                                            val res = modelManager.downloadModel(spec)
                                            res.onFailure {
                                                statusMessage = it.localizedMessage ?: "خطا در دانلود مدل"
                                            }
                                            res.onSuccess {
                                                statusMessage = "مدل ${spec.persianName} با موفقیت نصب شد!"
                                            }
                                        }
                                    },
                                    enabled = !isBusyOther,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (spec.isRecommended) ZirnevisPalette.Primary else ZirnevisPalette.SurfaceHighlight
                                    )
                                ) {
                                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("دانلود یک‌باره (${spec.sizeMb.toPersian()} مگابایت)")
                                }
                            }
                        }
                    }
                }
            }

            // Local file import button (never clips text!)
            item {
                OutlinedButton(
                    onClick = {
                        try {
                            importLauncher.launch(arrayOf("*/*"))
                        } catch (_: android.content.ActivityNotFoundException) {
                            statusMessage = "فایل منیجر سیستمی روی این دستگاه یافت نشد."
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, ZirnevisPalette.Divider),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Icon(
                        Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        tint = ZirnevisPalette.AccentGold,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "انتخاب فایل مدل از حافظه گوشی (.bin / .obb)",
                        style = MaterialTheme.typography.labelLarge,
                        color = ZirnevisPalette.TextPrimary
                    )
                }
            }

            // Compact store-neutral Android OBB technical note
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = ZirnevisPalette.Surface.copy(alpha = 0.7f),
                    border = BorderStroke(1.dp, ZirnevisPalette.Divider)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.Verified,
                                contentDescription = null,
                                tint = ZirnevisPalette.AccentCyan,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "مسیر بسته دیتای آفلاین (OBB)",
                                style = MaterialTheme.typography.labelLarge,
                                color = ZirnevisPalette.TextPrimary
                            )
                        }
                        Text(
                            text = modelManager.getExpectedObbPathDescription(),
                            style = MaterialTheme.typography.labelMedium,
                            color = ZirnevisPalette.AccentCyan
                        )
                    }
                }
            }

            if (activeModel != null) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(ZirnevisPalette.SuccessGreen, Color(0xFF059669))
                                )
                            )
                    ) {
                        Button(
                            onClick = onBack,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent)
                        ) {
                            Text(
                                text = "مدل آماده است — بازگشت به استودیو",
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White
                            )
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}
