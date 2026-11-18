package com.north0n.ankender.model

import org.junit.Assert.assertEquals
import org.junit.Test

class PastedPhrasesTest {
    @Test
    fun separatesContextAndDeduplicatesTargetLinesAcrossMixedLineEndings() {
        val pasted =
            "  She saw the venture.\r\nIt was bold. \r\n \t\r\n venture \r\n VENTURE \r\n  \r\n noun \r\n"

        assertEquals(
            ReadingInput(
                sentence = "She saw the venture.\nIt was bold.",
                terms = listOf("venture", "noun"),
            ),
            parseReadingInput(pasted),
        )
    }

    @Test
    fun treatsAContextOnlyBlockAsHavingNoTerms() {
        assertEquals(
            ReadingInput(sentence = "Only the context", terms = emptyList()),
            parseReadingInput("  Only the context \r\n"),
        )
    }
}
