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
        }
        assertEquals(draft, decodeReadingDraft(legacy.toString()))
    }
}
