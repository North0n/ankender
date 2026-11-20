package com.north0n.ankender.model

import java.util.Locale

data class ReadingInput(val sentence: String?, val terms: List<String>)

private val blankLine = Regex("\\n[\\t\\p{Zs}]*\\n")

internal fun parseReadingInput(text: String): ReadingInput? {
    val normalized = text.replace("\r\n", "\n").replace('\r', '\n').trim()
    if (normalized.isEmpty()) return null
    if ('\n' !in normalized) return ReadingInput(sentence = null, terms = listOf(normalized))

    val separator = blankLine.find(normalized) ?: return ReadingInput(normalized, emptyList())
    val sentence = normalized.substring(0, separator.range.first).trimEnd()
    val terms = normalized.substring(separator.range.last + 1)
        .lines()
        .map(String::trim)
        .filter(String::isNotEmpty)
        .distinctBy { it.lowercase(Locale.ROOT) }
    return ReadingInput(sentence, terms)
}
