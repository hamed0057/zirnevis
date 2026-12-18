package ir.zirnevis.app.ui.editor.components

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import ir.zirnevis.app.domain.model.EntryExitAnimation
import ir.zirnevis.app.domain.model.PersianFontFamily
import ir.zirnevis.app.domain.model.StyleConfig
import ir.zirnevis.app.domain.model.WatermarkPosition
import ir.zirnevis.app.engine.renderer.PersianFontRegistry
import ir.zirnevis.app.ui.theme.ZirnevisPalette
import ir.zirnevis.app.ui.theme.toPersian
import kotlin.math.abs
import kotlin.math.roundToInt

private val SWATCH_COLORS = listOf(
    0xFFFFFFFFL,
    0xFFFFD43BL,
    0xFF4ADE80L,
    0xFFFF3B5CL,
    0xFF38BDF8L,
    0xFFFF5E3AL,
    0xFFA855F7L,
    0xFF000000L,
    0xFF0F172AL
)

private enum class AppearanceAccordion {
    FONT_AND_SIZE,
    COLORS_AND_BORDER,
    ANIMATION_AND_SMART,
    WATERMARK_AND_ROTATION
}

@Composable
fun AppearanceControlsSheet(
    style: StyleConfig,
    fontRegistry: PersianFontRegistry,
    onUpdateStyle: ((StyleConfig) -> StyleConfig) -> Unit,
    onResetPosition: () -> Unit
) {
    val context = LocalContext.current
    val customFonts by fontRegistry.customFonts.collectAsState()
    var openSection by remember { mutableStateOf<AppearanceAccordion?>(AppearanceAccordion.FONT_AND_SIZE) }

    val fontImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            fontRegistry.importCustomFont(uri).fold(
                onSuccess = { imported ->
                    onUpdateStyle { it.copy(customFontPath = imported.filePath, customPresetName = null) }
                    Toast.makeText(context, "فونت «${imported.displayName}» اضافه شد!", Toast.LENGTH_SHORT).show()
                },
                onFailure = { err ->
                    Toast.makeText(context, err.localizedMessage ?: "خطا در افزودن فونت", Toast.LENGTH_LONG).show()
                }
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 265.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // 1. Font & Size Accordion
        val fontSummary = "${style.font.persianTitle} • سایز ${style.fontSizeSp.roundToInt().toPersian()}"
        StudioAccordionSection(
            title = "فونت و اندازه (${PersianFontFamily.entries.size.toPersian()} فونت)",
            subtitle = fontSummary,
            icon = Icons.Rounded.FormatSize,
            accentColor = ZirnevisPalette.Primary,
            expanded = openSection == AppearanceAccordion.FONT_AND_SIZE,
            onToggle = {
                openSection = if (openSection == AppearanceAccordion.FONT_AND_SIZE) null else AppearanceAccordion.FONT_AND_SIZE
            }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                OutlinedButton(
                    onClick = {
                        try {
                            fontImportLauncher.launch(arrayOf("*/*"))
                        } catch (_: android.content.ActivityNotFoundException) {
                            Toast.makeText(context, "فایل منیجر سیستمی روی دستگاه یافت نشد", Toast.LENGTH_SHORT).show()
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 3.dp),
                    border = BorderStroke(1.dp, ZirnevisPalette.AccentCyan.copy(alpha = 0.5f))
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, tint = ZirnevisPalette.AccentCyan, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("وارد کردن فونت دلخواه (.ttf)", style = MaterialTheme.typography.labelSmall, color = ZirnevisPalette.AccentCyan)
                }
            }

            if (customFonts.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(customFonts, key = { it.filePath }) { item ->
                        val selected = style.customFontPath == item.filePath
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) ZirnevisPalette.AccentCyan.copy(alpha = 0.2f) else ZirnevisPalette.SurfaceElevated,
                            border = BorderStroke(1.dp, if (selected) ZirnevisPalette.AccentCyan else ZirnevisPalette.Divider),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onUpdateStyle { it.copy(customFontPath = item.filePath, customPresetName = null) } }
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = item.displayName,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) ZirnevisPalette.AccentCyan else Color.White
                                )
                                IconButton(
                                    onClick = {
                                        if (style.customFontPath == item.filePath) {
                                            onUpdateStyle { it.copy(customFontPath = null) }
                                        }
                                        fontRegistry.deleteCustomFont(item.filePath)
                                    },
                                    modifier = Modifier.size(22.dp)
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "حذف فونت", tint = ZirnevisPalette.TextSecondary, modifier = Modifier.size(13.dp))
                                }
                            }
                        }
                    }
                }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(PersianFontFamily.entries) { font ->
                    val selected = style.customFontPath == null && style.font == font
                    val previewFamily = remember(font) {
                        FontFamily(fontRegistry.getTypeface(font))
                    }
                    FilterChip(
                        selected = selected,
                        onClick = { onUpdateStyle { it.copy(font = font, customFontPath = null, customPresetName = null) } },
                        label = { Text(text = font.persianTitle, fontFamily = previewFamily) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ZirnevisPalette.PrimarySoft,
                            selectedLabelColor = ZirnevisPalette.Primary
                        )
                    )
                }
            }

            LabeledSlider(
                label = "اندازه فونت",
                valueText = style.fontSizeSp.roundToInt().toPersian(),
                value = style.fontSizeSp,
                valueRange = 18f..72f,
                onValueChange = { v -> onUpdateStyle { it.copy(fontSizeSp = v, customPresetName = null) } }
            )

            LabeledSlider(
                label = "حداکثر کلمه در هر زیرنویس",
                valueText = "${style.maxWordsPerCue.toPersian()} کلمه",
                value = style.maxWordsPerCue.toFloat(),
                valueRange = 1f..8f,
                steps = 6,
                onValueChange = { v -> onUpdateStyle { it.copy(maxWordsPerCue = v.roundToInt(), customPresetName = null) } }
            )
        }

        // 2. Colors, Stroke, Shadow & Background Card Accordion
        StudioAccordionSection(
            title = "رنگ‌ها، دورخط، سایه و کادر",
            subtitle = "دورخط ${style.strokeWidthPx.roundToInt().toPersian()} • سایه ${style.shadowRadiusPx.roundToInt().toPersian()} • کادر ${(style.backgroundAlpha * 100).roundToInt().toPersian()}٪",
            icon = Icons.Rounded.Palette,
            accentColor = ZirnevisPalette.AccentCyan,
            expanded = openSection == AppearanceAccordion.COLORS_AND_BORDER,
            onToggle = {
                openSection = if (openSection == AppearanceAccordion.COLORS_AND_BORDER) null else AppearanceAccordion.COLORS_AND_BORDER
            }
        ) {
            ColorSwatchRow("رنگ متن", style.textColorArgb) { c ->
                onUpdateStyle { it.copy(textColorArgb = c, customPresetName = null) }
            }
            ColorSwatchRow("رنگ کلمه فعال / هایلایت / نئون", style.activeWordColorArgb) { c ->
                onUpdateStyle {
                    it.copy(
                        activeWordColorArgb = c,
                        highlightPillColorArgb = c,
                        neonGlowColorArgb = c,
                        customPresetName = null
                    )
                }
            }
            ColorSwatchRow("رنگ دورخط (حاشیه)", style.strokeColorArgb) { c ->
                onUpdateStyle { it.copy(strokeColorArgb = c, customPresetName = null) }
            }
            LabeledSlider("ضخامت دورخط", style.strokeWidthPx.roundToInt().toPersian(), style.strokeWidthPx, 0f..14f) { v ->
                onUpdateStyle { it.copy(strokeWidthPx = v, customPresetName = null) }
            }
            LabeledSlider("شدت سایه / نور نئون", style.shadowRadiusPx.roundToInt().toPersian(), style.shadowRadiusPx, 0f..28f) { v ->
                onUpdateStyle { it.copy(shadowRadiusPx = v, customPresetName = null) }
            }
            LabeledSlider("شفافیت کادر پس‌زمینه", "${(style.backgroundAlpha * 100).roundToInt().toPersian()}٪", style.backgroundAlpha, 0f..1f) { v ->
                onUpdateStyle { it.copy(backgroundAlpha = v, customPresetName = null) }
            }
        }

        // 3. Animation, Auto-Emoji & Persian Digits Accordion
        StudioAccordionSection(
            title = "انیمیشن، ایموجی و اعداد",
            subtitle = "${style.animation.persianTitle}${if (style.autoEmojiEnabled) " • ایموجی فعال" else ""}",
            icon = Icons.Rounded.AutoAwesome,
            accentColor = ZirnevisPalette.AccentGold,
            expanded = openSection == AppearanceAccordion.ANIMATION_AND_SMART,
            onToggle = {
                openSection = if (openSection == AppearanceAccordion.ANIMATION_AND_SMART) null else AppearanceAccordion.ANIMATION_AND_SMART
            }
        ) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(EntryExitAnimation.entries) { anim ->
                    val selected = style.animation == anim
                    FilterChip(
                        selected = selected,
                        onClick = { onUpdateStyle { it.copy(animation = anim, customPresetName = null) } },
                        label = { Text(anim.persianTitle) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ZirnevisPalette.AccentGold.copy(alpha = 0.2f),
                            selectedLabelColor = ZirnevisPalette.AccentGold
                        )
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("ایموجی خودکار هوشمند 🔥💰", style = MaterialTheme.typography.bodyMedium, color = Color.White)
                    Text("نمایش ایموجی متحرک بالای کلمات کلیدی", style = MaterialTheme.typography.labelSmall, color = ZirnevisPalette.TextSecondary)
                }
                Switch(
                    checked = style.autoEmojiEnabled,
                    onCheckedChange = { on -> onUpdateStyle { it.copy(autoEmojiEnabled = on) } },
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = ZirnevisPalette.Primary)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("نمایش اعداد به‌صورت فارسی (۱۲۳)", style = MaterialTheme.typography.bodyMedium, color = Color.White)
                Switch(
                    checked = style.persianDigitsInSubtitles,
                    onCheckedChange = { on -> onUpdateStyle { it.copy(persianDigitsInSubtitles = on) } },
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = ZirnevisPalette.Primary)
                )
            }
        }

        // 4. Creator Page Watermark, Rotation & Reset Accordion
        val wmSummary = buildString {
            if (style.watermarkText.isNotBlank()) append(style.watermarkText) else append("بدون تگ")
            append(" • زاویه ${style.rotationDegrees.roundToInt().toPersian()}°")
        }
        StudioAccordionSection(
            title = "آیدی پیج، زاویه چرخش و بازنشانی",
            subtitle = wmSummary,
            icon = Icons.Rounded.Badge,
            accentColor = Color(0xFFA855F7),
            expanded = openSection == AppearanceAccordion.WATERMARK_AND_ROTATION,
            onToggle = {
                openSection = if (openSection == AppearanceAccordion.WATERMARK_AND_ROTATION) null else AppearanceAccordion.WATERMARK_AND_ROTATION
            }
        ) {
            OutlinedTextField(
                value = style.watermarkText,
                onValueChange = { txt -> onUpdateStyle { it.copy(watermarkText = txt.take(32)) } },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("آیدی پیج / تگ ثابت روی ویدیو (اختیاری)") },
                placeholder = { Text("مثلاً: @MyInstagramPage") }
            )
            if (style.watermarkText.isNotBlank()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(WatermarkPosition.entries) { pos ->
                        val selected = style.watermarkPosition == pos
                        FilterChip(
                            selected = selected,
                            onClick = { onUpdateStyle { it.copy(watermarkPosition = pos) } },
                            label = { Text(pos.persianTitle) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ZirnevisPalette.AccentCyan.copy(alpha = 0.2f),
                                selectedLabelColor = ZirnevisPalette.AccentCyan
                            )
                        )
                    }
                }
            }

            LabeledSlider(
                label = "زاویه چرخش زیرنویس",
                valueText = "${style.rotationDegrees.roundToInt().toPersian()}°",
                value = style.rotationDegrees,
                valueRange = -25f..25f
            ) { v ->
                val snapped = if (abs(v) < 2.5f) 0f else v
                onUpdateStyle { it.copy(rotationDegrees = snapped, customPresetName = null) }
            }

            OutlinedButton(
                onClick = onResetPosition,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, ZirnevisPalette.Divider)
            ) {
                Text("بازگرداندن موقعیت و زاویه به حالت صاف و مرکز", color = ZirnevisPalette.TextPrimary)
            }
        }
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = ZirnevisPalette.TextPrimary)
            Text(valueText, style = MaterialTheme.typography.labelLarge, color = ZirnevisPalette.AccentGold)
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = ZirnevisPalette.Primary,
                activeTrackColor = ZirnevisPalette.Primary,
                inactiveTrackColor = ZirnevisPalette.SurfaceHighlight
            )
        )
    }
}

@Composable
private fun ColorSwatchRow(title: String, selectedArgb: Long, onSelect: (Long) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(title, style = MaterialTheme.typography.bodySmall, color = ZirnevisPalette.TextPrimary)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(SWATCH_COLORS) { argb ->
                val isSelected = argb == selectedArgb
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(Color(argb))
                        .border(
                            width = if (isSelected) 3.dp else 1.5.dp,
                            color = if (isSelected) ZirnevisPalette.Primary else Color.White.copy(alpha = 0.35f),
                            shape = CircleShape
                        )
                        .clickable { onSelect(argb) }
                )
            }
        }
    }
}
