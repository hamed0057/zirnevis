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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.zirnevis.app.domain.model.StyleConfig
import ir.zirnevis.app.domain.model.SubtitleStylePreset
import ir.zirnevis.app.domain.model.UserCustomStyle
import ir.zirnevis.app.domain.model.ViralStylePack
import ir.zirnevis.app.ui.theme.VazirmatnFontFamily
import ir.zirnevis.app.ui.theme.ZirnevisPalette
import ir.zirnevis.app.ui.theme.toPersian

@Composable
fun StyleGallerySheet(
    currentStyle: StyleConfig,
    customStyles: List<UserCustomStyle>,
    onApplyStylePack: (ViralStylePack) -> Unit,
    onSelectPreset: (SubtitleStylePreset) -> Unit,
    onSelectCustomStyle: (UserCustomStyle) -> Unit,
    onSaveCustomStyle: (String) -> Unit,
    onDeleteCustomStyle: (String) -> Unit
) {
    var showSaveDialog by remember { mutableStateOf(false) }
    var packsAccordionOpen by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Collapsible Accordion for 1-Tap Viral Packs & Saved Custom Styles (keeps 18 styles grid clean!)
        StudioAccordionSection(
            title = "پکیج‌های آماده وایرال و طرح‌های من",
            subtitle = "۶ پکیج آماده یک‌کلیکی${if (customStyles.isNotEmpty()) " • ${customStyles.size.toPersian()} طرح ذخیره" else ""}",
            icon = Icons.Rounded.AutoAwesome,
            accentColor = ZirnevisPalette.AccentGold,
            expanded = packsAccordionOpen,
            onToggle = { packsAccordionOpen = !packsAccordionOpen }
        ) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                items(StyleConfig.VIRAL_STYLE_PACKS, key = { it.id }) { pack ->
                    Surface(
                        onClick = { onApplyStylePack(pack) },
                        shape = RoundedCornerShape(11.dp),
                        color = Color(pack.accentColorArgb).copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, Color(pack.accentColorArgb).copy(alpha = 0.42f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(pack.emoji, fontSize = 14.sp)
                            Column {
                                Text(
                                    text = pack.title,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1
                                )
                                Text(
                                    text = pack.subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(pack.accentColorArgb),
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            if (customStyles.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(customStyles, key = { it.id }) { custom ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = ZirnevisPalette.SurfaceElevated,
                            border = BorderStroke(
                                1.dp,
                                if (currentStyle.customPresetName == custom.name) ZirnevisPalette.AccentGold else ZirnevisPalette.Divider
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onSelectCustomStyle(custom) }
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 3.dp, bottom = 3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "★ ${custom.name}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = ZirnevisPalette.AccentGold
                                )
                                IconButton(
                                    onClick = { onDeleteCustomStyle(custom.id) },
                                    modifier = Modifier.size(24.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Close,
                                        contentDescription = "حذف طرح",
                                        tint = ZirnevisPalette.TextSecondary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = { showSaveDialog = true },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp),
                border = BorderStroke(1.dp, ZirnevisPalette.AccentGold.copy(alpha = 0.55f))
            ) {
                Icon(
                    Icons.Rounded.BookmarkAdd,
                    contentDescription = null,
                    tint = ZirnevisPalette.AccentGold,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = "ذخیره ترکیب فعلی به‌عنوان «طرح من»",
                    style = MaterialTheme.typography.labelMedium,
                    color = ZirnevisPalette.AccentGold
                )
            }
        }

        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(if (packsAccordionOpen) 130.dp else 195.dp)
        ) {
            items(SubtitleStylePreset.entries) { preset ->
                val isSelected = currentStyle.preset == preset && currentStyle.customPresetName == null
                StylePresetTile(
                    preset = preset,
                    selected = isSelected,
                    onClick = { onSelectPreset(preset) }
                )
            }
        }
    }

    if (showSaveDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            containerColor = ZirnevisPalette.SurfaceElevated,
            title = { Text("ذخیره طرح اختصاصی", color = ZirnevisPalette.TextPrimary) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = { Text("مثلاً: استایل پیج من") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSaveCustomStyle(name)
                        showSaveDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ZirnevisPalette.Primary)
                ) {
                    Text("ذخیره")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) {
                    Text("انصراف", color = ZirnevisPalette.TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun StylePresetTile(
    preset: SubtitleStylePreset,
    selected: Boolean,
    onClick: () -> Unit
) {
    val cfg = remember(preset) { StyleConfig.defaultFor(preset) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = if (selected) ZirnevisPalette.PrimarySoft else ZirnevisPalette.SurfaceElevated,
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) ZirnevisPalette.Primary else ZirnevisPalette.Divider
        )
    ) {
        Column(
            modifier = Modifier.padding(7.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(Color(0xFF06070B)),
                contentAlignment = Alignment.Center
            ) {
                PresetMiniBadge(preset = preset, cfg = cfg)
            }

            Text(
                text = preset.persianTitle,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = if (selected) ZirnevisPalette.Primary else ZirnevisPalette.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun PresetMiniBadge(preset: SubtitleStylePreset, cfg: StyleConfig) {
    when (preset) {
        SubtitleStylePreset.HIGHLIGHT -> {
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("امروز", color = Color.White, fontFamily = VazirmatnFontFamily, fontSize = 11.sp, fontWeight = FontWeight.Black)
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color(cfg.highlightPillColorArgb))
                        .padding(horizontal = 4.dp, vertical = 1.dp)
                ) {
                    Text("جالب", color = Color.White, fontFamily = VazirmatnFontFamily, fontSize = 11.sp, fontWeight = FontWeight.Black)
                }
            }
        }
        SubtitleStylePreset.HORMOZI -> {
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("بچه‌ها", color = Color(0xFFFFE135), fontFamily = VazirmatnFontFamily, fontSize = 12.sp, fontWeight = FontWeight.Black)
                Text("ببین!", color = Color(0xFF22C55E), fontFamily = VazirmatnFontFamily, fontSize = 12.sp, fontWeight = FontWeight.Black)
            }
        }
        SubtitleStylePreset.COMIC_3D -> {
            Text(
                text = "بولد ۳بعدی",
                style = TextStyle(
                    fontFamily = VazirmatnFontFamily,
                    fontWeight = FontWeight.Black,
                    fontSize = 12.sp,
                    color = Color(0xFFFFE135),
                    shadow = Shadow(Color.Black, Offset(4f, 4f), 1f)
                )
            )
        }
        SubtitleStylePreset.GLASS_PILL -> {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0x88141824))
                    .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            ) {
                Text("شیشه‌ای", color = Color(0xFF38BDF8), fontFamily = VazirmatnFontFamily, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
        SubtitleStylePreset.GRADIENT_FIRE -> {
            Text(
                text = "آتشین",
                style = TextStyle(
                    fontFamily = VazirmatnFontFamily,
                    fontWeight = FontWeight.Black,
                    fontSize = 13.sp,
                    brush = Brush.horizontalGradient(listOf(Color(0xFFFFD43B), Color(0xFFFF5733), Color(0xFFFF2E7E)))
                )
            )
        }
        SubtitleStylePreset.UNDERLINE -> {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("زیرخط", color = Color.White, fontFamily = VazirmatnFontFamily, fontSize = 11.sp, fontWeight = FontWeight.Black)
                Box(
                    modifier = Modifier
                        .width(34.dp)
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color(cfg.activeWordColorArgb))
                )
            }
        }
        SubtitleStylePreset.FULL_BOX -> {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xFFFFE135))
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            ) {
                Text("باکس رنگی", color = Color.Black, fontFamily = VazirmatnFontFamily, fontSize = 11.sp, fontWeight = FontWeight.Black)
            }
        }
        SubtitleStylePreset.GLITCH_RGB -> {
            Box(contentAlignment = Alignment.Center) {
                Text("گلیچ", color = Color(0xFF00F0FF), fontFamily = VazirmatnFontFamily, fontSize = 13.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(end = 3.dp))
                Text("گلیچ", color = Color(0xFFFF2A5F), fontFamily = VazirmatnFontFamily, fontSize = 13.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(start = 3.dp))
                Text("گلیچ", color = Color.White, fontFamily = VazirmatnFontFamily, fontSize = 13.sp, fontWeight = FontWeight.Black)
            }
        }
        SubtitleStylePreset.NEWS_BAR -> {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(Color(0xCC0E111B))
                    .padding(horizontal = 6.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(modifier = Modifier.width(3.dp).height(14.dp).background(Color(0xFFFF5733)))
                Text("پادکست", color = Color.White, fontFamily = VazirmatnFontFamily, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
        SubtitleStylePreset.KARAOKE -> {
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("خیلی", color = Color(cfg.activeWordColorArgb), fontFamily = VazirmatnFontFamily, fontSize = 12.sp, fontWeight = FontWeight.Black)
                Text("خوب", color = Color.White.copy(alpha = 0.65f), fontFamily = VazirmatnFontFamily, fontSize = 12.sp, fontWeight = FontWeight.Black)
            }
        }
        SubtitleStylePreset.NEON -> {
            Text(
                text = "نئونی",
                style = TextStyle(
                    fontFamily = VazirmatnFontFamily,
                    fontWeight = FontWeight.Black,
                    fontSize = 13.sp,
                    color = Color.White,
                    shadow = Shadow(Color(cfg.neonGlowColorArgb), Offset.Zero, 16f)
                )
            )
        }
        SubtitleStylePreset.CINEMATIC -> {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xAA0C0E16))
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            ) {
                Text("سینمایی", color = Color(0xFFF8FAAC), fontFamily = VazirmatnFontFamily, fontSize = 11.sp)
            }
        }
        SubtitleStylePreset.TYPEWRITER -> {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(Color(0xAA0F172A))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text("تایپی|", color = Color(0xFF38BDF8), fontFamily = VazirmatnFontFamily, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
        SubtitleStylePreset.SINGLE_WORD -> {
            Text(
                text = "عالی!",
                color = Color(cfg.activeWordColorArgb),
                fontFamily = VazirmatnFontFamily,
                fontSize = 15.sp,
                fontWeight = FontWeight.Black
            )
        }
        SubtitleStylePreset.POPUP -> {
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("یه", color = Color.White, fontFamily = VazirmatnFontFamily, fontSize = 10.sp)
                Text("پاپ!", color = Color(cfg.activeWordColorArgb), fontFamily = VazirmatnFontFamily, fontSize = 14.sp, fontWeight = FontWeight.Black)
            }
        }
        SubtitleStylePreset.INSTAGRAM -> {
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("ریلز", color = Color.White, fontFamily = VazirmatnFontFamily, fontSize = 12.sp, fontWeight = FontWeight.Black)
                Text("پرو", color = Color(cfg.activeWordColorArgb), fontFamily = VazirmatnFontFamily, fontSize = 12.sp, fontWeight = FontWeight.Black)
            }
        }
        SubtitleStylePreset.MINIMAL -> {
            Text("ساده", color = Color(0xFFF5F5F7), fontFamily = VazirmatnFontFamily, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
        SubtitleStylePreset.CLASSIC -> {
            Text(
                text = "کلاسیک",
                style = TextStyle(
                    fontFamily = VazirmatnFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    color = Color.White,
                    shadow = Shadow(Color.Black, Offset(2f, 2f), 4f)
                )
            )
        }
    }
}
