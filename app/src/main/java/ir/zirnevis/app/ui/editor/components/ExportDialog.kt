package ir.zirnevis.app.ui.editor.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ir.zirnevis.app.domain.model.ExportMode
import ir.zirnevis.app.domain.model.ExportQuality
import ir.zirnevis.app.domain.model.ProjectData
import ir.zirnevis.app.domain.text.SrtFormatter
import ir.zirnevis.app.engine.export.VideoExporter
import ir.zirnevis.app.engine.service.BackgroundExportState
import ir.zirnevis.app.ui.theme.ZirnevisPalette
import ir.zirnevis.app.ui.theme.formatPersianPercent
import ir.zirnevis.app.ui.theme.toPersian

@Composable
fun ExportPanelSheet(
    project: ProjectData,
    exportState: BackgroundExportState,
    videoExporter: VideoExporter,
    onExportVideo: (ExportQuality, ExportMode) -> Unit,
    onExportSrt: () -> Unit,
    onExportVtt: () -> Unit,
    onExportTranscript: () -> Unit,
    onCancelExport: () -> Unit,
    onResetExportState: () -> Unit
) {
    val context = LocalContext.current
    var selectedQuality by remember(project.id) {
        mutableStateOf(if (project.isAudioOnly) ExportQuality.FULL_HD_1080P else ExportQuality.ORIGINAL)
    }
    var selectedMode by remember(project.id) {
        mutableStateOf(if (project.isAudioOnly) ExportMode.GREEN_SCREEN else ExportMode.BURNED_VIDEO)
    }
    val availableModes = if (project.isAudioOnly) {
        listOf(ExportMode.GREEN_SCREEN, ExportMode.BLACK_SCREEN)
    } else {
        ExportMode.entries
    }

    val (outW, outH) = VideoExporter.computeOutputDimensions(
        srcWidth = project.videoWidth,
        srcHeight = project.videoHeight,
        aspectRatio = project.aspectRatio,
        quality = selectedQuality
    )

    val isThisProjectState = when (exportState) {
        BackgroundExportState.Idle -> true
        is BackgroundExportState.ExportingVideo -> exportState.projectId == project.id
        is BackgroundExportState.VideoSuccess -> exportState.projectId == project.id
        is BackgroundExportState.FileSuccess -> exportState.projectId == project.id
        is BackgroundExportState.Error -> exportState.projectId == project.id
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 265.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (isThisProjectState && exportState is BackgroundExportState.ExportingVideo) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = ZirnevisPalette.SurfaceElevated,
                border = BorderStroke(1.dp, ZirnevisPalette.Primary.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            text = when (exportState.exportMode) {
                                ExportMode.GREEN_SCREEN -> "در حال ساخت ویدیوی پرده‌سبز (پس‌زمینه فعال)"
                                ExportMode.BLACK_SCREEN -> "در حال ساخت ویدیوی پس‌زمینه مشکی (پس‌زمینه فعال)"
                                ExportMode.BURNED_VIDEO -> "در حال ذخیره ویدیو (در پس‌زمینه هم ادامه دارد)"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = formatPersianPercent((exportState.progress * 100).toInt()),
                            style = MaterialTheme.typography.titleMedium,
                            color = ZirnevisPalette.AccentGold
                        )
                    }
                    LinearProgressIndicator(
                        progress = { exportState.progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                        color = ZirnevisPalette.Primary,
                        trackColor = ZirnevisPalette.SurfaceHighlight
                    )
                    OutlinedButton(onClick = onCancelExport, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                        Text("لغو رندر")
                    }
                }
            }
            return@Column
        }

        if (isThisProjectState && exportState is BackgroundExportState.VideoSuccess) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = ZirnevisPalette.SuccessGreen.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, ZirnevisPalette.SuccessGreen.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = ZirnevisPalette.SuccessGreen, modifier = Modifier.size(24.dp))
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text(
                                text = when (exportState.result.exportMode) {
                                    ExportMode.GREEN_SCREEN -> "پرده‌سبز زیرنویس در گالری ذخیره شد!"
                                    ExportMode.BLACK_SCREEN -> "ویدیوی زیرنویس (پس‌زمینه مشکی) ذخیره شد!"
                                    ExportMode.BURNED_VIDEO -> "ویدیو در گالری (Movies/Zirnevis) ذخیره شد!"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White
                            )
                            Text(
                                text = "ابعاد ${exportState.result.outputWidth.toPersian()}×${exportState.result.outputHeight.toPersian()} • آماده برای CapCut، InShot و اینستاگرام",
                                style = MaterialTheme.typography.labelMedium,
                                color = ZirnevisPalette.TextSecondary
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                try {
                                    context.startActivity(videoExporter.buildShareVideoIntent(exportState.result.shareUri))
                                } catch (_: Exception) {
                                    Toast.makeText(context, "برنامه‌ای برای اشتراک‌گذاری یافت نشد", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = ZirnevisPalette.Primary)
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("ارسال به برنامه‌ها")
                        }
                        OutlinedButton(onClick = onResetExportState, shape = RoundedCornerShape(12.dp)) {
                            Text("خروجی جدید")
                        }
                    }
                }
            }
            return@Column
        }

        if (isThisProjectState && exportState is BackgroundExportState.FileSuccess) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = ZirnevisPalette.SuccessGreen.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, ZirnevisPalette.SuccessGreen.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("ذخیره در Downloads/Zirnevis: ${exportState.fileName}", style = MaterialTheme.typography.labelLarge, color = Color.White)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                try {
                                    context.startActivity(
                                        videoExporter.buildShareFileIntent(exportState.shareUri, exportState.mimeType, "اشتراک فایل زیرنویس")
                                    )
                                } catch (_: Exception) {
                                    Toast.makeText(context, "برنامه‌ای برای اشتراک‌گذاری یافت نشد", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = ZirnevisPalette.Primary)
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("اشتراک‌گذاری")
                        }
                        OutlinedButton(onClick = onResetExportState, shape = RoundedCornerShape(12.dp)) { Text("بستن") }
                    }
                }
            }
            return@Column
        }

        if (isThisProjectState && exportState is BackgroundExportState.Error) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = ZirnevisPalette.DangerRed.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, ZirnevisPalette.DangerRed.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(exportState.message, style = MaterialTheme.typography.bodyMedium, color = Color.White)
                    OutlinedButton(onClick = onResetExportState, shape = RoundedCornerShape(10.dp)) { Text("تلاش مجدد") }
                }
            }
            return@Column
        }

        // Export Mode toggle: Burned Video / Green Screen Chroma Key / Pure Black Overlay
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF0A0C12))
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            availableModes.forEach { mode ->
                val selected = selectedMode == mode
                val compactLabel = when (mode) {
                    ExportMode.BURNED_VIDEO -> "ویدیو کامل"
                    ExportMode.GREEN_SCREEN -> "پرده‌سبز (Chroma)"
                    ExportMode.BLACK_SCREEN -> "مشکی (Overlay)"
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(
                            if (selected) {
                                when (mode) {
                                    ExportMode.GREEN_SCREEN -> Color(0xFF15803D)
                                    ExportMode.BLACK_SCREEN -> Color(0xFF1E293B)
                                    ExportMode.BURNED_VIDEO -> ZirnevisPalette.SurfaceHighlight
                                }
                            } else Color.Transparent
                        )
                        .clickable { selectedMode = mode }
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = compactLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) Color.White else ZirnevisPalette.TextSecondary,
                        maxLines = 1
                    )
                }
            }
        }

        if (selectedMode == ExportMode.GREEN_SCREEN || selectedMode == ExportMode.BLACK_SCREEN) {
            Text(
                text = if (selectedMode == ExportMode.GREEN_SCREEN) {
                    "قابل استفاده روی هر ویدیو در CapCut، InShot و Premiere با افکت Chroma Key (پرده‌سبز)"
                } else {
                    "عالی برای طرح‌های نئونی و سفید • در CapCut و Premiere با Blend Mode: Screen روی هر ویدیو بیندازید"
                },
                style = MaterialTheme.typography.labelSmall,
                color = ZirnevisPalette.AccentCyan
            )
        }

        // Quality selector (Original untouched / 1080p / 720p)
        val qualities = if (project.isAudioOnly) {
            listOf(ExportQuality.FULL_HD_1080P, ExportQuality.HD_720P)
        } else {
            ExportQuality.entries
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            qualities.forEach { quality ->
                val selected = selectedQuality == quality
                val shortLabel = when (quality) {
                    ExportQuality.ORIGINAL -> "اصلی"
                    ExportQuality.FULL_HD_1080P -> "۱۰۸۰p"
                    ExportQuality.HD_720P -> "۷۲۰p"
                }
                Surface(
                    onClick = { selectedQuality = quality },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(11.dp),
                    color = if (selected) ZirnevisPalette.PrimarySoft else ZirnevisPalette.SurfaceElevated,
                    border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) ZirnevisPalette.Primary else ZirnevisPalette.Divider)
                ) {
                    Text(
                        text = shortLabel,
                        modifier = Modifier.padding(vertical = 9.dp),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) ZirnevisPalette.Primary else Color.White,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        // Main MP4 Export CTA
        Button(
            onClick = { onExportVideo(selectedQuality, selectedMode) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = when (selectedMode) {
                    ExportMode.GREEN_SCREEN -> Color(0xFF16A34A)
                    ExportMode.BLACK_SCREEN -> Color(0xFF0284C7)
                    ExportMode.BURNED_VIDEO -> ZirnevisPalette.Primary
                }
            )
        ) {
            Icon(Icons.Rounded.Movie, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                text = when (selectedMode) {
                    ExportMode.GREEN_SCREEN -> "خروجی پرده‌سبز با طرح شما (${outW.toPersian()}×${outH.toPersian()})"
                    ExportMode.BLACK_SCREEN -> "خروجی مشکی Overlay (${outW.toPersian()}×${outH.toPersian()})"
                    ExportMode.BURNED_VIDEO -> "ذخیره ویدیو MP4 (${outW.toPersian()}×${outH.toPersian()})"
                },
                color = Color.White
            )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(
                onClick = onExportSrt,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(11.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                border = BorderStroke(1.dp, ZirnevisPalette.Divider)
            ) {
                Icon(Icons.Rounded.Subtitles, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("SRT", style = MaterialTheme.typography.labelMedium)
            }
            OutlinedButton(
                onClick = onExportVtt,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(11.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                border = BorderStroke(1.dp, ZirnevisPalette.Divider)
            ) {
                Icon(Icons.Rounded.Subtitles, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("VTT", style = MaterialTheme.typography.labelMedium)
            }
            OutlinedButton(
                onClick = {
                    val text = SrtFormatter.toFullPlainText(project.cues)
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("Zirnevis Transcript", text))
                    Toast.makeText(context, "متن کامل کپی شد!", Toast.LENGTH_SHORT).show()
                },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(11.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                border = BorderStroke(1.dp, ZirnevisPalette.Divider)
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("کپی متن", style = MaterialTheme.typography.labelMedium)
            }
        }

        OutlinedButton(
            onClick = onExportTranscript,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(11.dp),
            border = BorderStroke(1.dp, ZirnevisPalette.Divider)
        ) {
            Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("ذخیره فایل متن کامل (.txt)", style = MaterialTheme.typography.labelMedium)
        }
    }
}
