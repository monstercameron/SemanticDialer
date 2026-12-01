package dev.smartdialer.engine.speech.tts

import org.junit.Assert.assertEquals
import org.junit.Test

class NumberWordsTest {
    private fun List<String>.said() = joinToString(" ")

    @Test
    fun cardinals() {
        val wanted = mapOf(
            0L to "zero",
            7L to "seven",
            13L to "thirteen",
            20L to "twenty",
            45L to "forty five",
            100L to "one hundred",
            105L to "one hundred five",
            1_000L to "one thousand",
            12_034L to "twelve thousand thirty four",
            1_000_001L to "one million one",
            2_500_000_000L to "two billion five hundred million",
        )
        for ((number, words) in wanted) assertEquals(words, NumberWords.cardinal(number).said())
        assertEquals("trillion", NumberWords.cardinal(NumberWords.LARGEST)[4])
    }

    @Test(expected = IllegalArgumentException::class)
    fun aNumberTooLargeToSayIsRefused() {
        NumberWords.cardinal(NumberWords.LARGEST + 1)
    }

    @Test
    fun ordinals() {
        val wanted = mapOf(
            1L to "first",
            2L to "second",
            3L to "third",
            4L to "fourth",
            5L to "fifth",
            8L to "eighth",
            9L to "ninth",
            12L to "twelfth",
            20L to "twentieth",
            21L to "twenty first",
            100L to "one hundredth",
        )
        for ((number, words) in wanted) assertEquals(words, NumberWords.ordinal(number).said())
    }

    @Test
    fun years() {
        val wanted = mapOf(
            1900 to "nineteen hundred",
            1905 to "nineteen oh five",
            1999 to "nineteen ninety nine",
            2000 to "two thousand",
            2009 to "two thousand nine",
            2026 to "twenty twenty six",
        )
        for ((year, words) in wanted) assertEquals(words, NumberWords.year(year).said())
    }

    @Test
    fun digitsAndPlurals() {
        assertEquals("zero zero seven", NumberWords.digits("00-7").said())
        assertEquals("nineteen nineties", NumberWords.plural(NumberWords.year(1990)).said())
        assertEquals("tens", NumberWords.plural(listOf("ten")).said())
    }
}
