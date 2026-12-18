package ir.zirnevis.app.ui.editor.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import ir.zirnevis.app.domain.model.ExportAspectRatio
import ir.zirnevis.app.domain.model.ExportQuality
import ir.zirnevis.app.domain.model.FrameFitMode
import ir.zirnevis.app.domain.model.ProjectData
import ir.zirnevis.app.domain.text.SrtFormatter
import ir.zirnevis.app.engine.export.VideoExporter
import ir.zirnevis.app.ui.theme.ZirnevisPalette
import ir.zirnevis.app.ui.theme.toPersian
import ir.zirnevis.app.ui.theme.toPersianDigits
import kotlin.math.roundToInt

private enum class FramingAccordion {
    ASPECT_RATIO,
    ZOOM_AND_MIRROR,
    VIDEO_TRIM
}

@Composable
fun FramingSheet(
    project: ProjectData,
    onSelectAspectRatio: (ExportAspectRatio) -> Unit,
    onSelectFitMode: (FrameFitMode) -> Unit,
    onUpdateVideoZoom: (Float) -> Unit,
    onUpdateMirrorVideo: (Boolean) -> Unit,
    onUpdateBlurBgRadius: (Float) -> Unit,
    onResetFraming: () -> Unit,
    onUpdateTrimRange: (startMs: Long, endMs: Long) -> Unit
) {
    val (outW, outH) = VideoExporter.computeOutputDimensions(
        srcWidth = project.videoWidth,
        srcHeight = project.videoHeight,
        aspectRatio = project.aspectRatio,
        quality = ExportQuality.ORIGINAL
    )
    var openSection by remember { mutableStateOf<FramingAccordion?>(FramingAccordion.ASPECT_RATIO) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 265.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // 1. Complete 8-Ratio Aspect & Reframing Accordion
        StudioAccordionSection(
            title = "ابعاد و قاب‌بندی ویدیو (۸ قالب استاندارد)",
            subtitle = "${project.aspectRatio.persianTitle} (${project.aspectRatio.ratioLabel}) • ${outW.toPersian()} × ${outH.toPersian()}",
            icon = Icons.Rounded.AspectRatio,
            accentColor = ZirnevisPalette.Primary,
            expanded = openSection == FramingAccordion.ASPECT_RATIO,
            onToggle = {
                openSection = if (openSection == FramingAccordion.ASPECT_RATIO) null else FramingAccordion.ASPECT_RATIO
            }
        ) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 2.dp)
            ) {
                items(ExportAspectRatio.entries) { ratio ->
                    AspectRatioCard(
                        ratio = ratio,
                        selected = project.aspectRatio == ratio,
                        onClick = { onSelectAspectRatio(ratio) }
                    )
                }
            }

            if (project.aspectRatio == ExportAspectRatio.ORIGINAL) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = ZirnevisPalette.SuccessGreen.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, ZirnevisPalette.SuccessGreen.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "ابعاد اصلی ویدیوی شما بدون هیچ برش یا تغییر کادر حفظ می‌شود.",
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = ZirnevisPalette.SuccessGreen
                    )
                }
            } else if (!project.isAudioOnly) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(11.dp))
                        .background(ZirnevisPalette.Background)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FrameFitMode.entries.forEach { mode ->
                        val selected = project.frameFitMode == mode
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selected) ZirnevisPalette.SurfaceHighlight else Color.Transparent)
                                .clickable { onSelectFitMode(mode) }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = mode.persianTitle,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) Color.White else ZirnevisPalette.TextSecondary
                            )
                        }
                    }
                }

                // Customizable Blur Intensity slider when BLUR_BG is selected
                if (project.frameFitMode == FrameFitMode.BLUR_BG) {
                    Column {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("شدت تاری پس‌زمینه", style = MaterialTheme.typography.labelMedium, color = Color.White)
                            Text("${project.blurBgRadius.roundToInt().toPersian()}", style = MaterialTheme.typography.labelMedium, color = ZirnevisPalette.AccentGold)
                        }
                        Slider(
                            value = project.blurBgRadius.coerceIn(8f, 36f),
                            onValueChange = onUpdateBlurBgRadius,
                            valueRange = 8f..36f,
                            colors = SliderDefaults.colors(
                                thumbColor = ZirnevisPalette.AccentCyan,
                                activeTrackColor = ZirnevisPalette.AccentCyan
                            )
                        )
                    }
                }
            }
        }

        // 2. Video Zoom & Selfie Mirror Flip Accordion (for video projects)
        if (!project.isAudioOnly) {
            val zoomPct = (project.videoZoom * 100).roundToInt()
            val zoomSummary = "بزرگ‌نمایی ${zoomPct.toPersian()}٪${if (project.mirrorVideoHorizontally) " • آینه‌ای فعال" else ""}"
            StudioAccordionSection(
                title = "بزرگ‌نمایی تصویر و حالت آینه‌ای (سلفی)",
                subtitle = zoomSummary,
                icon = Icons.Rounded.CropFree,
                accentColor = ZirnevisPalette.AccentGold,
                expanded = openSection == FramingAccordion.ZOOM_AND_MIRROR,
                onToggle = {
                    openSection = if (openSection == FramingAccordion.ZOOM_AND_MIRROR) null else FramingAccordion.ZOOM_AND_MIRROR
                }
            ) {
                Column {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("بزرگ‌نمایی (Zoom) تصویر ویدیو", style = MaterialTheme.typography.bodySmall, color = Color.White)
                        Text("${zoomPct.toPersian()}٪", style = MaterialTheme.typography.labelLarge, color = ZirnevisPalette.AccentGold)
                    }
                    Slider(
                        value = project.videoZoom.coerceIn(1.0f, 1.8f),
                        onValueChange = onUpdateVideoZoom,
                        valueRange = 1.0f..1.8f,
                        colors = SliderDefaults.colors(
                            thumbColor = ZirnevisPalette.Primary,
                            activeTrackColor = ZirnevisPalette.Primary
                        )
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("قرینه افقی (آینه‌ای)", style = MaterialTheme.typography.bodyMedium, color = Color.White)
                        Text("برگرداندن چپ و راست برای ویدیوهای دوربین سلفی", style = MaterialTheme.typography.labelSmall, color = ZirnevisPalette.TextSecondary)
                    }
                    Switch(
                        checked = project.mirrorVideoHorizontally,
                        onCheckedChange = onUpdateMirrorVideo,
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = ZirnevisPalette.Primary)
                    )
                }

                OutlinedButton(
                    onClick = onResetFraming,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(11.dp),
                    border = BorderStroke(1.dp, ZirnevisPalette.Divider)
                ) {
                    Text("بازنشانی کامل کادر، زوم و حالت آینه‌ای", style = MaterialTheme.typography.labelMedium, color = Color.White)
                }
            }
        }

        // 3. Video Trim Accordion
        val totalDur = project.durationMs
        if (totalDur >= 2_000L) {
            val trimStart = project.trimStartMs.coerceIn(0L, totalDur - 500L)
            val trimEnd = project.effectiveTrimEndMs().coerceIn(trimStart + 500L, totalDur)
            val clippedDur = (trimEnd - trimStart).coerceAtLeast(500L)
            val trimSummary = if (project.isTrimmed()) {
                "${SrtFormatter.formatCompactTime(trimStart)} تا ${SrtFormatter.formatCompactTime(trimEnd)}".toPersianDigits()
            } else {
                "کل ویدیو (${SrtFormatter.formatCompactTime(totalDur).toPersianDigits()})"
            }

            StudioAccordionSection(
                title = "برش ابتدا و انتهای ویدیو (Trim)",
                subtitle = trimSummary,
                icon = Icons.Rounded.ContentCut,
                accentColor = ZirnevisPalette.AccentCyan,
                expanded = openSection == FramingAccordion.VIDEO_TRIM,
                onToggle = {
                    openSection = if (openSection == FramingAccordion.VIDEO_TRIM) null else FramingAccordion.VIDEO_TRIM
                }
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    RangeSlider(
                        value = trimStart.toFloat()..trimEnd.toFloat(),
                        onValueChange = { range ->
                            val s = range.start.toLong().coerceIn(0L, totalDur - 500L)
                            val e = range.endInclusive.toLong().coerceIn(s + 500L, totalDur)
                            onUpdateTrimRange(s, e)
                        },
                        valueRange = 0f..totalDur.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = ZirnevisPalette.AccentCyan,
                            activeTrackColor = ZirnevisPalette.AccentCyan,
                            inactiveTrackColor = ZirnevisPalette.SurfaceHighlight
                        )
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "شروع: ${SrtFormatter.formatCompactTime(trimStart).toPersianDigits()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = ZirnevisPalette.AccentCyan
                        )
                        Text(
                            text = "مدت خروجی: ${SrtFormatter.formatCompactTime(clippedDur).toPersianDigits()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                        Text(
                            text = "پایان: ${SrtFormatter.formatCompactTime(trimEnd).toPersianDigits()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = ZirnevisPalette.AccentCyan
                        )
                    }
                }
                if (project.isTrimmed()) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(
                            onClick = { onUpdateTrimRange(0L, totalDur) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) {
                            Text("بازنشانی به کل ویدیو", style = MaterialTheme.typography.labelSmall, color = ZirnevisPalette.AccentGold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AspectRatioCard(
    ratio: ExportAspectRatio,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(13.dp),
        color = if (selected) ZirnevisPalette.PrimarySoft else ZirnevisPalette.SurfaceElevated,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) ZirnevisPalette.Primary else ZirnevisPalette.Divider
        )
    ) {
        Column(
            modifier = Modifier
                .width(82.dp)
                .padding(horizontal = 6.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            val (boxW, boxH) = when (ratio) {
                ExportAspectRatio.ORIGINAL -> 22.dp to 22.dp
                ExportAspectRatio.REELS_9_16 -> 15.dp to 26.dp
                ExportAspectRatio.POST_4_5 -> 20.dp to 25.dp
                ExportAspectRatio.PORTRAIT_3_4 -> 19.dp to 25.dp
                ExportAspectRatio.SQUARE_1_1 -> 22.dp to 22.dp
                ExportAspectRatio.CLASSIC_4_3 -> 25.dp to 19.dp
                ExportAspectRatio.YOUTUBE_16_9 -> 28.dp to 16.dp
                ExportAspectRatio.CINEMA_21_9 -> 32.dp to 14.dp
            }
            Box(
                modifier = Modifier.height(28.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(width = boxW, height = boxH)
                        .clip(RoundedCornerShape(4.dp))
                        .border(
                            width = 2.dp,
                            color = if (selected) ZirnevisPalette.Primary else ZirnevisPalette.TextSecondary,
                            shape = RoundedCornerShape(4.dp)
                        )
                )
            }

            Text(
                text = ratio.ratioLabel,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = if (selected) ZirnevisPalette.Primary else Color.White,
                maxLines = 1
            )
            Text(
                text = ratio.persianTitle,
                style = MaterialTheme.typography.labelSmall,
                color = ZirnevisPalette.TextSecondary,
                maxLines = 1,
                textAlign = TextAlign.Center
            )
        }
    }
}
