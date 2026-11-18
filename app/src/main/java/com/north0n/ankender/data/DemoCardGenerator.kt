package com.north0n.ankender.data

import com.north0n.ankender.model.CardDraft
import com.north0n.ankender.model.CardGenerator
import com.north0n.ankender.model.CardSide
import com.north0n.ankender.model.LanguagePair

class DemoCardGenerator : CardGenerator {
    private val examples = listOf(
        CardDraft(
            front = CardSide("figure out", "I’m trying to figure out how it works."),
            back = CardSide("разобраться", "Я пытаюсь разобраться, как это работает."),
        ),
        CardDraft(
            front = CardSide("come across", "I came across a new word while reading."),
            back = CardSide("наткнуться", "Во время чтения я наткнулся на новое слово."),
        ),
        CardDraft(
            front = CardSide("worth it", "It took a while, but it was worth it."),
            back = CardSide("стоит того", "Это заняло время, но оно того стоило."),
        ),
    ).associateBy { it.front.text }

    val samplePhrases: List<String> = examples.keys.toList()

    override suspend fun generate(phrase: String, languages: LanguagePair): CardDraft? {
        if (languages != LanguagePair("en", "ru")) return null
        return examples[phrase.trim().lowercase()]
    }
}
