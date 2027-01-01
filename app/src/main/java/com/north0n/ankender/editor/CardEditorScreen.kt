package com.north0n.ankender.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.north0n.ankender.R
import com.north0n.ankender.model.DeckAccess
import com.north0n.ankender.model.ModelPreparation
import com.north0n.ankender.model.ReadingCard

/** The single editor surface: input first, then a translation and editable cards. */
@Composable
fun CardEditorScreen(
    editor: CardEditorViewModel,
    darkTheme: Boolean,
    onDarkThemeChange: (Boolean) -> Unit,
    onAnkiPermissionRequest: () -> Unit,
) {
    val state = editor.uiState
    val focusManager = LocalFocusManager.current
    val contentScroll = rememberScrollState()

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            EditorHeader(darkTheme = darkTheme, onDarkThemeChange = onDarkThemeChange)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(contentScroll)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                InputContent(input = editor.input, busy = state.busy)

                if (state.showingResults) {
                    ResultsContent(
                        state = state,
                        onEdit = { index -> editor.edit(index) },
                        onRemove = { index -> editor.remove(index) },
                        onRetry = { editor.generate() },
                        onDraftChange = { index, draft -> editor.updateDraft(index, draft) },
                        onUsageEnabledChange = { index, enabled -> editor.setUsageEnabled(index, enabled) },
                    )
                    DeckNotice(
                        access = state.deckAccess,
                        onPermissionRequest = onAnkiPermissionRequest,
                        onRefresh = editor::refreshDecks,
                        enabled = !state.busy,
                        visible = saveSummary(state.entries).pendingTotal > 0,
                    )
                }

                GenerationStatus(state = state, onCancel = editor::cancelGeneration)
                state.error?.let { error ->
                    Text(
                        text = errorMessage(error),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            BottomAction(
                showingResults = state.showingResults,
                input = editor.input,
                state = state,
                onTranslate = {
                    focusManager.clearFocus()
                    editor.generate()
                },
                onSave = {
                    if (state.deckAccess == DeckAccess.PermissionRequired) {
                        onAnkiPermissionRequest()
                    } else {
                        editor.saveAll()
                    }
                },
            )
        }
    }
}

@Composable
private fun EditorHeader(darkTheme: Boolean, onDarkThemeChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
        )
        Row(
            modifier = Modifier.heightIn(min = 48.dp).toggleable(
                value = darkTheme,
                role = Role.Switch,
                onValueChange = onDarkThemeChange,
            ),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.dark_theme),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Switch(checked = darkTheme, onCheckedChange = null)
        }
    }
}

