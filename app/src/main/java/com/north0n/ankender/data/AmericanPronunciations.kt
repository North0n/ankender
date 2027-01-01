package com.north0n.ankender.data

import com.north0n.ankender.model.CardDraft
import com.north0n.ankender.model.MissingPronunciation
import com.north0n.ankender.model.englishTerms
import com.north0n.ankender.model.normalizeIpa
import java.io.InputStream
import java.util.zip.GZIPInputStream

/** Sorted CMUdict rows. Load once, on a worker thread, without allocating a map per word. */
class AmericanPronunciations(open: () -> InputStream) {
    private val rows by lazy { GZIPInputStream(open()).bufferedReader().use { it.readLines() } }

    private fun readings(word: String): List<String> {
        val index = rows.binarySearch { it.substringBefore('\t').compareTo(word) }
        return if (index < 0) emptyList() else rows[index].substringAfter('\t').split('\t')
    }

    // Use the model's context for heteronyms and whole phrases. Keep dictionary
    // spellings consistent when the model uses alternative IPA conventions.
    private fun lookup(term: String, suggested: String?): String? {
        val key = term.lowercase().replace('’', '\'')
        val options = readings(key)
        if (options.isNotEmpty()) {
            if (suggested != null && options.size > 1) {
                // A mismatch can be a valid variant of a different sense from
                // the first entry (e.g. the verb "present" vs. the noun).
                val sound = comparable(suggested)
                return options.firstOrNull { comparable(it) == sound } ?: suggested
            }
            return options.first()
        }
        if (suggested != null) return suggested
        val words = key.split(' ', '-').filter(String::isNotBlank)
        if (words.size < 2) return null
        return words.map { readings(it).firstOrNull() ?: return null }.joinToString(" ")
    }

    private fun comparable(ipa: String) =
        ipa.removePrefix("ˈ").replace("ː", "").replace(".", "").replace('ɹ', 'r')

    fun generated(draft: CardDraft): CardDraft {
        val resolved = buildMap {
            for (term in draft.englishTerms()) {
                lookup(term, draft.pronunciations[term])?.let { put(term, it) }
            }
        }
        return draft.copy(pronunciations = resolved)
    }

    // A term may have been edited, or restored from a draft saved before IPA support.
    fun forSave(draft: CardDraft): CardDraft {
        val resolved = draft.englishTerms().associateWith { term ->
            val edited = draft.pronunciations[term]
            val ipa = if (edited.isNullOrBlank()) {
                lookup(term, null)
            } else {
                // Some dictionary interjections like "shh" have no vowel.
                normalizeIpa(edited) ?: edited.takeIf { it == lookup(term, null) }
            }
            ipa ?: throw MissingPronunciation(term)
        }
        return draft.copy(pronunciations = resolved)
    }
}
