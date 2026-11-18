package com.north0n.ankender.model

import kotlinx.coroutines.flow.Flow

data class LanguagePair(val source: String, val target: String)

data class Deck(val id: String, val title: String, val languages: LanguagePair)

data class CardSide(val text: String, val example: String)

data class CardDraft(val front: CardSide, val back: CardSide)

interface CardGenerator {
    suspend fun generate(phrase: String, languages: LanguagePair): CardDraft?
}

interface CardRepository {
    fun observeCards(deckId: String): Flow<Set<CardDraft>>
    suspend fun save(deckId: String, card: CardDraft)
}
