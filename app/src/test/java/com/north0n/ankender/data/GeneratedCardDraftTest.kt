package com.north0n.ankender.data

import com.north0n.ankender.model.CardDraft
import com.north0n.ankender.model.CardGenerationException
import com.north0n.ankender.model.GenerationFailure
import com.north0n.ankender.model.UsageExercise
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class GeneratedCardDraftTest {
    private val vocabulary = CardDraft(
        expression = "venture",
        translation = "решаться",
        synonyms = listOf("dare"),
    )

    private val response = """
            {
              "expression": "venture",
              "translation": "решаться",
              "synonyms": ["dare"],
              "usage": {
                "situation": "Она решилась задать вопрос.",
                "sentence": "She ventured to ask a question.",
                "answer": "ventured"
              }
            }
        """.trimIndent()

    @Test
    fun parsesFencedContextualCardAndLocatesItsInflectedAnswer() {
        val fence = "```"
        val fenced = "${fence}json\n$response\n$fence"
        val exercise = UsageExercise(
            situation = "Она решилась задать вопрос.",
            sentence = "She ventured to ask a question.",
            answer = "ventured",
        )

        assertEquals(
            vocabulary.copy(exercise = exercise),
            parseGeneratedCardDraft(fenced),
        )
        assertEquals(4..11, exercise.answerRange())
    }

    @Test
    fun formatsLegacyTranslationAlternativesOnOneLineWithoutChangingLiteralSlashes() {
        val withAlternatives = JSONObject().apply {
            put("expression", "reach 10 km/h")
            put("translation", "достичь скорости 10 км/ч /\n разогнаться до 10 км/ч")
        }
        assertEquals(
            "достичь скорости 10 км/ч, разогнаться до 10 км/ч",
            parseGeneratedCardDraft(withAlternatives.toString()).translation,
        )
    }

    @Test
    fun rejectsMissingAmbiguousAndSubwordAnswers() {
        val invalidExercises = listOf(
            UsageExercise("Missing", "She took a risk.", "ventured"),
            UsageExercise("Ambiguous", "She ventured, then ventured again.", "ventured"),
            UsageExercise("Subword", "An adventure awaits.", "venture"),
        )

        invalidExercises.forEach { assertNull(it.answerRange()) }
    }

    @Test
    fun keepsVocabularyWhenUsageIsMissingOrInvalid() {
        val withoutUsage = JSONObject(response).apply { remove("usage") }
        val wrongLanguage = JSONObject(response).apply {
            getJSONObject("usage").put("situation", "She wanted to ask a question.")
        }
        val wrongAnswer = JSONObject(response).apply {
            getJSONObject("usage").put("answer", "venture")
        }

        listOf(withoutUsage, wrongLanguage, wrongAnswer).forEach {
            assertEquals(vocabulary, parseGeneratedCardDraft(it.toString()))
        }
    }

    @Test
    fun rejectsMalformedRequiredVocabularyFields() {
        val incomplete = JSONObject(response).apply { remove("translation") }
        val error = assertThrows(CardGenerationException::class.java) {
            parseGeneratedCardDraft(incomplete.toString())
        }
        assertEquals(GenerationFailure.MalformedOutput, error.failure)
    }

    @Test
    fun parsesSentenceTranslationObject() {
        assertEquals(
            "Она рискнула выйти на новый рынок.",
            parseSentenceTranslation("""{"translation":"Она рискнула выйти на новый рынок."}"""),
        )
    }
}
