package com.north0n.ankender.model

data class ReadingCard(
    val term: String,
    val draft: CardDraft? = null,
    val usageEnabled: Boolean = draft?.exercise != null,
    val saveResult: SaveResult? = null,
)

data class ReadingDraft(
    val input: String = "",
    val source: ReadingInput? = null,
    val translation: String? = null,
    val entries: List<ReadingCard> = emptyList(),
    val showingResults: Boolean = false,
)

interface ReadingDraftStore {
    fun load(): ReadingDraft
    fun save(draft: ReadingDraft)
}
