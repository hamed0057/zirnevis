package ir.zirnevis.app.domain.text

import ir.zirnevis.app.domain.model.SubtitleCue
import ir.zirnevis.app.domain.model.TimedWord
import java.util.UUID

/**
 * Standards-compliant SRT & WebVTT (.vtt) subtitle importer.
 * Parses ready-made subtitle files and synthesizes smooth proportional word-level timings inside
 * every cue so all 18 animated Reels styles (Karaoke, Highlight, Pop-Up, Hormozi, etc.) work cleanly!
 */
object SrtParser {

    private val TIME_LINE_REGEX = Regex(
        """^\s*(\d{1,2}:)?(\d{1,2}):(\d{1,2})[,.](\d{1,3})\s*-->\s*(\d{1,2}:)?(\d{1,2}):(\d{1,2})[,.](\d{1,3}).*$"""
    )
    private val HTML_TAG_REGEX = Regex("""<[^>]+>""")
    private val ASS_TAG_REGEX = Regex("""\{\\[^}]+\}""")

    fun parse(rawContent: String): List<SubtitleCue> {
        val cleaned = rawContent
            .removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace("\r", "\n")

        val lines = cleaned.split("\n")
        val cues = mutableListOf<SubtitleCue>()
        var idx = 0

        while (idx < lines.size) {
            val line = lines[idx].trim()
            val match = TIME_LINE_REGEX.matchEntire(line)
            if (match == null) {
                idx++
                continue
            }

            val startMs = parseTimestampMs(
                hoursGroup = match.groupValues[1],
                minutesGroup = match.groupValues[2],
                secondsGroup = match.groupValues[3],
                millisGroup = match.groupValues[4]
            )
            val endMs = parseTimestampMs(
                hoursGroup = match.groupValues[5],
                minutesGroup = match.groupValues[6],
                secondsGroup = match.groupValues[7],
                millisGroup = match.groupValues[8]
            ).coerceAtLeast(startMs + 200L)

            idx++
            val textLines = mutableListOf<String>()
            while (idx < lines.size && lines[idx].isNotBlank()) {
                val stripped = lines[idx]
                    .replace(HTML_TAG_REGEX, "")
                    .replace(ASS_TAG_REGEX, "")
                    .trim()
                if (stripped.isNotEmpty()) {
                    textLines.add(PersianTextProcessor.normalizePersianCharacters(stripped))
                }
                idx++
            }

            if (textLines.isEmpty()) continue

            // If a cue has 2 lines where one is Persian and the other is Latin/English, treat 2nd line as bilingual!
            val mainLine: String
            val secondaryLine: String?
            if (textLines.size == 2 && isMostlyPersian(textLines[0]) && isMostlyLatin(textLines[1])) {
                mainLine = textLines[0]
                secondaryLine = textLines[1]
            } else {
                mainLine = textLines.joinToString(" ")
                secondaryLine = null
            }

            val tokens = mainLine.split(Regex("\\s+")).filter { it.isNotBlank() }
            if (tokens.isEmpty()) continue

            val weights = tokens.map { it.length.coerceAtLeast(2).toDouble() }
            val totalWeight = weights.sum().coerceAtLeast(1.0)
            val spanMs = (endMs - startMs).toDouble()

            var acc = 0.0
            var prevEnd = startMs
            val words = tokens.mapIndexed { wIdx, token ->
                val wStart = if (wIdx == 0) startMs else prevEnd
                acc += weights[wIdx]
                val targetEnd = if (wIdx == tokens.lastIndex) {
                    endMs
                } else {
                    (startMs + (acc / totalWeight) * spanMs).toLong()
                }
                val wEnd = targetEnd.coerceAtLeast(wStart + 50L)
                prevEnd = wEnd
                TimedWord(
                    id = UUID.randomUUID().toString(),
                    text = token,
                    startMs = wStart,
                    endMs = wEnd
                )
            }

            cues.add(
                SubtitleCue(
                    id = UUID.randomUUID().toString(),
                    words = words,
                    startMs = words.first().startMs,
                    endMs = words.last().endMs,
                    secondaryText = secondaryLine
                )
            )
        }

        return cues.sortedBy { it.startMs }
    }

    private fun parseTimestampMs(
        hoursGroup: String,
        minutesGroup: String,
        secondsGroup: String,
        millisGroup: String
    ): Long {
        val hours = hoursGroup.removeSuffix(":").toLongOrNull() ?: 0L
        val minutes = minutesGroup.toLongOrNull() ?: 0L
        val seconds = secondsGroup.toLongOrNull() ?: 0L
        val millis = millisGroup.padEnd(3, '0').take(3).toLongOrNull() ?: 0L
        return hours * 3_600_000L + minutes * 60_000L + seconds * 1_000L + millis
    }

    private fun isMostlyPersian(text: String): Boolean {
        val persianCount = text.count { it in '\u0600'..'\u06FF' }
        return persianCount >= 2
    }

    private fun isMostlyLatin(text: String): Boolean {
        val latinCount = text.count { it in 'A'..'Z' || it in 'a'..'z' }
        val persianCount = text.count { it in '\u0600'..'\u06FF' }
        return latinCount >= 3 && persianCount == 0
    }
}
