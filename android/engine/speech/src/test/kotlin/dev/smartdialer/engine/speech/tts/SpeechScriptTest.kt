package dev.smartdialer.engine.speech.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechScriptTest {
    @Test
    fun whatIsUnsupportedIsReportedAsItWasWrittenOnceAndInOrder() {
        val script = SpeechScript.of("Hi Zyx, pay $5 👋 Zyx")
        assertEquals(
            listOf("Zyx", "$5", "👋"),
            script.unsupported(setOf("hi", "pay", "five")),
        )
        assertEquals(listOf("👋"), script.unsupported(script.words))
    }

    @Test
    fun eachSentenceIsAPiece() {
        assertEquals(listOf("one two.", "three?", "four"), SpeechScript.of("One two. Three? Four").segments())
    }

    @Test
    fun aLongSentenceIsCutAtACommaAndElseBetweenWords() {
        assertEquals(
            listOf("one two,", "three four", "five."),
            SpeechScript.of("one two, three four five.").segments(12),
        )
    }

    @Test
    fun noPieceIsTooLongAndNoWordIsLost() {
        val text = "call 5551234567 now, then wait and call me back ".repeat(30)
        for (longest in listOf(20, 57, SpeechScript.LONGEST_SEGMENT)) {
            val script = SpeechScript.of(text)
            val segments = script.segments(longest)
            assertTrue(segments.all { it.length <= longest })
            val words = segments.flatMap { it.split(' ') }.map { it.trim(',', '.') }
            assertEquals(SpeechScript.of(text).segments(100_000).single().split(' ').map { it.trim(',', '.') }, words)
        }
    }

    @Test
    fun aMessageOfEveryKindIsReadWhole() {
        val script = SpeechScript.of("Dr. Peña: pay $5.50 at 3 p.m., or call (555) 123-4567 👋")
        assertEquals(
            "doctor pena: pay five dollars and fifty cents at three pm, or call " +
                "five five five, one two three, four five six seven",
            script.segments().joinToString(" "),
        )
        assertEquals(listOf("👋"), script.unsupported(script.words))
    }

    @Test
    fun textWithoutWordsHasNoPieces() {
        assertTrue(SpeechScript.of("... , !").segments().isEmpty())
    }
}
