package com.north0n.ankender.data

import com.north0n.ankender.model.CardDraft
import com.north0n.ankender.model.englishTerms

// Anki fields contain HTML. Escape text nodes without turning apostrophes into
// entities in AnkiDroid's plain editor. Only the answer template adds styling.
private fun String.asFieldText(): String =
    replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

internal fun CardDraft.englishField(): String =
    englishTerms().joinToString(", ") { it.asFieldText() }

internal fun CardDraft.pronunciationField(): String =
    englishTerms().joinToString("<br>") { term ->
        "$term [${pronunciations.getValue(term)}]".asFieldText()
    }

// The linked legacy note with a separate Synonyms field also has six fields.
// Use names from the provider so that a stale IPA entry never counts as a word.
internal enum class VocabularyLayout(val fields: List<String>) {
    VOCABULARY(listOf("Expression", "Synonyms", "Translation")),
    LINKED(VOCABULARY.fields + listOf("UsageSituation", "UsagePrompt", "UsageAnswer")),
    COMBINED(listOf("Expression", "Translation", "UsageSituation", "UsagePrompt", "UsageAnswer")),
    WITH_IPA(COMBINED.fields + "Pronunciations"),
    ;

    val translationIndex = fields.indexOf("Translation")
    val promptIndex = fields.indexOf("UsagePrompt")
    val combinedEnglish = "Synonyms" !in fields

    fun matchesExpression(stored: String, expected: String): Boolean {
        if (stored == expected) return true
        if (!combinedEnglish) return false
        // A user can move the original expression anywhere in the plain list.
        return Regex("""(?:^|[,;])\s*${Regex.escape(expected)}\s*(?:[,;]|$)""").containsMatchIn(stored)
    }
}
