package ir.zirnevis.app.engine.tinyasr

import android.util.Log
import ir.zirnevis.app.domain.model.TimedWord
import ir.zirnevis.app.domain.text.PersianTextProcessor
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToLong

interface NativeTinyAsrCallback {
    fun onWordsJson(jsonBytes: ByteArray, positionSec: Float)
    fun onProgress(fraction: Float)
}

@Serializable
internal data class RawTinyAsrWord(
    val text: String = "",
    val start: Double = 0.0,
    val end: Double = 0.0,
    val join: Boolean = false
)

object TinyAsrWordParser {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Parses a TinyASR JSON word array chunk (`[{"text":"مایکروسافت","start":0.16,"end":0.48}, ...]`)
     * into clean, normalized Persian/English [TimedWord] entries, handling `join=true` tokens
     * and ignoring blank paragraph-break tokens (`"\n"`).
     */
    fun parseWordsChunk(jsonText: String): List<TimedWord> {
        if (jsonText.isBlank()) return emptyList()
        val rawWords = try {
            json.decodeFromString<List<RawTinyAsrWord>>(jsonText)
        } catch (_: Exception) {
            return emptyList()
        }
        val out = ArrayList<TimedWord>(rawWords.size)
        for (raw in rawWords) {
            val cleaned = PersianTextProcessor.normalizePersianCharacters(raw.text).trim()
            if (cleaned.isEmpty()) continue

            val startMs = (raw.start * 1000.0).roundToLong().coerceAtLeast(0L)
            val endMs = max(startMs + 60L, (raw.end * 1000.0).roundToLong())

            if (raw.join && out.isNotEmpty()) {
                val prev = out.last()
                out[out.lastIndex] = prev.copy(
                    text = prev.text + cleaned,
                    endMs = max(prev.endMs, endMs)
                )
            } else {
                out.add(
                    TimedWord(
                        id = UUID.randomUUID().toString(),
                        text = cleaned,
                        startMs = startMs,
                        endMs = endMs,
                        confidence = 1.0f,
                        isFiller = PersianTextProcessor.isFillerWord(cleaned)
                    )
                )
            }
        }
        return out
    }

    /**
     * Enforces strictly monotonic non-overlapping word bounds and bridges tiny inter-word
     * micro-gaps (<= 160ms) so Karaoke / Highlight / Pop-up animations glide fluidly without blinking.
     */
    fun finalizeMonotonicWords(words: List<TimedWord>): List<TimedWord> {
        if (words.isEmpty()) return emptyList()
        val sorted = ArrayList<TimedWord>(words.size)
        var prevEnd = 0L
        for (w in words) {
            val s = max(prevEnd, w.startMs)
            val e = max(s + 55L, w.endMs)
            sorted.add(w.copy(startMs = s, endMs = e))
            prevEnd = e
        }
        // Smooth tiny intra-phrase micro-gaps (<= 140ms) without stretching across sentence breaks
        for (i in 0 until sorted.lastIndex) {
            val curr = sorted[i]
            val next = sorted[i + 1]
            val endsSentence = curr.text.lastOrNull() in setOf('.', '؟', '?', '!', '؛')
            val gap = next.startMs - curr.endMs
            if (!endsSentence && gap in 1L..140L) {
                sorted[i] = curr.copy(endMs = next.startMs)
            }
        }
        return sorted
    }
}

object TinyAsrNative {
    private const val TAG = "TinyAsrNative"

    @Volatile
    private var libraryLoaded = false

    fun ensureLoaded() {
        if (!libraryLoaded) {
            synchronized(this) {
                if (!libraryLoaded) {
                    System.loadLibrary("zirnevis_tinyasr")
                    libraryLoaded = true
                    Log.i(TAG, "Loaded native libzirnevis_tinyasr.so (TinyASR API v${nativeGetVersion()})")
                }
            }
        }
    }

    external fun nativeRequestCancel()
    external fun nativeResetCancel()
    external fun nativeGetVersion(): Int
    external fun nativeInitModel(asrPath: String, vadPath: String): Long
    external fun nativeFreeModel(modelPtr: Long)
    external fun nativeTranscribeFile(
        modelPtr: Long,
        audioSamples: FloatArray,
        language: String,
        beamWidth: Int,
        contextTerms: String?,
        callback: NativeTinyAsrCallback
    ): Boolean
}
