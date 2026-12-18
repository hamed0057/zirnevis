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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMerge
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FindReplace
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import ir.zirnevis.app.domain.model.ProjectData
import ir.zirnevis.app.domain.model.SubtitleCue
import ir.zirnevis.app.domain.model.TimedWord
import ir.zirnevis.app.domain.model.WritingStyle
import ir.zirnevis.app.domain.text.SrtFormatter
import ir.zirnevis.app.ui.theme.ZirnevisPalette
import ir.zirnevis.app.ui.theme.toPersian
import ir.zirnevis.app.ui.theme.toPersianDigits

private val EMPHASIS_COLORS = listOf<Long?>(
    null,        // Default style color
    0xFFFF3B5CL, // Vibrant Red/Pink
    0xFFFFE135L, // Gold
    0xFF22C55EL, // Neon Green
    0xFF38BDF8L, // Electric Cyan
    0xFFFF5733L  // Coral Orange
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SubtitleTextEditorSheet(
    project: ProjectData,
    currentPlaybackMs: Long,
    onSeekTo: (Long) -> Unit,
    onEditWord: (cueId: String, wordId: String, newText: String, emphasisColor: Long?, emphasisScale: Float) -> Unit,
    onUpdateSecondaryText: (cueId: String, text: String) -> Unit,
    onFindAndReplaceAll: (find: String, replace: String) -> Int,
    onSplitCue: (cueId: String) -> Unit,
    onMergeCueWithNext: (cueId: String) -> Unit,
    onShiftCueTiming: (cueId: String, deltaStartMs: Long, deltaEndMs: Long) -> Unit,
    onShiftAllTimings: (deltaMs: Long) -> Unit,
    onImportSrtContent: (rawContent: String) -> Int,
    onDeleteCue: (cueId: String) -> Unit,
    onAddManualCue: (atTimeMs: Long, text: String) -> Unit,
    onApplyWritingOptions: (WritingStyle, Boolean) -> Unit
) {
    val context = LocalContext.current
    var editingWord by remember { mutableStateOf<Pair<String, TimedWord>?>(null) }
    var editingSecondaryCue by remember { mutableStateOf<SubtitleCue?>(null) }
    var showAddCueDialog by remember { mutableStateOf(false) }
    var showFindReplaceDialog by remember { mutableStateOf(false) }
    var totalSyncOffsetMs by remember(project.id) { mutableStateOf(0L) }
    var toolsAccordionOpen by remember { mutableStateOf(false) }

    val srtImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                val raw = context.contentResolver.openInputStream(uri)?.use { it.bufferedReader(Charsets.UTF_8).readText() }
                val count = if (!raw.isNullOrBlank()) onImportSrtContent(raw) else 0
                if (count > 0) {
                    Toast.makeText(context, "${count.toPersian()} خط زیرنویس با موفقیت وارد شد!", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "فایل SRT/VTT معتبر نبود یا خالی بود.", Toast.LENGTH_LONG).show()
                }
            } catch (_: Exception) {
                Toast.makeText(context, "خطا در خواندن فایل زیرنویس", Toast.LENGTH_LONG).show()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Collapsible Accordion for all batch NLP, sync (±50ms), Find/Replace, and SRT Import tools!
        StudioAccordionSection(
            title = "ابزارهای متن، همگام‌سازی و SRT",
            subtitle = "همگام‌سازی ±۵۰ms • جایگزینی یکجا • رسمی/محاوره‌ای • ورود SRT",
            icon = Icons.Rounded.Tune,
            accentColor = ZirnevisPalette.AccentCyan,
            expanded = toolsAccordionOpen,
            onToggle = { toolsAccordionOpen = !toolsAccordionOpen }
        ) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                item {
                    val isFormal = project.options.writingStyle == WritingStyle.FORMAL
                    FilterChip(
                        selected = isFormal,
                        onClick = {
                            val next = if (isFormal) WritingStyle.COLLOQUIAL else WritingStyle.FORMAL
                            onApplyWritingOptions(next, project.options.removeFillers)
                        },
                        label = { Text(if (isFormal) "رسمی" else "محاوره‌ای") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ZirnevisPalette.AccentCyan.copy(alpha = 0.2f),
                            selectedLabelColor = ZirnevisPalette.AccentCyan
                        )
                    )
                }
                item {
                    FilterChip(
                        selected = project.options.removeFillers,
                        onClick = {
                            onApplyWritingOptions(project.options.writingStyle, !project.options.removeFillers)
                        },
                        label = { Text("حذف اِمم/اِاِ") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ZirnevisPalette.PrimarySoft,
                            selectedLabelColor = ZirnevisPalette.Primary
                        )
                    )
                }
                item {
                    OutlinedButton(
                        onClick = { showFindReplaceDialog = true },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Rounded.FindReplace, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("جایگزینی یکجا", style = MaterialTheme.typography.labelMedium)
                    }
                }
                item {
                    OutlinedButton(
                        onClick = { showAddCueDialog = true },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("خط جدید", style = MaterialTheme.typography.labelMedium)
                    }
                }
                item {
                    OutlinedButton(
                        onClick = {
                            try {
                                srtImportLauncher.launch(arrayOf("*/*"))
                            } catch (_: android.content.ActivityNotFoundException) {
                                Toast.makeText(context, "فایل منیجر سیستمی روی دستگاه یافت نشد", Toast.LENGTH_SHORT).show()
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        border = BorderStroke(1.dp, ZirnevisPalette.AccentCyan.copy(alpha = 0.5f))
                    ) {
                        Icon(Icons.Rounded.FileUpload, contentDescription = null, tint = ZirnevisPalette.AccentCyan, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("ورود SRT/VTT", style = MaterialTheme.typography.labelMedium, color = ZirnevisPalette.AccentCyan)
                    }
                }
            }

            // Global A/V Sync Calibration Bar (one-tap ±50ms shift across the entire video)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                color = ZirnevisPalette.Surface,
                border = BorderStroke(1.dp, ZirnevisPalette.Divider)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "همگام‌سازی کل زیرنویس",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White
                        )
                        val offsetDesc = when {
                            totalSyncOffsetMs < 0L -> "${(-totalSyncOffsetMs).toInt().toPersian()}ms زودتر"
                            totalSyncOffsetMs > 0L -> "${totalSyncOffsetMs.toInt().toPersian()}ms دیرتر"
                            else -> "تنظیم خودکار"
                        }
                        Text(
                            text = offsetDesc,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (totalSyncOffsetMs == 0L) ZirnevisPalette.TextSecondary else ZirnevisPalette.AccentCyan
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = {
                                onShiftAllTimings(-50L)
                                totalSyncOffsetMs -= 50L
                            },
                            shape = RoundedCornerShape(9.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            border = BorderStroke(1.dp, ZirnevisPalette.AccentCyan.copy(alpha = 0.45f))
                        ) {
                            Text("۵۰ms- زودتر", style = MaterialTheme.typography.labelSmall, color = ZirnevisPalette.AccentCyan)
                        }
                        OutlinedButton(
                            onClick = {
                                onShiftAllTimings(50L)
                                totalSyncOffsetMs += 50L
                            },
                            shape = RoundedCornerShape(9.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            border = BorderStroke(1.dp, ZirnevisPalette.AccentGold.copy(alpha = 0.45f))
                        ) {
                            Text("۵۰ms+ دیرتر", style = MaterialTheme.typography.labelSmall, color = ZirnevisPalette.AccentGold)
                        }
                    }
                }
            }
        }

        if (project.cues.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = ZirnevisPalette.SurfaceElevated
            ) {
                Text(
                    text = "زیرنویسی وجود ندارد. با «خط جدید» می‌توانید دستی زیرنویس اضافه کنید.",
                    modifier = Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = ZirnevisPalette.TextSecondary
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(215.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(project.cues, key = { _, c -> c.id }) { idx, cue ->
                    val isActive = currentPlaybackMs in cue.startMs..cue.endMs
                    CueEditorCard(
                        cue = cue,
                        isActive = isActive,
                        canSplit = cue.words.size >= 2,
                        canMergeNext = idx < project.cues.lastIndex,
                        onJump = { onSeekTo(cue.startMs) },
                        onTapWord = { w -> editingWord = cue.id to w },
                        onEditSecondary = { editingSecondaryCue = cue },
                        onSplit = { onSplitCue(cue.id) },
                        onMergeNext = { onMergeCueWithNext(cue.id) },
                        onShiftStart = { delta -> onShiftCueTiming(cue.id, delta, 0L) },
                        onShiftEnd = { delta -> onShiftCueTiming(cue.id, 0L, delta) },
                        onDelete = { onDeleteCue(cue.id) }
                    )
                }
            }
        }
    }

    // Word edit + Per-Word Emphasis (Color + Scale) dialog
    editingWord?.let { (cueId, word) ->
        var text by remember(word.id) { mutableStateOf(word.text) }
        var emphasisColor by remember(word.id) { mutableStateOf(word.emphasisColorArgb) }
        var enlarged by remember(word.id) { mutableStateOf(word.emphasisScale > 1.05f) }

        AlertDialog(
            onDismissRequest = { editingWord = null },
            containerColor = ZirnevisPalette.SurfaceElevated,
            title = { Text("ویرایش و تأکید روی کلمه", color = Color.White) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("متن کلمه (خالی = حذف)") }
                    )

                    Text("رنگ اختصاصی فقط برای این کلمه:", style = MaterialTheme.typography.labelMedium, color = ZirnevisPalette.TextSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        EMPHASIS_COLORS.forEach { argb ->
                            val selected = emphasisColor == argb
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(if (argb != null) Color(argb) else ZirnevisPalette.SurfaceHighlight)
                                    .border(
                                        width = if (selected) 2.5.dp else 1.dp,
                                        color = if (selected) Color.White else ZirnevisPalette.Divider,
                                        shape = CircleShape
                                    )
                                    .clickable { emphasisColor = argb },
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
                        Text("بزرگ‌تر کردن این کلمه (۱.۲۵x)", style = MaterialTheme.typography.bodyMedium, color = Color.White)
                        Switch(checked = enlarged, onCheckedChange = { enlarged = it })
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onEditWord(cueId, word.id, text, emphasisColor, if (enlarged) 1.25f else 1f)
                        editingWord = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ZirnevisPalette.Primary)
                ) { Text("ذخیره") }
            },
            dismissButton = {
                TextButton(onClick = { editingWord = null }) {
                    Text("انصراف", color = ZirnevisPalette.TextSecondary)
                }
            }
        )
    }

    // Bilingual 2nd line dialog
    editingSecondaryCue?.let { cue ->
        var sec by remember(cue.id) { mutableStateOf(cue.secondaryText.orEmpty()) }
        AlertDialog(
            onDismissRequest = { editingSecondaryCue = null },
            containerColor = ZirnevisPalette.SurfaceElevated,
            title = { Text("خط دوم زیرنویس (دوزبانه / انگلیسی)", color = Color.White) },
            text = {
                OutlinedTextField(
                    value = sec,
                    onValueChange = { sec = it },
                    placeholder = { Text("مثلاً ترجمه انگلیسی این جمله...") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onUpdateSecondaryText(cue.id, sec)
                        editingSecondaryCue = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ZirnevisPalette.Primary)
                ) { Text("ذخیره") }
            },
            dismissButton = {
                TextButton(onClick = { editingSecondaryCue = null }) { Text("انصراف") }
            }
        )
    }

    // Batch Find & Replace dialog
    if (showFindReplaceDialog) {
        var find by remember { mutableStateOf("") }
        var replace by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showFindReplaceDialog = false },
            containerColor = ZirnevisPalette.SurfaceElevated,
            title = { Text("جستجو و جایگزینی در کل ویدیو", color = Color.White) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = find,
                        onValueChange = { find = it },
                        label = { Text("کلمه اشتباه") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = replace,
                        onValueChange = { replace = it },
                        label = { Text("جایگزین صحیح") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val n = onFindAndReplaceAll(find, replace)
                        Toast.makeText(context, "${n.toPersian()} مورد اصلاح شد", Toast.LENGTH_SHORT).show()
                        showFindReplaceDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ZirnevisPalette.Primary)
                ) { Text("جایگزینی همه") }
            },
            dismissButton = {
                TextButton(onClick = { showFindReplaceDialog = false }) { Text("انصراف") }
            }
        )
    }

    // Add manual cue dialog
    if (showAddCueDialog) {
        var newCueText by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddCueDialog = false },
            containerColor = ZirnevisPalette.SurfaceElevated,
            title = { Text("افزودن زیرنویس در ${SrtFormatter.formatCompactTime(currentPlaybackMs).toPersianDigits()}") },
            text = {
                OutlinedTextField(
                    value = newCueText,
                    onValueChange = { newCueText = it },
                    placeholder = { Text("متن زیرنویس را بنویسید...") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onAddManualCue(currentPlaybackMs, newCueText)
                        showAddCueDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ZirnevisPalette.Primary)
                ) { Text("افزودن") }
            },
            dismissButton = {
                TextButton(onClick = { showAddCueDialog = false }) { Text("انصراف") }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CueEditorCard(
    cue: SubtitleCue,
    isActive: Boolean,
    canSplit: Boolean,
    canMergeNext: Boolean,
    onJump: () -> Unit,
    onTapWord: (TimedWord) -> Unit,
    onEditSecondary: () -> Unit,
    onSplit: () -> Unit,
    onMergeNext: () -> Unit,
    onShiftStart: (Long) -> Unit,
    onShiftEnd: (Long) -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onJump),
        shape = RoundedCornerShape(14.dp),
        color = if (isActive) ZirnevisPalette.PrimarySoft else ZirnevisPalette.SurfaceElevated,
        border = BorderStroke(1.dp, if (isActive) ZirnevisPalette.Primary else ZirnevisPalette.Divider)
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                cue.words.forEach { word ->
                    val hasEmp = word.emphasisColorArgb != null || word.emphasisScale > 1.05f
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = ZirnevisPalette.Surface,
                        border = BorderStroke(
                            1.dp,
                            word.emphasisColorArgb?.let { Color(it) } ?: ZirnevisPalette.Divider
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onTapWord(word) }
                    ) {
                        Text(
                            text = word.text,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = word.emphasisColorArgb?.let { Color(it) }
                                ?: if (hasEmp) ZirnevisPalette.AccentGold else ZirnevisPalette.TextPrimary
                        )
                    }
                }
            }

            if (!cue.secondaryText.isNullOrBlank()) {
                Text(
                    text = "دوزبانه: ${cue.secondaryText}",
                    style = MaterialTheme.typography.labelMedium,
                    color = ZirnevisPalette.AccentCyan
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TimingStepper("شروع", SrtFormatter.formatCompactTime(cue.startMs).toPersianDigits(), { onShiftStart(-100L) }, { onShiftStart(100L) })
                TimingStepper("پایان", SrtFormatter.formatCompactTime(cue.endMs).toPersianDigits(), { onShiftEnd(-100L) }, { onShiftEnd(100L) })

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onEditSecondary, modifier = Modifier.size(26.dp)) {
                        Icon(Icons.Rounded.Translate, contentDescription = "خط دوم دوزبانه", tint = ZirnevisPalette.AccentCyan, modifier = Modifier.size(16.dp))
                    }
                    if (canSplit) {
                        IconButton(onClick = onSplit, modifier = Modifier.size(26.dp)) {
                            Icon(Icons.AutoMirrored.Rounded.CallSplit, contentDescription = "شکستن خط", tint = ZirnevisPalette.TextSecondary, modifier = Modifier.size(16.dp))
                        }
                    }
                    if (canMergeNext) {
                        IconButton(onClick = onMergeNext, modifier = Modifier.size(26.dp)) {
                            Icon(Icons.AutoMirrored.Rounded.CallMerge, contentDescription = "ادغام با خط بعد", tint = ZirnevisPalette.TextSecondary, modifier = Modifier.size(16.dp))
                        }
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(26.dp)) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف", tint = ZirnevisPalette.TextSecondary, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun TimingStepper(label: String, timeText: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("$label:", style = MaterialTheme.typography.labelMedium, color = ZirnevisPalette.TextSecondary)
        IconButton(onClick = onMinus, modifier = Modifier.size(24.dp)) {
            Icon(Icons.Rounded.Remove, contentDescription = "-0.1s", modifier = Modifier.size(14.dp))
        }
        Text(timeText, style = MaterialTheme.typography.labelMedium, color = ZirnevisPalette.AccentCyan)
        IconButton(onClick = onPlus, modifier = Modifier.size(24.dp)) {
            Icon(Icons.Rounded.Add, contentDescription = "+0.1s", modifier = Modifier.size(14.dp))
        }
    }
}
