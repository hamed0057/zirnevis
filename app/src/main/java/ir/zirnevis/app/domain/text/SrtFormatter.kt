package ir.zirnevis.app.domain.text

import ir.zirnevis.app.domain.model.SubtitleCue
import java.util.Locale

/**
 * Generates standards-compliant UTF-8 SRT, WebVTT (.vtt), and full plain-text transcripts
 * compatible with CapCut, InShot, Premiere Pro, DaVinci Resolve, YouTube, and VLC.
 */
object SrtFormatter {

    fun toSrt(cues: List<SubtitleCue>): String {
        val sb = StringBuilder()
        cues.forEachIndexed { index, cue ->
            val text = cue.fullText
            if (text.isBlank()) return@forEachIndexed
            sb.append(index + 1).append('\n')
            sb.append(formatSrtTimestamp(cue.startMs))
                .append(" --> ")
                .append(formatSrtTimestamp(cue.endMs.coerceAtLeast(cue.startMs + 100L)))
                .append('\n')
            sb.append(text)
            if (!cue.secondaryText.isNullOrBlank()) {
                sb.append('\n').append(cue.secondaryText.trim())
            }
            sb.append("\n\n")
        }
        return sb.toString()
    }

    fun toWebVtt(cues: List<SubtitleCue>): String {
        val sb = StringBuilder("WEBVTT\n\n")
        cues.forEach { cue ->
            val text = cue.fullText
            if (text.isBlank()) return@forEach
            sb.append(formatVttTimestamp(cue.startMs))
                .append(" --> ")
                .append(formatVttTimestamp(cue.endMs.coerceAtLeast(cue.startMs + 100L)))
                .append('\n')
            sb.append(text)
            if (!cue.secondaryText.isNullOrBlank()) {
                sb.append('\n').append(cue.secondaryText.trim())
            }
            sb.append("\n\n")
        }
        return sb.toString()
    }

    fun toFullPlainText(cues: List<SubtitleCue>): String {
        return cues.map { it.fullText }
            .filter { it.isNotBlank() }
            .joinToString("\n")
    }

    fun formatSrtTimestamp(timeMs: Long): String {
        val safe = timeMs.coerceAtLeast(0L)
        val hours = safe / 3_600_000L
        val minutes = (safe % 3_600_000L) / 60_000L
        val seconds = (safe % 60_000L) / 1_000L
        val millis = safe % 1_000L
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", hours, minutes, seconds, millis)
    }

    fun formatVttTimestamp(timeMs: Long): String {
        val safe = timeMs.coerceAtLeast(0L)
        val hours = safe / 3_600_000L
        val minutes = (safe % 3_600_000L) / 60_000L
        val seconds = (safe % 60_000L) / 1_000L
        val millis = safe % 1_000L
        return String.format(Locale.US, "%02d:%02d:%02d.%03d", hours, minutes, seconds, millis)
    }

    fun formatCompactTime(timeMs: Long): String {
        val safe = timeMs.coerceAtLeast(0L)
        val minutes = (safe / 60_000L)
        val seconds = (safe % 60_000L) / 1_000L
        val tenths = (safe % 1_000L) / 100L
        return String.format(Locale.US, "%02d:%02d.%d", minutes, seconds, tenths)
    }
}
