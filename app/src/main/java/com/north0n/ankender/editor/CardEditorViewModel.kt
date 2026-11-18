package com.north0n.ankender.editor

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.north0n.ankender.model.CardDraft
import com.north0n.ankender.model.CardGenerator
import com.north0n.ankender.model.CardRepository
import com.north0n.ankender.model.Deck
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

enum class EditorError { NoExample, GenerationFailed, SaveFailed }

data class EditorState(
    val requestedPhrase: String? = null,
    val draft: CardDraft? = null,
    val showTranslation: Boolean = false,
    val generating: Boolean = false,
    val saving: Boolean = false,
    val error: EditorError? = null,
    val cards: Set<CardDraft> = emptySet(),
) {
    val saved: Boolean get() = draft != null && draft in cards
    val busy: Boolean get() = generating || saving
}

class CardEditorViewModel(
    private val generator: CardGenerator,
    private val repository: CardRepository,
    val deck: Deck,
    val samplePhrases: List<String>,
) : ViewModel() {
    val input = TextFieldState()

    var uiState by mutableStateOf(EditorState())
        private set

    init {
        viewModelScope.launch {
            repository.observeCards(deck.id).collect { cards ->
                uiState = uiState.copy(cards = cards)
            }
        }
        viewModelScope.launch {
            snapshotFlow { input.text.toString() }.collect { phrase ->
                val editor = uiState
                if (editor.requestedPhrase != null && phrase != editor.requestedPhrase) {
                    uiState = EditorState(cards = editor.cards)
                }
            }
        }
    }

    fun chooseSample(phrase: String) {
        if (!uiState.busy) input.setTextAndPlaceCursorAtEnd(phrase)
    }

    fun generate() {
        val phrase = input.text.toString()
        val editor = uiState
        if (phrase.isBlank() || editor.busy || (phrase == editor.requestedPhrase && editor.draft != null)) {
            return
        }

        uiState = EditorState(requestedPhrase = phrase, generating = true, cards = editor.cards)
        viewModelScope.launch {
            try {
                val draft = generator.generate(phrase, deck.languages)
                if (uiState.requestedPhrase == phrase) {
                    uiState = uiState.copy(
                        draft = draft,
                        generating = false,
                        error = if (draft == null) EditorError.NoExample else null,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (uiState.requestedPhrase == phrase) {
                    uiState = uiState.copy(generating = false, error = EditorError.GenerationFailed)
                }
            }
        }
    }

    fun flip() {
        uiState = uiState.copy(showTranslation = !uiState.showTranslation)
    }

    fun save() {
        val editor = uiState
        val draft = editor.draft ?: return
        if (editor.saving || editor.saved || editor.requestedPhrase != input.text.toString()) return

        uiState = editor.copy(saving = true, error = null)
        viewModelScope.launch {
            try {
                repository.save(deck.id, draft)
                if (uiState.draft == draft) {
                    uiState = uiState.copy(saving = false)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (uiState.draft == draft) {
                    uiState = uiState.copy(saving = false, error = EditorError.SaveFailed)
                }
            }
        }
    }
}
