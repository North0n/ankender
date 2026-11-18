package com.north0n.ankender.data

import com.north0n.ankender.model.CardDraft
import com.north0n.ankender.model.CardRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

class MemoryCardRepository : CardRepository {
    private val cardsByDeck = MutableStateFlow<Map<String, Set<CardDraft>>>(emptyMap())

    override fun observeCards(deckId: String): Flow<Set<CardDraft>> =
        cardsByDeck.map { it[deckId].orEmpty() }

    override suspend fun save(deckId: String, card: CardDraft) {
        cardsByDeck.update { cards ->
            cards + (deckId to (cards[deckId].orEmpty() + card))
        }
    }
}
