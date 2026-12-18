package ir.zirnevis.app.data.repository

import android.content.Context
import ir.zirnevis.app.domain.model.CustomReplacementRule
import ir.zirnevis.app.domain.model.TimedWord
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class CustomVocabularyData(
    val terms: List<String> = emptyList(),
    val replacements: List<CustomReplacementRule> = emptyList()
)

/**
 * Stores the creator's custom page vocabulary (brand names, handles, technical terms)
 * and custom auto-replace rules ("wrong -> right") locally, feeding Whisper's initial_prompt
 * and post-processing automatically for dramatically higher domain accuracy.
 */
class CustomVocabularyStore(context: Context) {

    private val prefs = context.getSharedPreferences("zirnevis_vocab", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _vocabulary = MutableStateFlow(load())
    val vocabulary: StateFlow<CustomVocabularyData> = _vocabulary.asStateFlow()

    fun addTerm(rawTerm: String) {
        val term = rawTerm.trim()
        if (term.isEmpty()) return
        val cur = _vocabulary.value
        if (term in cur.terms) return
        save(cur.copy(terms = cur.terms + term))
    }

    fun removeTerm(term: String) {
        val cur = _vocabulary.value
        save(cur.copy(terms = cur.terms.filterNot { it == term }))
    }

    fun addReplacement(wrong: String, correct: String) {
        val w = wrong.trim()
        val c = correct.trim()
        if (w.isEmpty() || c.isEmpty()) return
        val cur = _vocabulary.value
        val filtered = cur.replacements.filterNot { it.wrong.equals(w, ignoreCase = true) }
        save(cur.copy(replacements = filtered + CustomReplacementRule(w, c)))
    }

    fun removeReplacement(wrong: String) {
        val cur = _vocabulary.value
        save(cur.copy(replacements = cur.replacements.filterNot { it.wrong == wrong }))
    }

    /**
     * Builds a concise conditioning initial_prompt for Whisper using the creator's saved terms.
     */
    fun buildWhisperInitialPrompt(): String? {
        val terms = _vocabulary.value.terms.take(28)
        if (terms.isEmpty()) return null
        return terms.joinToString("، ")
    }

    /**
     * Applies saved auto-replacement pairs onto recognized words.
     */
    fun applyReplacements(words: List<TimedWord>): List<TimedWord> {
        val rules = _vocabulary.value.replacements
        if (rules.isEmpty()) return words
        return words.map { w ->
            var text = w.text
            for (rule in rules) {
                if (text.contains(rule.wrong, ignoreCase = true)) {
                    text = text.replace(rule.wrong, rule.correct, ignoreCase = true)
                }
            }
            if (text != w.text) w.copy(text = text) else w
        }
    }

    private fun load(): CustomVocabularyData {
        val raw = prefs.getString(KEY_DATA, null) ?: return CustomVocabularyData()
        return try {
            json.decodeFromString(raw)
        } catch (_: Exception) {
            CustomVocabularyData()
        }
    }

    private fun save(data: CustomVocabularyData) {
        _vocabulary.value = data
        prefs.edit().putString(KEY_DATA, json.encodeToString(data)).apply()
    }

    companion object {
        private const val KEY_DATA = "vocab_json"
    }
}
