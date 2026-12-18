package ir.zirnevis.app.domain.text

import ir.zirnevis.app.domain.model.TimedWord
import ir.zirnevis.app.engine.whisper.NativeSegment
import ir.zirnevis.app.engine.whisper.NativeToken
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlin.math.max
import kotlin.math.min

/**
 * Safely decodes raw Whisper BPE UTF-8 token byte arrays (which may split multi-byte Persian
 * characters across adjacent tokens) into complete Persian & English TimedWords with smooth,
 * monotonic millisecond timestamps powered by Whisper DTW + token boundaries.
 */
object PersianTokenAligner {

    private data class TokenAnchor(
        val byteStart: Int,
        val byteEnd: Int,
        val t0Ms: Long,
        val t1Ms: Long,
        val tDtwMs: Long,
        val probability: Float
    )

    fun alignSegments(segments: List<NativeSegment>): List<TimedWord> {
        val result = mutableListOf<TimedWord>()
        for (segment in segments) {
            if (segment.noSpeechProb > 0.85f && segment.tokens.isEmpty()) continue
            val segmentWords = alignSingleSegment(segment)
            result.addAll(segmentWords)
        }
        return enforceMonotonicTimings(result)
    }

    internal fun alignSingleSegment(segment: NativeSegment): List<TimedWord> {
        val segStart = max(0L, segment.t0Ms)
        val segEnd = max(segStart + 80L, segment.t1Ms)

        // Assemble full raw UTF-8 bytes from tokens while recording each token's byte range & timing
        val rawStream = ByteArrayOutputStream()
        val anchors = mutableListOf<TokenAnchor>()

        for (tok in segment.tokens) {
            if (tok.bytes.isEmpty()) continue
            val startIdx = rawStream.size()
            rawStream.write(tok.bytes)
            val endIdx = rawStream.size()
            anchors.add(
                TokenAnchor(
                    byteStart = startIdx,
                    byteEnd = endIdx,
                    t0Ms = tok.t0Ms,
                    t1Ms = tok.t1Ms,
                    tDtwMs = tok.tDtwMs,
                    probability = tok.probability
                )
            )
        }

        val allBytes = rawStream.toByteArray()
        val decodedText = if (allBytes.isNotEmpty()) {
            String(allBytes, Charsets.UTF_8)
        } else {
            String(segment.textBytes, Charsets.UTF_8)
        }

        if (decodedText.isBlank()) return emptyList()

        // Walk characters and byte offsets simultaneously so each word maps back to its exact token anchors.
        // Note: ZWNJ (\u200C) is part of Persian words (e.g. می‌خوام), NOT a word separator.
        data class RawWordSpan(
            val text: String,
            val byteStart: Int,
            val byteEnd: Int
        )

        val wordSpans = mutableListOf<RawWordSpan>()
        val currentWord = StringBuilder()
        var currentByteStart = -1
        var byteCursor = 0

        for (ch in decodedText) {
            val chBytes = ch.toString().toByteArray(Charsets.UTF_8).size
            val isWordBreak = ch.isWhitespace() && ch != '\u200C'
            if (isWordBreak) {
                if (currentWord.isNotEmpty()) {
                    wordSpans.add(RawWordSpan(currentWord.toString(), currentByteStart, byteCursor))
                    currentWord.clear()
                    currentByteStart = -1
                }
            } else {
                if (currentByteStart == -1) {
                    currentByteStart = byteCursor
                }
                currentWord.append(ch)
            }
            byteCursor += chBytes
        }
        if (currentWord.isNotEmpty()) {
            wordSpans.add(RawWordSpan(currentWord.toString(), currentByteStart, byteCursor))
        }

        if (wordSpans.isEmpty()) return emptyList()

        // Compute raw timing for each word from overlapping token anchors (preferring DTW when valid)
        val totalChars = wordSpans.sumOf { max(1, it.text.length) }.toFloat()
        val segDuration = (segEnd - segStart).toFloat()

        var runningCharPos = 0f
        val timed = mutableListOf<TimedWord>()

        for ((index, span) in wordSpans.withIndex()) {
            val cleaned = cleanWordText(span.text)
            val charWeight = max(1, span.text.length).toFloat()
            val fallbackStart = segStart + ((runningCharPos / totalChars) * segDuration).toLong()
            val fallbackEnd = segStart + (((runningCharPos + charWeight) / totalChars) * segDuration).toLong()
            runningCharPos += charWeight

            if (cleaned.isEmpty()) continue

            val overlapping = anchors.filter { it.byteEnd > span.byteStart && it.byteStart < span.byteEnd }

            val dtwPoints = overlapping
                .map { it.tDtwMs }
                .filter { it in (segStart - 300L)..(segEnd + 300L) && it >= 0L }

            val t0Candidates = overlapping
                .map { it.t0Ms }
                .filter { it in segStart..segEnd }
            val t1Candidates = overlapping
                .map { it.t1Ms }
                .filter { it in segStart..segEnd }

            val startMs: Long
            val endMs: Long

            when {
                dtwPoints.isNotEmpty() -> {
                    val firstDtw = dtwPoints.first().coerceIn(segStart, segEnd)
                    val lastDtw = dtwPoints.last().coerceIn(firstDtw, segEnd)
                    // Whisper DTW marks approximate emission time; pad end slightly to next word later
                    startMs = firstDtw
                    endMs = if (lastDtw > firstDtw + 40L) lastDtw else min(segEnd, firstDtw + max(120L, (fallbackEnd - fallbackStart)))
                }
                t0Candidates.isNotEmpty() && t1Candidates.isNotEmpty() -> {
                    startMs = t0Candidates.min()
                    endMs = max(startMs + 60L, t1Candidates.max())
                }
                else -> {
                    startMs = fallbackStart
                    endMs = max(startMs + 60L, fallbackEnd)
                }
            }

            val avgProb = if (overlapping.isNotEmpty()) {
                overlapping.map { it.probability }.average().toFloat().coerceIn(0f, 1f)
            } else {
                1f
            }

            timed.add(
                TimedWord(
                    id = UUID.randomUUID().toString(),
                    text = cleaned,
                    startMs = startMs,
                    endMs = endMs,
                    confidence = avgProb,
                    isFiller = PersianTextProcessor.isFillerWord(cleaned)
                )
            )
        }

        // Refine word timings inside segment:
        // 1. Detect clusters of consecutive words sharing collapsed/identical timestamps from Whisper token_timestamps
        //    and distribute time proportionally by character/syllable weight across the cluster.
        // 2. Smooth tiny inter-word gaps (<= 220ms) so Karaoke/Highlight/Pop-up transitions feel fluid.
        if (timed.size > 1) {
            var idx = 0
            while (idx < timed.size) {
                var clusterEnd = idx
                while (clusterEnd + 1 < timed.size &&
                    (timed[clusterEnd + 1].startMs - timed[idx].startMs) <= 35L
                ) {
                    clusterEnd++
                }
                if (clusterEnd > idx) {
                    val clusterStartMs = timed[idx].startMs.coerceIn(segStart, segEnd)
                    val nextAnchorMs = if (clusterEnd + 1 < timed.size) {
                        timed[clusterEnd + 1].startMs.coerceIn(clusterStartMs + 60L, segEnd)
                    } else {
                        segEnd
                    }
                    val clusterSpan = (nextAnchorMs - clusterStartMs).coerceAtLeast((clusterEnd - idx + 1) * 70L)
                    val totalWeight = (idx..clusterEnd).sumOf { max(2, timed[it].text.length) }.toDouble()
                    var cursorMs = clusterStartMs.toDouble()
                    for (k in idx..clusterEnd) {
                        val w = max(2, timed[k].text.length).toDouble()
                        val wDur = (w / totalWeight) * clusterSpan
                        val wStart = cursorMs.toLong()
                        val wEnd = max(wStart + 50L, (cursorMs + wDur).toLong())
                        timed[k] = timed[k].copy(startMs = wStart, endMs = wEnd)
                        cursorMs += wDur
                    }
                }
                idx = clusterEnd + 1
            }

            for (i in 0 until timed.lastIndex) {
                val curr = timed[i]
                val next = timed[i + 1]
                val clampedNextStart = max(curr.startMs + 50L, next.startMs)
                if (next.startMs < curr.startMs + 50L) {
                    timed[i + 1] = next.copy(
                        startMs = clampedNextStart,
                        endMs = max(clampedNextStart + 60L, next.endMs)
                    )
                }
                val updatedNext = timed[i + 1]
                val adjustedEnd = if (curr.endMs > updatedNext.startMs) {
                    updatedNext.startMs
                } else if (updatedNext.startMs - curr.endMs in 1L..220L) {
                    updatedNext.startMs
                } else {
                    curr.endMs
                }
                timed[i] = curr.copy(endMs = max(curr.startMs + 50L, adjustedEnd))
            }
        }

        return timed
    }

    private fun enforceMonotonicTimings(words: List<TimedWord>): List<TimedWord> {
        if (words.isEmpty()) return emptyList()
        val out = ArrayList<TimedWord>(words.size)
        var prevEnd = 0L
        for (word in words) {
            val start = max(prevEnd, word.startMs)
            val end = max(start + 50L, word.endMs)
            out.add(word.copy(startMs = start, endMs = end))
            prevEnd = end
        }
        return out
    }

    private fun cleanWordText(raw: String): String {
        val normalized = PersianTextProcessor.normalizePersianCharacters(raw).trim()
        // Drop Whisper bracketed sound artifacts like [موسیقی] or (خنده) if desired, keeping real words
        if ((normalized.startsWith("[") && normalized.endsWith("]")) ||
            (normalized.startsWith("(") && normalized.endsWith(")"))
        ) {
            return ""
        }
        return normalized
    }
}
