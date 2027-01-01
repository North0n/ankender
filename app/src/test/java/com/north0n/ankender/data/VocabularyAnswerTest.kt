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
        assertEquals("huge, enormous, gigantic", card.englishField())
        assertEquals(
            "huge [hjuːdʒ]<br>enormous [ɪˈnɔːrməs]<br>gigantic [dʒaɪˈɡæntɪk]",
            card.pronunciationField(),
        )
        val answer = File("src/main/assets/reverse_answer.html").readText()
        assertTrue(answer.startsWith("{{FrontSide}}<hr>"))
        assertTrue(answer.contains("{{Expression}}"))
        assertTrue(answer.contains("{{Pronunciations}}"))
    }

    @Test
    fun distinguishesBothSixFieldLayoutsFromTheNames() {
        val legacy = VocabularyLayout.LINKED
        val current = VocabularyLayout.WITH_IPA
        assertEquals(legacy.fields.size, current.fields.size)
        assertEquals(2, legacy.translationIndex)
        assertEquals(4, legacy.promptIndex)
        assertFalse(legacy.combinedEnglish)
        assertEquals(1, current.translationIndex)
        assertEquals(3, current.promptIndex)
        assertTrue(current.combinedEnglish)
        assertEquals(VocabularyLayout.COMBINED.fields + "Pronunciations", current.fields)
        assertEquals(-1, VocabularyLayout.VOCABULARY.promptIndex)
    }

    @Test
    fun recognizesAnExpressionAfterMovingItInTheEnglishList() {
        val layout = VocabularyLayout.WITH_IPA
        assertTrue(layout.matchesExpression("gigantic, huge, enormous", "huge"))
        assertTrue(layout.matchesExpression("delay;put off", "put off"))
        assertTrue(layout.matchesExpression("thanks, yes, please!", "yes, please!"))
        assertFalse(layout.matchesExpression("huge deal, gigantic", "huge"))
        assertFalse(VocabularyLayout.LINKED.matchesExpression("delay, put off", "put off"))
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
        assertEquals("put off, delay, postpone", saved.englishField())
        assertFalse(saved.pronunciationField().contains("defer"))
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
    fun escapesOnlyTextAndKeepsApostrophesEditable() {
        val term = "don't <A & B>"
        val draft = CardDraft(term, "пример", emptyList(), pronunciations = mapOf(term to "eɪ ən biː"))
        assertEquals("don't &lt;A &amp; B&gt;", draft.englishField())
        assertEquals("don't &lt;A &amp; B&gt; [eɪ ən biː]", draft.pronunciationField())
    }

    private companion object {
        val us = AmericanPronunciations { File("src/main/assets/en_US.ipa.gzip").inputStream() }
    }
}
