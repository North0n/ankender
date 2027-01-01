package com.north0n.ankender.data

import com.north0n.ankender.model.CardDraft
import com.north0n.ankender.model.ReadingCard
import com.north0n.ankender.model.ReadingDraft
import com.north0n.ankender.model.ReadingInput
import com.north0n.ankender.model.SaveResult
import com.north0n.ankender.model.UsageExercise
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class LocalReadingDraftStoreTest {
    private val draft = ReadingDraft(
        input = "She VENTURED to ask a question.\n\nVenture",
        source = ReadingInput(
            sentence = "She VENTURED to ask a question.",
            terms = listOf("Venture"),
        ),
        translation = "Она решилась задать вопрос.",
        entries = listOf(
            ReadingCard(
                term = "Venture",
                draft = CardDraft(
                    expression = "venture",
                    translation = "решаться",
                    synonyms = listOf("dare"),
                    pronunciations = mapOf("venture" to "ˈvɛntʃɚ", "dare" to "dɛr"),
                    exercise = UsageExercise(
                        situation = "Он решился сказать правду.",
                        sentence = "He ventured to tell the truth.",
                        answer = "ventured",
                    ),
                ),
                usageEnabled = true,
                saveResult = SaveResult.Added,
            ),
        ),
        showingResults = true,
    )

    @Test
    fun roundTripsASavedReadingWithoutLosingRestartState() {
        assertEquals(draft, decodeReadingDraft(encodeReadingDraft(draft)))
    }

    @Test
    fun roundTripsAStandaloneCardWithoutASourceSentenceOrTranslation() {
        val standalone = draft.copy(
            input = "Venture",
            source = ReadingInput(sentence = null, terms = listOf("Venture")),
            translation = null,
        )
        assertEquals(standalone, decodeReadingDraft(encodeReadingDraft(standalone)))
    }

    @Test
    fun keepsTheSavedVocabularyAcknowledgementFromAnOlderDraft() {
        val legacy = JSONObject(encodeReadingDraft(draft))
        legacy.getJSONArray("entries").getJSONObject(0).apply {
            remove("saveResult")
            put("vocabularySave", "Added")
            getJSONObject("draft").remove("pronunciations")
        }
        val entry = draft.entries.single()
        val oldEntry = entry.copy(draft = entry.draft!!.copy(pronunciations = emptyMap()))
        assertEquals(draft.copy(entries = listOf(oldEntry)), decodeReadingDraft(legacy.toString()))
    }

    @Test
    fun restoresAnUnfinishedCorrectionWithNormalizedPhraseSpacing() {
        val edited = CardDraft("put  off", "отложить", emptyList(), pronunciations = mapOf("put off" to "[pʊt "))
        val input = ReadingDraft(entries = listOf(ReadingCard(term = "put off", draft = edited)))
        assertEquals(input, decodeReadingDraft(encodeReadingDraft(input)))
    }

    @Test
    fun dropsStalePronunciationsAfterAnEditWithoutReassigningThem() {
        val edited = JSONObject(encodeReadingDraft(draft))
        edited.getJSONArray("entries").getJSONObject(0).getJSONObject("draft")
            .getJSONArray("synonyms").put(0, "risk")
        val restored = decodeReadingDraft(edited.toString()).entries.single().draft!!
        assertEquals(listOf("risk"), restored.synonyms)
        assertEquals(mapOf("venture" to "ˈvɛntʃɚ"), restored.pronunciations)
    }
}
