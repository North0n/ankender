package com.north0n.ankender.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.north0n.ankender.R
import com.north0n.ankender.model.CardDraft
import com.north0n.ankender.model.MAX_SYNONYMS
import com.north0n.ankender.model.UsageExercise
import com.north0n.ankender.model.englishTerms
import com.north0n.ankender.model.formatVocabularyTranslation
import com.north0n.ankender.model.vocabularyLine

@Composable
fun CardPreview(
    term: String,
    draft: CardDraft,
    usageEnabled: Boolean,
    editing: Boolean,
    enabled: Boolean,
    noteEditable: Boolean = true,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
    onUsageEnabledChange: (Boolean) -> Unit,
    onDraftChange: (CardDraft) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CardHeading(
                title = (listOf(draft.expression.ifBlank { term }) + draft.synonyms)
                    .joinToString(", ", transform = ::vocabularyLine),
                editing = editing,
                enabled = enabled,
                onEdit = onEdit,
                onRemove = onRemove,
            )
            if (editing) {
                EditableCard(
                    term = term,
                    draft = draft,
                    usageEnabled = usageEnabled,
                    enabled = enabled,
                    noteEditable = noteEditable,
                    onUsageEnabledChange = onUsageEnabledChange,
                    onDraftChange = onDraftChange,
                )
            } else {
                ReadOnlyCard(
                    draft = draft,
                    usageEnabled = usageEnabled,
                )
            }
        }
    }
}

@Composable
private fun CardHeading(
    title: String,
    editing: Boolean,
    enabled: Boolean,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
        )
        TextButton(onClick = onEdit, enabled = enabled) {
            Text(if (editing) "Готово" else "✎")
        }
        TextButton(onClick = onRemove, enabled = enabled) {
            Text("×")
        }
    }
}

@Composable
private fun ReadOnlyCard(draft: CardDraft, usageEnabled: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = formatVocabularyTranslation(draft.translation),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val exercise = draft.exercise
        if (exercise != null) {
            Text(
                text = exercise.situation,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ExampleSentence(exercise)
            if (exercise.answerRange() == null) {
                Text(
                    text = stringResource(R.string.usage_invalid),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        } else if (usageEnabled) {
            Text(
                text = stringResource(R.string.usage_invalid),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun ExampleSentence(exercise: UsageExercise) {
    val colors = MaterialTheme.colorScheme
    val text = highlightedSentence(
        exercise,
        SpanStyle(
            color = colors.onTertiary,
            background = colors.tertiary,
            fontWeight = FontWeight.SemiBold,
        ),
    )
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = colors.tertiaryContainer,
        contentColor = colors.onTertiaryContainer,
        shape = RoundedCornerShape(12.dp),
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

private fun highlightedSentence(exercise: UsageExercise, highlight: SpanStyle): AnnotatedString = buildAnnotatedString {
    val range = exercise.answerRange()
    if (range == null || range.first < 0 || range.last >= exercise.sentence.length) {
        append(exercise.sentence)
        return@buildAnnotatedString
    }
    append(exercise.sentence)
    addStyle(highlight, start = range.first, end = range.last + 1)
}

@Composable
private fun EditableCard(
    term: String,
    draft: CardDraft,
    usageEnabled: Boolean,
    enabled: Boolean,
    noteEditable: Boolean,
    onUsageEnabledChange: (Boolean) -> Unit,
    onDraftChange: (CardDraft) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        DraftField(
            label = stringResource(R.string.expression_label),
            value = draft.expression,
            enabled = enabled && noteEditable,
            onValueChange = { onDraftChange(draft.copy(expression = it)) },
        )
        DraftField(
            label = stringResource(R.string.translation_label),
            value = draft.translation,
            enabled = enabled && noteEditable,
            singleLine = true,
            onValueChange = { onDraftChange(draft.copy(translation = it)) },
        )
        var synonymsRaw by remember(term) {
            mutableStateOf(formatSynonyms(draft.synonyms))
        }
        var acknowledgedSynonyms by remember(term) { mutableStateOf(draft.synonyms) }
        if (draft.synonyms != acknowledgedSynonyms) {
            synonymsRaw = formatSynonyms(draft.synonyms)
            acknowledgedSynonyms = draft.synonyms
        }
        DraftField(
            label = stringResource(R.string.synonyms_label, MAX_SYNONYMS),
            value = synonymsRaw,
            enabled = enabled && noteEditable,
            singleLine = true,
            onValueChange = { value ->
                val parsed = parseSynonyms(value)
                val limited = parsed.take(MAX_SYNONYMS)
                synonymsRaw = if (parsed.size > MAX_SYNONYMS) formatSynonyms(limited) else value
                acknowledgedSynonyms = limited
                onDraftChange(draft.copy(synonyms = limited))
            },
        )

        val exercise = draft.exercise
        draft.englishTerms().forEach { english ->
            DraftField(
                label = stringResource(R.string.pronunciation_label, english),
                value = draft.pronunciations[english].orEmpty(),
                enabled = enabled && noteEditable,
                singleLine = true,
                onValueChange = { ipa ->
                    onDraftChange(draft.copy(pronunciations = draft.pronunciations + (english to ipa)))
                },
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = usageEnabled,
                onCheckedChange = onUsageEnabledChange,
                enabled = enabled && noteEditable && exercise != null,
            )
            Text(
                text = stringResource(R.string.usage_add),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (exercise != null && exercise.answerRange() == null) {
            Text(
                text = stringResource(R.string.usage_invalid),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (usageEnabled && exercise != null) {
            Text(
                text = stringResource(R.string.usage_situation_label),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            DraftField(
                label = stringResource(R.string.usage_situation),
                value = exercise.situation,
                enabled = enabled && noteEditable,
                onValueChange = { value ->
                    onDraftChange(draft.copy(exercise = exercise.copy(situation = value)))
                },
            )
            DraftField(
                label = stringResource(R.string.usage_sentence),
                value = exercise.sentence,
                enabled = enabled && noteEditable,
                onValueChange = { value ->
                    onDraftChange(draft.copy(exercise = exercise.copy(sentence = value)))
                },
            )
            DraftField(
                label = stringResource(R.string.usage_answer),
                value = exercise.answer,
                enabled = enabled && noteEditable,
                onValueChange = { value ->
                    onDraftChange(draft.copy(exercise = exercise.copy(answer = value)))
                },
            )
        }
    }
}

@Composable
private fun DraftField(
    label: String,
    value: String,
    enabled: Boolean,
    singleLine: Boolean = false,
    onValueChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = singleLine,
        minLines = 1,
        maxLines = if (singleLine) 1 else 5,
        shape = RoundedCornerShape(12.dp),
    )
}

private fun formatSynonyms(synonyms: List<String>): String = synonyms.joinToString(", ")

private fun parseSynonyms(raw: String): List<String> = raw
    .split(',')
    .map(String::trim)
    .filter(String::isNotBlank)
