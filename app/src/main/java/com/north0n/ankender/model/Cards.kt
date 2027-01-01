package com.north0n.ankender.model

internal const val MAX_SYNONYMS = 2
private val vocabularyWhitespace = Regex("[\\s\\p{Zs}]+")

internal fun vocabularyLine(text: String): String = text.replace(vocabularyWhitespace, " ").trim()

internal fun formatVocabularyTranslation(translation: String): String =
    vocabularyLine(translation).replace(" / ", ", ")

private const val IPA_VOWELS = "iɪɛæɑɔʊuʌəɚɝ"
private val ipaSounds = Regex("(?:a[ɪʊ]|oʊ|eɪ|[${IPA_VOWELS}pbtdkɡfvθðszʃʒhmnŋlɫɹrwjɾʔːˈˌ. ])+")

internal fun normalizeIpa(value: String): String? {
    val ipa = vocabularyLine(value)
        .removeSurrounding("[", "]")
        .removeSurrounding("/")
        .trim()
        .replace(':', 'ː')
        .replace('g', 'ɡ')
    return ipa.takeIf { it != "null" && it.matches(ipaSounds) && it.any { symbol -> symbol in IPA_VOWELS } }
}

data class LanguagePair(val source: String, val target: String)

data class Deck(val id: Long, val title: String)

data class UsageExercise(val situation: String, val sentence: String, val answer: String) {
    fun answerRange(): IntRange? {
        val phrase = answer.trim()
        if (phrase.isEmpty()) return null
        val wordCharacter = "[\\p{L}\\p{M}\\p{N}]"
        val pattern = Regex("(?<!$wordCharacter)${Regex.escape(phrase)}(?!$wordCharacter)", RegexOption.IGNORE_CASE)
        return pattern.findAll(sentence).singleOrNull()?.range
    }
}

data class CardDraft(
    val expression: String,
    val translation: String,
    val synonyms: List<String>,
    val exercise: UsageExercise? = null,
    val pronunciations: Map<String, String> = emptyMap(),
)

internal fun CardDraft.englishTerms(): List<String> =
    (listOf(expression) + synonyms)
        .map(::vocabularyLine)
        .filter(String::isNotBlank)
        .distinctBy { it.lowercase() }
        .take(1 + MAX_SYNONYMS)

class MissingPronunciation(val term: String) : Exception()

sealed interface ModelPreparation {
    data object Checking : ModelPreparation
    data object WaitingForDownload : ModelPreparation
    data class Downloading(val downloaded: Long, val total: Long?) : ModelPreparation
}

enum class GenerationFailure {
    Unavailable,
    DownloadFailed,
    Busy,
    NotForeground,
    MalformedOutput,
    Other,
}

class CardGenerationException(val failure: GenerationFailure, cause: Throwable? = null) :
    Exception(cause)

interface CardGenerator {
    suspend fun prepare(report: (ModelPreparation) -> Unit)
    suspend fun translateSentence(sentence: String, languages: LanguagePair): String
    suspend fun generate(sentence: String?, expression: String, languages: LanguagePair): CardDraft
}

sealed interface DeckAccess {
    data object Loading : DeckAccess
    data object AppMissing : DeckAccess
    data object PermissionRequired : DeckAccess
    data object Unavailable : DeckAccess
    data class Ready(val decks: List<Deck>) : DeckAccess
}

enum class SaveResult { Added, AlreadySaved, Duplicate }

interface CardRepository {
    suspend fun decks(): DeckAccess
    suspend fun save(languages: LanguagePair, card: CardDraft): SaveResult
}
