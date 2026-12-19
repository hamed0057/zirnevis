package ir.zirnevis.app.ui.editor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import ir.zirnevis.app.data.repository.ProjectRepository
import ir.zirnevis.app.domain.model.ExportAspectRatio
import ir.zirnevis.app.domain.model.ExportMode
import ir.zirnevis.app.domain.model.ExportQuality
import ir.zirnevis.app.domain.model.FrameFitMode
import ir.zirnevis.app.domain.model.ProjectData
import ir.zirnevis.app.domain.model.StyleConfig
import ir.zirnevis.app.domain.model.SubtitleCue
import ir.zirnevis.app.domain.model.SubtitleStylePreset
import ir.zirnevis.app.domain.model.TimedWord
import ir.zirnevis.app.domain.model.UserCustomStyle
import ir.zirnevis.app.domain.model.ViralStylePack
import ir.zirnevis.app.domain.model.WritingStyle
import ir.zirnevis.app.domain.text.PersianTextProcessor
import ir.zirnevis.app.domain.text.SrtParser
import ir.zirnevis.app.engine.service.BackgroundExportState
import ir.zirnevis.app.engine.service.BackgroundJobCoordinator
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

class EditorViewModel(
    private val projectId: String,
    private val repository: ProjectRepository,
    private val jobCoordinator: BackgroundJobCoordinator
) : ViewModel() {

    private val _project = MutableStateFlow<ProjectData?>(null)
    val project: StateFlow<ProjectData?> = _project.asStateFlow()

    val customStyles: StateFlow<List<UserCustomStyle>> = repository.observeCustomStyles()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val exportState: StateFlow<BackgroundExportState> = jobCoordinator.exportState

    private val undoStack = ArrayDeque<ProjectData>()
    private val redoStack = ArrayDeque<ProjectData>()
    private var lastUndoPushMs = 0L

    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    private val _canRedo = MutableStateFlow(false)
    val canRedo: StateFlow<Boolean> = _canRedo.asStateFlow()

    private var autoSaveJob: Job? = null

    init {
        viewModelScope.launch {
            _project.value = repository.getProject(projectId)
        }
    }

    fun undo() {
        val current = _project.value ?: return
        val previous = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(current)
        if (redoStack.size > MAX_UNDO_HISTORY) redoStack.removeFirst()
        _project.value = previous
        syncHistoryFlags()
        scheduleAutoSave(previous)
    }

    fun redo() {
        val current = _project.value ?: return
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(current)
        if (undoStack.size > MAX_UNDO_HISTORY) undoStack.removeFirst()
        _project.value = next
        syncHistoryFlags()
        scheduleAutoSave(next)
    }

    fun renameProject(newTitle: String) {
        val cleaned = newTitle.trim()
        if (cleaned.isEmpty()) return
        updateProject { it.copy(title = cleaned) }
    }

    fun applyStylePack(pack: ViralStylePack) {
        updateProject { current ->
            val packConfig = pack.buildConfig().copy(
                positionX = current.styleConfig.positionX,
                positionY = current.styleConfig.positionY,
                rotationDegrees = current.styleConfig.rotationDegrees,
                watermarkText = current.styleConfig.watermarkText,
                watermarkPosition = current.styleConfig.watermarkPosition,
                persianDigitsInSubtitles = current.styleConfig.persianDigitsInSubtitles
            )
            val cues = if (packConfig.maxWordsPerCue != current.styleConfig.maxWordsPerCue) {
                PersianTextProcessor.buildCues(
                    words = current.cues.flatMap { it.words },
                    maxWordsPerCue = packConfig.maxWordsPerCue,
                    pauseSplitThresholdMs = current.options.pauseSplitThresholdMs
                )
            } else {
                current.cues
            }
            current.copy(styleConfig = packConfig, cues = cues)
        }
    }

    fun selectPreset(preset: SubtitleStylePreset) {
        updateProject { current ->
            val defaultConfig = StyleConfig.defaultFor(preset).copy(
                positionX = current.styleConfig.positionX,
                positionY = current.styleConfig.positionY,
                rotationDegrees = current.styleConfig.rotationDegrees,
                customFontPath = current.styleConfig.customFontPath,
                autoEmojiEnabled = current.styleConfig.autoEmojiEnabled,
                persianDigitsInSubtitles = current.styleConfig.persianDigitsInSubtitles,
                watermarkText = current.styleConfig.watermarkText,
                watermarkPosition = current.styleConfig.watermarkPosition
            )
            val cues = if (defaultConfig.maxWordsPerCue != current.styleConfig.maxWordsPerCue) {
                PersianTextProcessor.buildCues(
                    words = current.cues.flatMap { it.words },
                    maxWordsPerCue = defaultConfig.maxWordsPerCue,
                    pauseSplitThresholdMs = current.options.pauseSplitThresholdMs
                )
            } else {
                current.cues
            }
            current.copy(styleConfig = defaultConfig, cues = cues)
        }
    }

    fun applyCustomStyle(custom: UserCustomStyle) {
        updateProject { current ->
            val cues = if (custom.config.maxWordsPerCue != current.styleConfig.maxWordsPerCue) {
                PersianTextProcessor.buildCues(
                    words = current.cues.flatMap { it.words },
                    maxWordsPerCue = custom.config.maxWordsPerCue,
                    pauseSplitThresholdMs = current.options.pauseSplitThresholdMs
                )
            } else {
                current.cues
            }
            current.copy(styleConfig = custom.config, cues = cues)
        }
    }

    fun updateAspectRatio(aspectRatio: ExportAspectRatio) {
        updateProject { it.copy(aspectRatio = aspectRatio) }
    }

    fun updateFrameFitMode(fitMode: FrameFitMode) {
        updateProject { it.copy(frameFitMode = fitMode) }
    }

    fun updateVideoZoom(zoom: Float) {
        updateProject(coalesceHistory = true) {
            it.copy(videoZoom = zoom.coerceIn(1.0f, 1.8f))
        }
    }

    fun updateMirrorVideo(mirror: Boolean) {
        updateProject { it.copy(mirrorVideoHorizontally = mirror) }
    }

    fun updateBlurBgRadius(radius: Float) {
        updateProject(coalesceHistory = true) {
            it.copy(blurBgRadius = radius.coerceIn(8f, 36f))
        }
    }

    fun resetFramingControls() {
        updateProject {
            it.copy(
                aspectRatio = if (it.isAudioOnly) ExportAspectRatio.REELS_9_16 else ExportAspectRatio.ORIGINAL,
                frameFitMode = FrameFitMode.FIT,
                videoZoom = 1.0f,
                mirrorVideoHorizontally = false,
                blurBgRadius = 22f
            )
        }
    }

    fun updateStyleConfig(transform: (StyleConfig) -> StyleConfig) {
        updateProject { current ->
            val updated = transform(current.styleConfig)
            val cues = if (updated.maxWordsPerCue != current.styleConfig.maxWordsPerCue) {
                PersianTextProcessor.buildCues(
                    words = current.cues.flatMap { it.words },
                    maxWordsPerCue = updated.maxWordsPerCue,
                    pauseSplitThresholdMs = current.options.pauseSplitThresholdMs
                )
            } else {
                current.cues
            }
            current.copy(styleConfig = updated, cues = cues)
        }
    }

    fun updateSubtitlePosition(normX: Float, normY: Float) {
        updateProject(coalesceHistory = true) { current ->
            current.copy(
                styleConfig = current.styleConfig.copy(
                    positionX = normX.coerceIn(0.12f, 0.88f),
                    positionY = normY.coerceIn(0.10f, 0.92f)
                )
            )
        }
    }

    fun updateSubtitleTransform(
        normX: Float,
        normY: Float,
        fontSizeSp: Float,
        rotationDegrees: Float
    ) {
        updateProject(coalesceHistory = true) { current ->
            current.copy(
                styleConfig = current.styleConfig.copy(
                    positionX = normX.coerceIn(0.12f, 0.88f),
                    positionY = normY.coerceIn(0.10f, 0.92f),
                    fontSizeSp = fontSizeSp.coerceIn(18f, 72f),
                    rotationDegrees = rotationDegrees.coerceIn(-25f, 25f),
                    customPresetName = null
                )
            )
        }
    }

    fun updateCuePositionOverride(cueId: String, customX: Float?, customY: Float?) {
        updateProject(coalesceHistory = true) { current ->
            current.copy(
                cues = current.cues.map { cue ->
                    if (cue.id == cueId) {
                        cue.copy(
                            customPositionX = customX?.coerceIn(0.12f, 0.88f),
                            customPositionY = customY?.coerceIn(0.10f, 0.92f)
                        )
                    } else cue
                }
            )
        }
    }

    fun updateTrimRange(startMs: Long, endMs: Long) {
        updateProject(coalesceHistory = true) { current ->
            val maxDur = current.durationMs.coerceAtLeast(1_000L)
            val clampedStart = startMs.coerceIn(0L, (maxDur - 500L).coerceAtLeast(0L))
            val clampedEnd = endMs.coerceIn(clampedStart + 500L, maxDur)
            val isFull = clampedStart <= 50L && clampedEnd >= maxDur - 50L
            current.copy(
                trimStartMs = if (isFull) 0L else clampedStart,
                trimEndMs = if (isFull) 0L else clampedEnd
            )
        }
    }

    fun importSubtitlesFromContent(rawSrtOrVtt: String): Int {
        val parsed = SrtParser.parse(rawSrtOrVtt)
        if (parsed.isEmpty()) return 0
        updateProject { current ->
            current.copy(
                cues = parsed,
                rawWords = parsed.flatMap { it.words }
            )
        }
        return parsed.size
    }

    fun resetSubtitlePosition() {
        updateStyleConfig { it.copy(positionX = 0.5f, positionY = 0.76f, rotationDegrees = 0f) }
    }

    fun updateCueFullText(
        cueId: String,
        newFullText: String,
        secondaryText: String? = null,
        updateSecondary: Boolean = false
    ) {
        updateProject { current ->
            val updatedCues = current.cues.mapNotNull { cue ->
                if (cue.id != cueId) return@mapNotNull cue
                val rebuilt = rebuildCueWordsFromText(cue, newFullText) ?: return@mapNotNull null
                if (updateSecondary) {
                    rebuilt.copy(secondaryText = secondaryText?.trim()?.takeIf { it.isNotEmpty() })
                } else {
                    rebuilt
                }
            }
            val syncedRaw = updatedCues.flatMap { it.words }
            current.copy(cues = updatedCues, rawWords = syncedRaw)
        }
    }

    fun updateWord(
        cueId: String,
        wordId: String,
        newText: String,
        emphasisColorArgb: Long?,
        emphasisScale: Float
    ) {
        val cleaned = PersianTextProcessor.normalizePersianCharacters(newText).trim()
        updateProject { current ->
            val updatedCues = current.cues.mapNotNull { cue ->
                if (cue.id != cueId) return@mapNotNull cue
                val updatedWords = if (cleaned.isEmpty()) {
                    cue.words.filterNot { it.id == wordId }
                } else {
                    cue.words.map { w ->
                        if (w.id == wordId) {
                            w.copy(
                                text = cleaned,
                                emphasisColorArgb = emphasisColorArgb,
                                emphasisScale = emphasisScale.coerceIn(0.85f, 1.5f)
                            )
                        } else w
                    }
                }
                if (updatedWords.isEmpty()) null else cue.copy(
                    words = updatedWords,
                    startMs = updatedWords.first().startMs,
                    endMs = updatedWords.last().endMs
                )
            }
            current.copy(cues = updatedCues, rawWords = updatedCues.flatMap { it.words })
        }
    }

    fun updateSecondaryText(cueId: String, secondaryText: String) {
        val cleaned = secondaryText.trim().takeIf { it.isNotEmpty() }
        updateProject { current ->
            current.copy(
                cues = current.cues.map { cue ->
                    if (cue.id == cueId) cue.copy(secondaryText = cleaned) else cue
                }
            )
        }
    }

    fun findAndReplaceAll(find: String, replace: String): Int {
        val target = find.trim()
        if (target.isEmpty()) return 0
        var count = 0
        updateProject { current ->
            val updatedCues = current.cues.map { cue ->
                val newWords = cue.words.map { w ->
                    if (w.text.contains(target, ignoreCase = true)) {
                        count++
                        w.copy(text = w.text.replace(target, replace.trim(), ignoreCase = true))
                    } else w
                }
                cue.copy(words = newWords)
            }
            current.copy(cues = updatedCues, rawWords = updatedCues.flatMap { it.words })
        }
        return count
    }

    fun splitCue(cueId: String) {
        updateProject { current ->
            val out = mutableListOf<SubtitleCue>()
            for (cue in current.cues) {
                if (cue.id == cueId && cue.words.size >= 2) {
                    val mid = cue.words.size / 2
                    val firstHalf = cue.words.subList(0, mid)
                    val secondHalf = cue.words.subList(mid, cue.words.size)
                    out.add(
                        SubtitleCue(
                            id = UUID.randomUUID().toString(),
                            words = firstHalf.toList(),
                            startMs = firstHalf.first().startMs,
                            endMs = firstHalf.last().endMs,
                            secondaryText = cue.secondaryText
                        )
                    )
                    out.add(
                        SubtitleCue(
                            id = UUID.randomUUID().toString(),
                            words = secondHalf.toList(),
                            startMs = secondHalf.first().startMs,
                            endMs = secondHalf.last().endMs
                        )
                    )
                } else {
                    out.add(cue)
                }
            }
            current.copy(cues = out, rawWords = out.flatMap { it.words })
        }
    }

    fun mergeCueWithNext(cueId: String) {
        updateProject { current ->
            val idx = current.cues.indexOfFirst { it.id == cueId }
            if (idx < 0 || idx >= current.cues.lastIndex) return@updateProject current
            val first = current.cues[idx]
            val second = current.cues[idx + 1]
            val mergedWords = first.words + second.words
            val mergedSecondary = listOfNotNull(first.secondaryText, second.secondaryText)
                .joinToString(" ").takeIf { it.isNotBlank() }
            val merged = SubtitleCue(
                id = first.id,
                words = mergedWords,
                startMs = mergedWords.first().startMs,
                endMs = mergedWords.last().endMs,
                secondaryText = mergedSecondary
            )
            val newList = current.cues.toMutableList()
            newList[idx] = merged
            newList.removeAt(idx + 1)
            current.copy(cues = newList, rawWords = newList.flatMap { it.words })
        }
    }

    fun shiftAllTimings(deltaMs: Long) {
        if (deltaMs == 0L) return
        updateProject { current ->
            val shiftedRaw = current.rawWords.map { w ->
                val s = (w.startMs + deltaMs).coerceAtLeast(0L)
                val dur = (w.endMs - w.startMs).coerceAtLeast(50L)
                w.copy(startMs = s, endMs = s + dur)
            }
            val shiftedCues = current.cues.map { cue ->
                val shiftedWords = cue.words.map { w ->
                    val s = (w.startMs + deltaMs).coerceAtLeast(0L)
                    val dur = (w.endMs - w.startMs).coerceAtLeast(50L)
                    w.copy(startMs = s, endMs = s + dur)
                }
                val newStart = shiftedWords.firstOrNull()?.startMs
                    ?: (cue.startMs + deltaMs).coerceAtLeast(0L)
                val newEnd = shiftedWords.lastOrNull()?.endMs
                    ?: (cue.endMs + deltaMs).coerceAtLeast(newStart + 100L)
                cue.copy(words = shiftedWords, startMs = newStart, endMs = newEnd.coerceAtLeast(newStart + 100L))
            }
            current.copy(rawWords = shiftedRaw, cues = shiftedCues)
        }
    }

    fun shiftCueTiming(cueId: String, deltaStartMs: Long, deltaEndMs: Long) {
        updateProject { current ->
            val updatedCues = current.cues.map { cue ->
                if (cue.id != cueId) return@map cue
                val newStart = (cue.startMs + deltaStartMs).coerceAtLeast(0L)
                val newEnd = (cue.endMs + deltaEndMs).coerceAtLeast(newStart + 150L)
                val oldSpan = (cue.endMs - cue.startMs).coerceAtLeast(1L).toDouble()
                val newSpan = (newEnd - newStart).toDouble()

                val remappedWords = cue.words.map { word ->
                    val relStart = ((word.startMs - cue.startMs).toDouble() / oldSpan).coerceIn(0.0, 1.0)
                    val relEnd = ((word.endMs - cue.startMs).toDouble() / oldSpan).coerceIn(relStart, 1.0)
                    val wStart = newStart + (relStart * newSpan).toLong()
                    val wEnd = (newStart + (relEnd * newSpan).toLong()).coerceAtLeast(wStart + 40L)
                    word.copy(startMs = wStart, endMs = wEnd)
                }
                cue.copy(words = remappedWords, startMs = newStart, endMs = newEnd)
            }.sortedBy { it.startMs }
            current.copy(cues = updatedCues, rawWords = updatedCues.flatMap { it.words })
        }
    }

    fun deleteCue(cueId: String) {
        updateProject { current ->
            val remaining = current.cues.filterNot { it.id == cueId }
            current.copy(cues = remaining, rawWords = remaining.flatMap { it.words })
        }
    }

    fun addManualCue(atTimeMs: Long, text: String) {
        val parts = text.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (parts.isEmpty()) return
        val start = atTimeMs.coerceAtLeast(0L)
        val totalDur = (parts.size * 380L).coerceIn(900L, 4000L)
        val perWord = totalDur / parts.size
        val words = parts.mapIndexed { idx, token ->
            TimedWord(
                id = UUID.randomUUID().toString(),
                text = PersianTextProcessor.normalizePersianCharacters(token),
                startMs = start + idx * perWord,
                endMs = start + (idx + 1) * perWord
            )
        }
        val newCue = SubtitleCue(
            id = UUID.randomUUID().toString(),
            words = words,
            startMs = words.first().startMs,
            endMs = words.last().endMs
        )
        updateProject { current ->
            val updated = (current.cues + newCue).sortedBy { it.startMs }
            current.copy(cues = updated, rawWords = updated.flatMap { it.words })
        }
    }

    fun applyWritingStyleAndFillers(writingStyle: WritingStyle, removeFillers: Boolean) {
        updateProject { current ->
            val sourceWords = if (current.rawWords.isNotEmpty()) current.rawWords else current.cues.flatMap { it.words }
            val processed = PersianTextProcessor.processWords(
                words = sourceWords,
                removeFillers = removeFillers,
                writingStyle = writingStyle
            )
            val newOptions = current.options.copy(
                writingStyle = writingStyle,
                removeFillers = removeFillers
            )
            val newCues = PersianTextProcessor.buildCues(
                words = processed,
                maxWordsPerCue = current.styleConfig.maxWordsPerCue,
                pauseSplitThresholdMs = newOptions.pauseSplitThresholdMs
            )
            current.copy(options = newOptions, cues = newCues)
        }
    }

    fun saveCurrentAsCustomStyle(name: String) {
        val currentStyle = _project.value?.styleConfig ?: return
        val cleaned = name.trim().ifBlank { "طرح اختصاصی من" }
        viewModelScope.launch {
            repository.saveCustomStyle(cleaned, currentStyle)
        }
    }

    fun deleteCustomStyle(styleId: String) {
        viewModelScope.launch {
            repository.deleteCustomStyle(styleId)
        }
    }

    fun exportVideo(quality: ExportQuality, exportMode: ExportMode) {
        val current = _project.value ?: return
        jobCoordinator.startVideoExport(current, quality, exportMode)
    }

    fun exportSrt() {
        val current = _project.value ?: return
        jobCoordinator.exportSrt(current)
    }

    fun exportVtt() {
        val current = _project.value ?: return
        jobCoordinator.exportVtt(current)
    }

    fun exportTranscript() {
        val current = _project.value ?: return
        jobCoordinator.exportTranscript(current)
    }

    fun cancelExport() = jobCoordinator.cancelExport()

    fun resetExportState() = jobCoordinator.resetExportState()

    fun saveNow() {
        val current = _project.value ?: return
        viewModelScope.launch { repository.saveProject(current) }
    }

    private fun updateProject(
        coalesceHistory: Boolean = false,
        transform: (ProjectData) -> ProjectData
    ) {
        val current = _project.value ?: return
        val updated = transform(current).copy(updatedAtEpochMs = System.currentTimeMillis())
        if (updated == current) return

        val now = System.currentTimeMillis()
        val shouldPushUndo = !coalesceHistory || (now - lastUndoPushMs) > 650L || undoStack.isEmpty()
        if (shouldPushUndo) {
            undoStack.addLast(current)
            if (undoStack.size > MAX_UNDO_HISTORY) undoStack.removeFirst()
            lastUndoPushMs = now
        }
        redoStack.clear()
        syncHistoryFlags()

        _project.value = updated
        scheduleAutoSave(updated)
    }

    private fun syncHistoryFlags() {
        _canUndo.value = undoStack.isNotEmpty()
        _canRedo.value = redoStack.isNotEmpty()
    }

    private fun scheduleAutoSave(projectData: ProjectData) {
        autoSaveJob?.cancel()
        autoSaveJob = viewModelScope.launch {
            delay(450L)
            repository.saveProject(projectData)
        }
    }

    class Factory(
        private val projectId: String,
        private val repository: ProjectRepository,
        private val jobCoordinator: BackgroundJobCoordinator
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return EditorViewModel(projectId, repository, jobCoordinator) as T
        }
    }

    companion object {
        private const val MAX_UNDO_HISTORY = 40

        /**
         * Rebuilds a cue's TimedWords from user-edited full sentence text while preserving exact
         * word timings & per-word emphasis whenever word count matches, or smoothly redistributing
         * the cue's timespan proportionally by character weight when words are added or removed.
         */
        fun rebuildCueWordsFromText(cue: SubtitleCue, newFullText: String): SubtitleCue? {
            val normalized = PersianTextProcessor.normalizePersianCharacters(newFullText).trim()
            val tokens = normalized.split(Regex("\\s+")).filter { it.isNotBlank() }
            if (tokens.isEmpty()) return null

            val updatedWords = if (tokens.size == cue.words.size) {
                cue.words.mapIndexed { idx, oldWord ->
                    oldWord.copy(text = tokens[idx])
                }
            } else {
                val cueStart = cue.startMs.coerceAtLeast(0L)
                val cueEnd = cue.endMs.coerceAtLeast(cueStart + tokens.size * 60L)
                val spanMs = (cueEnd - cueStart).toDouble()
                val weights = tokens.map { it.length.coerceAtLeast(2).toDouble() }
                val totalWeight = weights.sum().coerceAtLeast(1.0)

                val emphasisByText = cue.words
                    .filter { it.emphasisColorArgb != null || it.emphasisScale > 1.05f }
                    .associateBy { it.text }

                var accWeight = 0.0
                var prevEnd = cueStart
                tokens.mapIndexed { idx, token ->
                    val startMs = if (idx == 0) cueStart else prevEnd
                    accWeight += weights[idx]
                    val targetEnd = if (idx == tokens.lastIndex) {
                        cueEnd
                    } else {
                        (cueStart + (accWeight / totalWeight) * spanMs).toLong()
                    }
                    val endMs = targetEnd.coerceAtLeast(startMs + 50L)
                    prevEnd = endMs
                    val prevStyle = emphasisByText[token]
                    TimedWord(
                        id = UUID.randomUUID().toString(),
                        text = token,
                        startMs = startMs,
                        endMs = endMs,
                        emphasisColorArgb = prevStyle?.emphasisColorArgb,
                        emphasisScale = prevStyle?.emphasisScale ?: 1f
                    )
                }
            }

            return cue.copy(
                words = updatedWords,
                startMs = updatedWords.first().startMs,
                endMs = updatedWords.last().endMs
            )
        }
    }
}
