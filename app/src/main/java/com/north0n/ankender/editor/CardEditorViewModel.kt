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
import com.north0n.ankender.model.CardGenerationException
import com.north0n.ankender.model.CardGenerator
import com.north0n.ankender.model.CardRepository
import com.north0n.ankender.model.DeckAccess
import com.north0n.ankender.model.GenerationFailure
import com.north0n.ankender.model.LanguagePair
import com.north0n.ankender.model.MissingPronunciation
import com.north0n.ankender.model.ModelPreparation
import com.north0n.ankender.model.ReadingCard
import com.north0n.ankender.model.ReadingDraft
import com.north0n.ankender.model.ReadingDraftStore
import com.north0n.ankender.model.ReadingInput
import com.north0n.ankender.model.SaveResult
import com.north0n.ankender.model.UsageExercise
import com.north0n.ankender.model.parseReadingInput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

enum class EditorError {
    EmptyInput,
    NoCard,
    GenerationFailed,
    ModelUnavailable,
    DownloadFailed,
    Busy,
    NotForeground,
    AppMissing,
    PermissionRequired,
    DeckUnavailable,
    NoDeck,
    NoCards,
    InputChanged,
    MissingIpa,
    SaveFailed,
}

enum class GenerationPhase {
    Idle,
    WaitingForForeground,
    PreparingModel,
    Generating,
    Complete,
    Cancelled,
}

enum class DraftStatus {
    Pending,
    Generating,
    Ready,
    Failed,
    Saving,
    Added,
    AlreadySaved,
}

/** A UI row. The card owns per-note save results; the status is the row aggregate. */
data class DraftEntry(
    val card: ReadingCard,
    val status: DraftStatus = DraftStatus.Pending,
    val error: EditorError? = null,
    val generationFailure: GenerationFailure? = null,
) {
    val exerciseIncomplete: Boolean
        get() = card.draft != null && card.usageEnabled && !isExerciseComplete(card.draft.exercise)
}

data class EditorState(
    val deckAccess: DeckAccess = DeckAccess.Loading,
    val entries: List<DraftEntry> = emptyList(),
    val translation: String? = null,
    val showingResults: Boolean = false,
    val editingIndex: Int? = null,
    val source: ReadingInput? = null,
    val modelPreparation: ModelPreparation? = null,
    val generationPhase: GenerationPhase = GenerationPhase.Idle,
    /** -1 denotes the implicit whole-sentence translation step. */
    val generationIndex: Int = -1,
    val generationTotal: Int = 0,
    val generationFailure: GenerationFailure? = null,
    val error: EditorError? = null,
    val saving: Boolean = false,
) {
    val generating: Boolean
        get() = generationPhase == GenerationPhase.WaitingForForeground ||
            generationPhase == GenerationPhase.PreparingModel ||
            generationPhase == GenerationPhase.Generating

    val busy: Boolean get() = generating || saving
}