@Composable
private fun InputContent(input: TextFieldState, busy: Boolean) {
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val clearLabel = stringResource(R.string.clear_book_text)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box {
            OutlinedTextField(
                state = input,
                modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                enabled = !busy,
                label = { Text(stringResource(R.string.book_text_label)) },
                placeholder = { Text(stringResource(R.string.input_hint)) },
                lineLimits = TextFieldLineLimits.MultiLine(
                    minHeightInLines = 4,
                    maxHeightInLines = 8,
                ),
                shape = RoundedCornerShape(18.dp),
                contentPadding = OutlinedTextFieldDefaults.contentPadding(end = 52.dp),
            )
            if (input.text.isNotEmpty()) {
                IconButton(
                    onClick = {
                        input.setTextAndPlaceCursorAtEnd("")
                        focusRequester.requestFocus()
                        keyboard?.show()
                    },
                    enabled = !busy,
                    modifier = Modifier.align(Alignment.TopEnd)
                        .padding(top = 8.dp, end = 2.dp)
                        .semantics { contentDescription = clearLabel },
                ) {
                    Text(
                        text = "×",
                        modifier = Modifier.clearAndSetSemantics {},
                        style = MaterialTheme.typography.headlineSmall,
                    )
                }
            }
        }
        Text(
            text = stringResource(R.string.input_support_hint),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun ResultsContent(
    state: EditorState,
    onEdit: (Int) -> Unit,
    onRemove: (Int) -> Unit,
    onRetry: () -> Unit,
    onDraftChange: (Int, com.north0n.ankender.model.CardDraft) -> Unit,
    onUsageEnabledChange: (Int, Boolean) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        val translation = state.translation
        if (!translation.isNullOrBlank()) {
            TranslationBox(translation)
        }

        if (state.entries.isEmpty() && !translation.isNullOrBlank()) {
            Text(
                text = stringResource(R.string.translation_only),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        } else {
            state.entries.forEachIndexed { index, entry ->
                val card = entry.card
                if (card.draft == null) {
                    PendingCard(
                        term = card.term,
                        error = entry.error,
                        status = entry.status,
                        enabled = !state.busy,
                        onRetry = onRetry,
                        onRemove = { onRemove(index) },
                    )
                } else {
                    CardPreview(
                        term = card.term,
                        draft = card.draft,
                        usageEnabled = card.usageEnabled,
                        editing = state.editingIndex == index,
                        enabled = !state.busy,
                        noteEditable = card.saveResult == null,
                        onEdit = { onEdit(index) },
                        onRemove = { onRemove(index) },
                        onUsageEnabledChange = { onUsageEnabledChange(index, it) },
                        onDraftChange = { onDraftChange(index, it) },
                    )
                    if (card.draft.expression.isBlank() || card.draft.translation.isBlank()) {
                        Text(
                            text = stringResource(R.string.invalid_vocabulary),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                saveStatusMessage(card)?.let { message ->
                    Text(
                        text = message,
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                entry.error?.let { error ->
                    Text(
                        text = errorMessage(error),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

@Composable
private fun TranslationBox(translation: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = stringResource(R.string.translation_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = translation,
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}

@Composable
private fun PendingCard(
    term: String,
    error: EditorError?,
    status: DraftStatus,
    enabled: Boolean,
    onRetry: () -> Unit,
    onRemove: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = term,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = pendingCardStatus(status, error),
                    color = if (error == null && status.name != "Failed") {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (error != null || status.name == "Failed") {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onRetry, enabled = enabled) {
                        Text(stringResource(R.string.retry))
                    }
                    TextButton(onClick = onRemove, enabled = enabled) {
                        Text("×")
                    }
                }
            }
        }
    }
}

@Composable
private fun pendingCardStatus(status: DraftStatus, error: EditorError?): String = when {
    error != null || status.name == "Failed" ->
        stringResource(R.string.card_retry_hint)
    status.name == "Generating" -> stringResource(R.string.generating)
    status.name == "Saving" -> stringResource(R.string.saving)
    status.name == "Ready" -> stringResource(R.string.card_ready)
    else -> stringResource(R.string.card_processing)
}

@Composable
private fun DeckNotice(
    access: DeckAccess,
    onPermissionRequest: () -> Unit,
    onRefresh: () -> Unit,
    enabled: Boolean,
    visible: Boolean,
) {
    if (!visible) return
    when (access) {
        DeckAccess.PermissionRequired -> {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
            ) {
                Row(
                    modifier = Modifier.padding(start = 14.dp, top = 10.dp, end = 8.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.anki_permission_required),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedButton(onClick = onPermissionRequest, enabled = enabled) {
                        Text(stringResource(R.string.grant_permission))
                    }
                }
            }
        }
        DeckAccess.AppMissing -> ContextNotice(stringResource(R.string.anki_missing))
        DeckAccess.Unavailable -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.deck_unavailable),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(onClick = onRefresh, enabled = enabled) {
                    Text(stringResource(R.string.refresh))
                }
            }
        }
        else -> Unit
    }
}

@Composable
private fun ContextNotice(text: String) {
    Text(
        text = text,
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun GenerationStatus(state: EditorState, onCancel: () -> Unit) {
    val preparation = state.modelPreparation
    if (preparation != null) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = when (preparation) {
                    ModelPreparation.Checking -> stringResource(R.string.model_checking)
                    ModelPreparation.WaitingForDownload -> stringResource(R.string.model_waiting_download)
                    is ModelPreparation.Downloading -> if (preparation.total == null) {
                        stringResource(R.string.model_downloading_unknown, preparation.downloaded)
                    } else {
                        stringResource(
                            R.string.model_downloading,
                            preparation.downloaded,
                            preparation.total,
                        )
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (preparation is ModelPreparation.Downloading && preparation.total != null) {
                LinearProgressIndicator(
                    progress = {
                        (preparation.downloaded.toFloat() / preparation.total.toFloat())
                            .coerceIn(0f, 1f)
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }

    if (state.generating) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val progressText = if (state.generationIndex >= 0 && state.generationTotal > 0) {
                stringResource(
                    R.string.generation_progress,
                    state.generationIndex + 1,
                    state.generationTotal,
                )
            } else {
                stringResource(R.string.translating)
            }
            Text(
                text = progressText,
                style = MaterialTheme.typography.bodyMedium,
            )
            TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
        }
    } else if (state.saving) {
        Text(
            text = stringResource(R.string.saving),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    } else if (state.generationPhase.toString().substringAfterLast('.') == "Cancelled") {
        Text(
            text = stringResource(R.string.generation_cancelled),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun BottomAction(
    showingResults: Boolean,
    input: TextFieldState,
    state: EditorState,
    onTranslate: () -> Unit,
    onSave: () -> Unit,
) {
    val resultSummary = if (showingResults) saveSummary(state.entries) else null
    if (showingResults && (state.entries.isEmpty() || resultSummary?.hasPendingOrSaved != true)) return
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 5.dp,
    ) {
        if (showingResults) {
            val summary = checkNotNull(resultSummary)
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(
                        R.string.card_counts,
                        summary.pending,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium,
                )
                summary.footerMessage()?.let { message ->
                    Text(
                        text = message,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Button(
                    onClick = onSave,
                    enabled = summary.pendingTotal > 0 && !state.busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Text(
                        text = if (state.saving) {
                            stringResource(R.string.saving)
                        } else if (summary.pendingTotal == 0) {
                            stringResource(R.string.added_done)
                        } else {
                            stringResource(R.string.add_to_anki)
                        },
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp),
                    )
                }
            }
        } else {
            Button(
                onClick = onTranslate,
                enabled = input.text.isNotBlank() && !state.busy,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                    .fillMaxWidth().heightIn(min = 52.dp),
                shape = RoundedCornerShape(16.dp),
            ) {
                Text(stringResource(R.string.translate), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

private data class SaveSummary(
    val pending: Int = 0,
    val added: Int = 0,
    val duplicates: Int = 0,
) {
    val pendingTotal: Int get() = pending
    val hasPendingOrSaved: Boolean get() = pending > 0 || added > 0 || duplicates > 0

    fun footerMessage(): String? = when {
        added > 0 && duplicates > 0 -> "Добавлено: $added · Уже было в Anki: $duplicates"
        added > 0 -> "Добавлено: $added"
        duplicates > 0 -> "Уже было в Anki: $duplicates"
        else -> null
    }
}

private fun saveSummary(entries: List<DraftEntry>): SaveSummary {
    var summary = SaveSummary()
    entries.forEach { entry ->
        val card = entry.card
        val draft = card.draft ?: return@forEach
        val validVocabulary = draft.expression.isNotBlank() && draft.translation.isNotBlank()
        val exercise = draft.exercise
        val validUsage = !card.usageEnabled || exercise?.isValidForSave() == true
        val validNote = validVocabulary && validUsage

        summary = summary.copy(
            pending = summary.pending + if (validNote && card.saveResult == null) 1 else 0,
            added = summary.added +
                if (card.saveResult?.name == "Added") 1 else 0,
            duplicates = summary.duplicates +
                if (card.saveResult?.name == "AlreadySaved" || card.saveResult?.name == "Duplicate") {
                    1
                } else {
                    0
                },
        )
    }
    return summary
}

private fun saveStatusMessage(card: ReadingCard): String? {
    return when (card.saveResult?.name) {
        "AlreadySaved", "Duplicate" -> "Уже было в Anki"
        "Added" -> "Добавлено в Anki"
        else -> null
    }
}

private fun com.north0n.ankender.model.UsageExercise.isValidForSave(): Boolean =
    situation.isNotBlank() && sentence.isNotBlank() && answer.isNotBlank() && answerRange() != null

@Composable
private fun errorMessage(error: EditorError): String = stringResource(errorText(error))

private fun errorText(error: EditorError): Int = when (error) {
    EditorError.EmptyInput -> R.string.error_empty_input
    EditorError.NoCard -> R.string.error_no_card
    EditorError.GenerationFailed -> R.string.error_generation
    EditorError.ModelUnavailable -> R.string.error_model_unavailable
    EditorError.DownloadFailed -> R.string.error_model_download
    EditorError.Busy -> R.string.error_model_busy
    EditorError.NotForeground -> R.string.error_not_foreground
    EditorError.AppMissing -> R.string.anki_missing
    EditorError.PermissionRequired -> R.string.anki_permission_required
    EditorError.DeckUnavailable -> R.string.deck_unavailable
    EditorError.NoDeck -> R.string.error_no_deck
    EditorError.NoCards -> R.string.error_no_cards
    EditorError.InputChanged -> R.string.error_input_changed
    EditorError.MissingIpa -> R.string.error_pronunciation
    EditorError.SaveFailed -> R.string.error_save
}
