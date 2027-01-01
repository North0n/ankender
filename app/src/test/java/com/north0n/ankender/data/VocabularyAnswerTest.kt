package com.north0n.ankender.data

import com.north0n.ankender.model.CardDraft
import com.north0n.ankender.model.MissingPronunciation
import com.north0n.ankender.model.englishTerms
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VocabularyAnswerTest {
    private val original = CardDraft("huge", "огромный", listOf("enormous", "gigantic"))

    @Test
    fun matchesThePreviewAndPreservesEnglishForTheForwardCardAndDuplicateChecks() {
        val card = us.forSave(original)
        assertEquals(listOf("hjuːdʒ", "ɪˈnɔːrməs", "dʒaɪˈɡæntɪk"), card.pronunciations.values.toList())
        val field = card.englishField { it }
        assertEquals("huge, enormous, gigantic", field.replace(Regex("<[^>]+>"), ""))
        assertEquals(3, Regex("data-ipa=").findAll(field).count())
        assertTrue(REVERSE_ANSWER.startsWith("{{FrontSide}}<hr>"))
        assertTrue(REVERSE_ANSWER.contains("""content: "[" attr(data-ipa) "]""""))
        assertTrue(REVERSE_ANSWER.endsWith("{{Expression}}"))
    }

    @Test
    fun keepsWholePhrasesAndUsesOnlyTheMatchingSynonymsAfterEdits() {
        val card = CardDraft(
            "put off", "откладывать", listOf("PUT OFF", "delay", " postpone ", "defer"),
            pronunciations = mapOf("put off" to "pʊt ˈɔːf", "defer" to "dɪˈfɝ"),
        )
        val saved = us.forSave(card)
        assertEquals(listOf("put off", "delay", "postpone"), saved.englishTerms())
        assertEquals(listOf("pʊt ˈɔːf", "dɪˈleɪ", "poʊstˈpoʊn"), saved.pronunciations.values.toList())
        assertFalse(saved.englishField { it }.contains("defer"))
        assertEquals("pʊt ɔːf", us.forSave(card.copy(pronunciations = emptyMap())).pronunciations["put off"])
    }

    @Test
    fun selectsTheContextualDictionaryReadingAndAllowsACorrection() {
        val input = CardDraft(
            "lead", "вести", listOf("guide"), pronunciations = mapOf("lead" to "lid", "guide" to "ɡuːd"),
        )
        val draft = us.generated(input)
        assertEquals(mapOf("lead" to "liːd", "guide" to "ɡaɪd"), draft.pronunciations)
        val edited = draft.copy(pronunciations = mapOf("lead" to "[lɛd]"))
        assertEquals("lɛd", us.forSave(edited).pronunciations["lead"])
    }

    @Test
    fun keepsTheIntendedSenseAcrossStressAndVowelVariants() {
        for ((term, suggested, expected) in listOf(
            Triple("lead", "ˈliːd", "liːd"),
            Triple("read", "ˈriːd", "riːd"),
            Triple("present", "prɪˈzɛnt", "prɪˈzɛnt"),
        )) {
            val draft = CardDraft(term, "пример", emptyList(), pronunciations = mapOf(term to suggested))
            assertEquals(expected, us.generated(draft).pronunciations[term])
        }
    }

    @Test
    fun savesDictionaryInterjectionsWithoutVowels() {
        val input = CardDraft("shh", "тише", emptyList())
        assertEquals("ʃ", us.forSave(us.generated(input)).pronunciations["shh"])
    }

    @Test
    fun neverSavesPartialIpaOrAssignsTheOldReadingToARenamedTerm() {
        val draft = original.copy(expression = "testwordxyz", pronunciations = mapOf("huge" to "hjuːdʒ"))
        assertEquals("testwordxyz", assertThrows(MissingPronunciation::class.java) { us.forSave(draft) }.term)
        val updated = draft.copy(pronunciations = mapOf("testwordxyz" to "tɛst"))
        assertEquals("tɛst", us.forSave(us.generated(updated)).pronunciations["testwordxyz"])
        val malformed = draft.copy(pronunciations = mapOf("testwordxyz" to "<script>"))
        assertThrows(MissingPronunciation::class.java) { us.forSave(malformed) }
    }

    @Test
    fun encodesFieldTextAndAttributesIndividually() {
        val term = "A & B"
        val draft = CardDraft(term, "пример", emptyList(), pronunciations = mapOf(term to "eɪ ən biː"))
        val html = draft.englishField { it.replace("&", "&amp;") }
        assertEquals("""<span class="ak-term" data-ipa="eɪ ən biː">A &amp; B</span>""", html)
    }

    private companion object {
        val us = AmericanPronunciations { File("src/main/assets/en_US.ipa.gzip").inputStream() }
    }
}