class CardEditorViewModel(
    private val generator: CardGenerator,
    private val repository: CardRepository,
    val languages: LanguagePair,
    private val draftStore: ReadingDraftStore,
) : ViewModel() {
    val input = TextFieldState()

    var uiState by mutableStateOf(EditorState())
        private set

    private val foreground = MutableStateFlow(false)
    private var deckJob: Job? = null
    private var generationJob: Job? = null
    private var generationRun = 0L
    private var session: BatchSession? = null
    private var userCancelled = false
    private var phaseBeforeForegroundPause: GenerationPhase? = null

    private class BatchSession(val source: ReadingInput) {
        var prepared: Boolean = false
    }

    init {
        val restored = runCatching { draftStore.load() }.getOrElse { ReadingDraft() }
        if (restored.input.isNotEmpty()) {
            input.setTextAndPlaceCursorAtEnd(restored.input)
        }
        uiState = EditorState(
            entries = restored.entries.map(::restoredEntry),
            translation = restored.translation,
            showingResults = restored.showingResults && restored.source != null,
            source = restored.source,
            generationTotal = if (restored.source != null) restored.entries.size else 0,
        )
        refreshDecks()
        viewModelScope.launch {
            snapshotFlow { input.text.toString() }.collect { value ->
                val state = uiState
                if (!state.busy && state.source != null && safeParse(value) != state.source) {
                    uiState = state.copy(error = null, showingResults = false, editingIndex = null)
                }
                // Persist the current text as well as the last successful parsed draft. This
                // makes an interrupted edit recoverable without treating it as generated input.
                persistDraft(value, uiState)
            }
        }
    }

    fun refreshDecks() {
        if (deckJob?.isActive == true) return
        deckJob = viewModelScope.launch {
            uiState = uiState.copy(deckAccess = DeckAccess.Loading)
            val access = try {
                repository.decks()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                DeckAccess.Unavailable
            }
            val state = uiState
            val error = when (state.error) {
                EditorError.AppMissing, EditorError.PermissionRequired, EditorError.DeckUnavailable ->
                    if (access is DeckAccess.Ready) null else state.error
                else -> state.error
            }
            uiState = state.copy(deckAccess = access, error = error)
        }
    }

    fun setForeground(active: Boolean) {
        if (foreground.value == active) return
        foreground.value = active
        val state = uiState
        if (!active && state.generating && state.generationPhase != GenerationPhase.WaitingForForeground) {
            phaseBeforeForegroundPause = state.generationPhase
            uiState = state.copy(generationPhase = GenerationPhase.WaitingForForeground)
        } else if (active && state.generationPhase == GenerationPhase.WaitingForForeground) {
            phaseBeforeForegroundPause?.let { phase ->
                uiState = state.copy(generationPhase = phase)
            }
            phaseBeforeForegroundPause = null
        } else if (active) {
            phaseBeforeForegroundPause = null
        }
    }

    fun generate() {
        val state = uiState
        if (state.busy) return

        val rawInput = input.text.toString()
        val parsed = safeParse(rawInput)
        if (parsed == null) {
            uiState = state.copy(
                entries = emptyList(),
                source = null,
                translation = null,
                showingResults = false,
                editingIndex = null,
                generationPhase = GenerationPhase.Idle,
                generationIndex = -1,
                generationTotal = 0,
                error = EditorError.EmptyInput,
            )
            session = null
            persistDraft(rawInput, uiState)
            return
        }

        val sameInput = state.source == parsed
        val entries = if (sameInput) {
            // Keep row order, duplicate occurrences, edits, removals and per-note save results.
            // Only rows which have no draft are eligible for a generation retry.
            state.entries.map { entry ->
                if (entry.card.draft == null && entry.status == DraftStatus.Failed) {
                    entry.copy(status = DraftStatus.Pending, error = null, generationFailure = null)
                } else {
                    entry
                }
            }
        } else {
            parsed.terms.map { term -> DraftEntry(card = ReadingCard(term = term)) }
        }

        // A completed unchanged draft is already the requested result. Returning directly is
        // important after showInput(): it keeps edits/removals and avoids another Nano check.
        val translationReady = parsed.sentence == null || state.translation != null
        if (sameInput && translationReady && entries.all { it.card.draft != null }) {
            uiState = state.copy(
                source = parsed,
                entries = entries,
                showingResults = true,
                editingIndex = null,
                generationPhase = GenerationPhase.Complete,
                generationIndex = -1,
                generationTotal = entries.size,
                error = null,
            )
            persistDraft(rawInput, uiState)
            return
        }

        session = BatchSession(parsed)
        userCancelled = false
        uiState = state.copy(
            source = parsed,
            entries = entries,
            translation = if (sameInput) state.translation else null,
            showingResults = false,
            editingIndex = null,
            modelPreparation = null,
            generationPhase = if (foreground.value) {
                GenerationPhase.PreparingModel
            } else {
                GenerationPhase.WaitingForForeground
            },
            generationIndex = -1,
            // The implicit translation has index -1; total counts target rows only.
            generationTotal = entries.size,
            generationFailure = null,
            error = null,
            saving = false,
        )
        persistDraft(rawInput, uiState)
        launchGenerationIfNeeded()
    }

    fun cancelGeneration() {
        if (!uiState.generating) return
        userCancelled = true
        generationRun += 1
        generationJob?.cancel()
        generationJob = null
        session = null
        phaseBeforeForegroundPause = null
        uiState = uiState.copy(
            entries = uiState.entries.map { entry ->
                if (entry.status == DraftStatus.Generating) {
                    entry.copy(status = DraftStatus.Pending)
                } else {
                    entry
                }
            },
            modelPreparation = null,
            generationPhase = GenerationPhase.Cancelled,
            generationIndex = -1,
            error = null,
        )
        persistDraft(input.text.toString(), uiState)
    }

    fun edit(index: Int?) {
        if (uiState.busy) return
        if (index != null && index !in uiState.entries.indices) return
        val nextIndex = if (index != null && uiState.editingIndex == index) null else index
        uiState = uiState.copy(editingIndex = nextIndex, showingResults = true, error = null)
        persistDraft(input.text.toString(), uiState)
    }

    fun remove(index: Int) {
        val state = uiState
        if (state.busy || index !in state.entries.indices) return
        val entries = state.entries.toMutableList()
        entries.removeAt(index)
        val editing = state.editingIndex
        uiState = state.copy(
            entries = entries,
            editingIndex = when {
                editing == null || editing == index -> null
                editing > index -> editing - 1
                else -> editing
            },
            generationTotal = if (state.source == null) 0 else entries.size,
        )
        persistDraft(input.text.toString(), uiState)
    }

    fun updateDraft(index: Int, draft: CardDraft) {
        val state = uiState
        if (state.busy || index !in state.entries.indices) return
        val entry = state.entries[index]
        // A completed native note is immutable. The UI also locks its fields, but keeping this
        // guard here prevents a stale editor callback from making an old note eligible again.
        if (entry.card.saveResult != null) return
        val previous = entry.card.draft ?: return
        if (draft == previous) return
        val card = entry.card.copy(draft = draft)
        val entries = state.entries.toMutableList()
        entries[index] = entry.copy(
            card = card,
            status = rowStatus(card, null),
            error = null,
            generationFailure = null,
        )
        uiState = state.copy(entries = entries, error = null)
        persistDraft(input.text.toString(), uiState)
    }

    fun setUsageEnabled(index: Int, enabled: Boolean) {
        val state = uiState
        if (state.busy || index !in state.entries.indices) return
        val entry = state.entries[index]
        if (entry.card.saveResult != null || entry.card.usageEnabled == enabled) return
        val card = entry.card.copy(usageEnabled = enabled)
        val entries = state.entries.toMutableList()
        entries[index] = entry.copy(card = card, status = rowStatus(card, entry.error))
        uiState = state.copy(entries = entries)
        persistDraft(input.text.toString(), uiState)
    }

    fun saveAll() {
        val state = uiState
        if (state.busy) return
        val source = state.source
        if (source == null || safeParse(input.text.toString()) != source) {
            uiState = state.copy(error = EditorError.InputChanged)
            return
        }
        if (state.entries.isEmpty()) {
            uiState = state.copy(error = EditorError.NoCards)
            return
        }
        if (state.entries.none { it.card.draft != null }) {
            uiState = state.copy(error = EditorError.NoCards)
            return
        }

        val needsWrite = state.entries.any { entry ->
            val card = entry.card
            card.draft != null && card.saveResult == null
        }
        if (!needsWrite) {
            uiState = state.copy(error = null)
            persistDraft(input.text.toString(), uiState)
            return
        }

        if (state.deckAccess !is DeckAccess.Ready) {
            val error = when (state.deckAccess) {
                DeckAccess.AppMissing -> EditorError.AppMissing
                DeckAccess.PermissionRequired -> EditorError.PermissionRequired
                DeckAccess.Unavailable -> EditorError.DeckUnavailable
                DeckAccess.Loading -> EditorError.DeckUnavailable
                is DeckAccess.Ready -> null
            }
            uiState = state.copy(error = error ?: EditorError.DeckUnavailable)
            return
        }

        uiState = state.copy(saving = true, error = null)
        viewModelScope.launch {
            var firstError: EditorError? = null
            val indices = uiState.entries.indices.toList()
            for (index in indices) {
                if (safeParse(input.text.toString()) != source) {
                    firstError = firstError ?: EditorError.InputChanged
                    break
                }
                val error = saveEntry(index)
                if (firstError == null && error != null) firstError = error
            }
            uiState = uiState.copy(saving = false, error = firstError)
            persistDraft(input.text.toString(), uiState)
        }
    }

    private fun launchGenerationIfNeeded() {
        val batch = session ?: return
        if (generationJob?.isActive == true || !uiState.generating) return
        val run = ++generationRun
        generationJob = viewModelScope.launch {
            try {
                runGeneration(batch, run)
            } catch (cancelled: CancellationException) {
                if (run == generationRun && userCancelled) {
                    uiState = uiState.copy(generationPhase = GenerationPhase.Cancelled)
                }
                if (!userCancelled) throw cancelled
            } finally {
                if (run == generationRun) generationJob = null
            }
        }
    }

    private suspend fun runGeneration(batch: BatchSession, run: Long) {
        if (!isCurrentInput(batch.source)) {
            staleGeneration(run)
            return
        }
        awaitForeground()
        if (run != generationRun || !isCurrentInput(batch.source)) {
            if (run == generationRun) staleGeneration(run)
            return
        }

        if (!batch.prepared) {
            uiState = uiState.copy(generationPhase = GenerationPhase.PreparingModel)
            try {
                generator.prepare { preparation ->
                    if (run == generationRun && isCurrentInput(batch.source)) {
                        uiState = uiState.copy(modelPreparation = preparation)
                    }
                }
                if (run != generationRun) return
                batch.prepared = true
                uiState = uiState.copy(modelPreparation = null)
            } catch (error: CardGenerationException) {
                if (run != generationRun) return
                uiState = uiState.copy(
                    modelPreparation = null,
                    generationFailure = error.failure,
                    error = errorFor(error.failure),
                )
                finishGeneration(run, showResults = false)
                return
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (run == generationRun) {
                    uiState = uiState.copy(
                        modelPreparation = null,
                        error = EditorError.ModelUnavailable,
                    )
                    finishGeneration(run, showResults = false)
                }
                return
            }
        }

        val sentence = batch.source.sentence
        if (sentence != null && uiState.translation == null) {
            if (run != generationRun || !isCurrentInput(batch.source)) {
                if (run == generationRun) staleGeneration(run)
                return
            }
            uiState = uiState.copy(
                generationPhase = GenerationPhase.Generating,
                generationIndex = -1,
                error = null,
            )
            try {
                val translation = generator.translateSentence(sentence, languages)
                if (run != generationRun || !isCurrentInput(batch.source)) {
                    if (run == generationRun) staleGeneration(run)
                    return
                }
                uiState = uiState.copy(translation = translation)
                // The contextual translation is useful even while individual terms are still
                // being generated, so switch to the result view at this boundary.
                uiState = uiState.copy(showingResults = true)
                persistDraft(input.text.toString(), uiState)
            } catch (error: CardGenerationException) {
                if (run != generationRun) return
                uiState = uiState.copy(
                    generationFailure = error.failure,
                    error = errorFor(error.failure),
                )
                finishGeneration(run, showResults = false)
                return
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (run == generationRun) {
                    uiState = uiState.copy(error = EditorError.GenerationFailed)
                    finishGeneration(run, showResults = false)
                }
                return
            }
        }

        uiState = uiState.copy(
            generationPhase = GenerationPhase.Generating,
            generationIndex = -1,
            showingResults = uiState.translation != null,
        )
        for (index in uiState.entries.indices) {
            if (run != generationRun) return
            if (!isCurrentInput(batch.source)) {
                staleGeneration(run)
                return
            }
            val entry = uiState.entries.getOrNull(index) ?: continue
            if (entry.card.draft != null) continue

            awaitForeground()
            if (run != generationRun || !isCurrentInput(batch.source)) {
                if (run == generationRun) staleGeneration(run)
                return
            }
            uiState = uiState.copy(
                generationPhase = GenerationPhase.Generating,
                generationIndex = index,
            )
            updateEntry(index) { current ->
                current.copy(
                    status = DraftStatus.Generating,
                    error = null,
                    generationFailure = null,
                )
            }
            try {
                val draft = generator.generate(sentence, entry.card.term, languages)
                if (run != generationRun || !isCurrentInput(batch.source)) {
                    if (run == generationRun) staleGeneration(run)
                    return
                }
                val current = uiState.entries.getOrNull(index) ?: continue
                val card = current.card.copy(
                    draft = draft,
                    usageEnabled = draft.exercise != null,
                    saveResult = null,
                )
                updateEntry(index) { latest ->
                    latest.copy(card = card, status = DraftStatus.Ready, error = null)
                }
                persistDraft(input.text.toString(), uiState)
            } catch (error: CardGenerationException) {
                if (run != generationRun) return
                updateEntry(index) { current ->
                    current.copy(
                        status = DraftStatus.Failed,
                        error = errorFor(error.failure),
                        generationFailure = error.failure,
                    )
                }
                uiState = uiState.copy(
                    error = errorFor(error.failure),
                    generationFailure = error.failure,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (run != generationRun) return
                updateEntry(index) { current ->
                    current.copy(status = DraftStatus.Failed, error = EditorError.GenerationFailed)
                }
                uiState = uiState.copy(error = EditorError.GenerationFailed)
            }
        }

        if (run == generationRun) finishGeneration(run)
    }

    private suspend fun saveEntry(index: Int): EditorError? {
        val original = uiState.entries.getOrNull(index) ?: return null
        val draft = original.card.draft
        if (draft == null) {
            updateEntry(index) { it.copy(status = DraftStatus.Failed, error = EditorError.NoCard) }
            return EditorError.NoCard
        }
        if (original.card.saveResult != null) {
            updateEntry(index) { current ->
                current.copy(status = rowStatus(current.card, null), error = null)
            }
            return null
        }

        updateEntry(index) { it.copy(status = DraftStatus.Saving, error = null) }
        val saveDraft = if (original.card.usageEnabled) {
            if (!isExerciseComplete(draft.exercise)) {
                updateEntry(index) { current ->
                    current.copy(status = DraftStatus.Failed, error = EditorError.SaveFailed)
                }
                persistDraft(input.text.toString(), uiState)
                return EditorError.SaveFailed
            }
            draft
        } else {
            // The vocabulary note remains one native note; disabling usage only removes the
            // optional sibling from this write.
            draft.copy(exercise = null)
        }

        if (!isVocabularyComplete(saveDraft)) {
            updateEntry(index) { current ->
                current.copy(status = DraftStatus.Failed, error = EditorError.SaveFailed)
            }
            persistDraft(input.text.toString(), uiState)
            return EditorError.SaveFailed
        }

        return try {
            val result = repository.save(languages, saveDraft)
            updateEntry(index) { current ->
                val savedCard = current.card.copy(saveResult = result)
                current.copy(card = savedCard, status = rowStatus(savedCard, null), error = null)
            }
            // Persist before moving to the next row so a restart cannot re-submit this note.
            persistDraft(input.text.toString(), uiState)
            null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: MissingPronunciation) {
            updateEntry(index) { it.copy(status = DraftStatus.Failed, error = EditorError.MissingIpa) }
            EditorError.MissingIpa
        } catch (_: Exception) {
            updateEntry(index) { current ->
                current.copy(status = DraftStatus.Failed, error = EditorError.SaveFailed)
            }
            persistDraft(input.text.toString(), uiState)
            EditorError.SaveFailed
        }
    }

    private fun finishGeneration(run: Long, showResults: Boolean = true) {
        if (run != generationRun) return
        uiState = uiState.copy(
            modelPreparation = null,
            generationPhase = GenerationPhase.Complete,
            generationIndex = -1,
            showingResults = showResults,
            editingIndex = null,
        )
        phaseBeforeForegroundPause = null
        persistDraft(input.text.toString(), uiState)
    }

    private fun staleGeneration(run: Long) {
        if (run != generationRun) return
        session = null
        uiState = uiState.copy(
            entries = uiState.entries.map { entry ->
                if (entry.status == DraftStatus.Generating) entry.copy(status = DraftStatus.Pending) else entry
            },
            modelPreparation = null,
            generationPhase = GenerationPhase.Complete,
            generationIndex = -1,
            showingResults = false,
            error = EditorError.InputChanged,
        )
        persistDraft(input.text.toString(), uiState)
    }

    private suspend fun awaitForeground() {
        foreground.first { it }
    }

    private fun isCurrentInput(source: ReadingInput): Boolean = safeParse(input.text.toString()) == source

    private fun updateEntry(index: Int, transform: (DraftEntry) -> DraftEntry) {
        val entries = uiState.entries
        if (index !in entries.indices) return
        val next = entries.toMutableList()
        next[index] = transform(next[index])
        uiState = uiState.copy(entries = next)
    }

    private fun persistDraft(text: String, state: EditorState) {
        val draft = ReadingDraft(
            input = text,
            source = state.source,
            translation = state.translation,
            entries = state.entries.map { it.card },
            showingResults = state.showingResults,
        )
        runCatching { draftStore.save(draft) }
    }

    private fun restoredEntry(card: ReadingCard): DraftEntry =
        DraftEntry(card = card, status = rowStatus(card, null))

    private fun rowStatus(card: ReadingCard, error: EditorError?): DraftStatus {
        if (card.draft == null) return if (error == null) DraftStatus.Pending else DraftStatus.Failed
        return when {
            card.saveResult == SaveResult.Added -> DraftStatus.Added
            card.saveResult != null -> DraftStatus.AlreadySaved
            error != null -> DraftStatus.Failed
            else -> DraftStatus.Ready
        }
    }

    private fun safeParse(text: String): ReadingInput? = runCatching { parseReadingInput(text) }.getOrNull()

    private fun errorFor(failure: GenerationFailure): EditorError = when (failure) {
        GenerationFailure.Unavailable -> EditorError.ModelUnavailable
        GenerationFailure.DownloadFailed -> EditorError.DownloadFailed
        GenerationFailure.Busy -> EditorError.Busy
        GenerationFailure.NotForeground -> EditorError.NotForeground
        GenerationFailure.MalformedOutput -> EditorError.GenerationFailed
        GenerationFailure.Other -> EditorError.GenerationFailed
    }
}

private fun isVocabularyComplete(draft: CardDraft): Boolean =
    draft.expression.isNotBlank() && draft.translation.isNotBlank()

private fun isExerciseComplete(exercise: UsageExercise?): Boolean {
    if (exercise == null || exercise.situation.isBlank() || exercise.sentence.isBlank() ||
        exercise.answer.isBlank()
    ) {
        return false
    }
    return exercise.answerRange()?.isEmpty() == false
}
