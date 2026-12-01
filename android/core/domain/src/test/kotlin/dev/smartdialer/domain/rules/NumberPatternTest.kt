package dev.smartdialer.domain.rules

import dev.smartdialer.model.PhoneNumber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NumberPatternTest {
    private val home = DiallingPlan.NorthAmerica

    private fun pattern(text: String): NumberPattern {
        val read = NumberPattern.read(text)
        assertTrue("$text: $read", read is PatternRead.Valid)
        return (read as PatternRead.Valid).pattern
    }

    private fun problem(text: String) = (NumberPattern.read(text) as? PatternRead.Invalid)?.problem

    private fun fits(text: String, number: String, plan: DiallingPlan? = home) =
        pattern(text).matches(PhoneNumber(number), plan)

    private data class Row(val pattern: String, val number: String, val fits: Boolean)

    @Test
    fun fitsTheWholeNumberOnly() {
        listOf(
            Row("+1 900 *", "+1 900 555 0100", true),
            Row("+1 900 *", "+1 800 555 0100", false),
            Row("+1 900", "+1 900 555 0100", false),
            Row("* 0100", "(415) 555-0100", true),
            Row("* 0100", "(415) 555-0101", false),
            Row("* 555 *", "415 555 0112", true),
            Row("+1 415 555 011?", "+14155550112", true),
            Row("+1 415 555 011?", "+1415555011", false),
            Row("+1 415 555 011?", "+141555501123", false),
            Row("+44 7[4-5]?? ??????", "+44 7400 123456", true),
            Row("+44 7[4-5]?? ??????", "+44 7600 123456", false),
            Row("+1 [^4]*", "+14155550112", false),
            Row("+1 [^4]*", "+12125550100", true),
            Row("+1 [246]*", "+14155550112", true),
            Row("+1 900*|+1 976*", "+19765550100", true),
            Row("+1 900*|+1 976*", "+19775550100", false),
            Row("**1**2", "+14155550112", true),
        ).forEach { assertEquals("$it", it.fits, fits(it.pattern, it.number)) }
    }

    @Test
    fun withoutPlusAPatternIsDomestic() {
        // With or without the trunk prefix, however the number arrives.
        assertTrue(fits("900 ???????", "+19005550100"))
        assertTrue(fits("1900 ???????", "9005550100"))
        assertEquals(false, fits("44 *", "+442079460000"))
        assertEquals(false, fits("????????????", "+442079460000"))
        // The home international prefix means the same as a plus.
        assertTrue(fits("011 44 *", "+442079460000"))
        assertEquals(false, fits("011 44 *", "4455501000"))
    }

    @Test
    fun withoutAHomePlanOnlyLikeFormsFit() {
        assertTrue(fits("020 *", "02079460000", plan = null))
        assertEquals(false, fits("+44 *", "02079460000", plan = null))
        assertEquals(false, fits("44 *", "+442079460000", plan = null))
        assertTrue(fits("+44 *", "+442079460000", plan = null))
    }

    @Test
    fun whatIsNotAPlainNumberFitsNothing() {
        listOf("", "unknown", "*31#4155550112", "415a550112").forEach {
            assertEquals(it, false, fits("*1*|?*", it))
        }
    }

    @Test
    fun refusesWhatItDoesNotUnderstand() {
        listOf(
            "" to PatternProblem.Empty,
            "  " to PatternProblem.Empty,
            "*" to PatternProblem.NoDigit,
            "+" to PatternProblem.NoDigit,
            "415|" to PatternProblem.NoDigit,
            "|415" to PatternProblem.NoDigit,
            "41+5" to PatternProblem.MisplacedPlus,
            "++415" to PatternProblem.MisplacedPlus,
            // Regular expressions are not read as something else.
            "^415" to PatternProblem.UnsupportedCharacter,
            "415.*" to PatternProblem.UnsupportedCharacter,
            "(415)*" to PatternProblem.UnsupportedCharacter,
            "4{3}" to PatternProblem.UnsupportedCharacter,
            "\\d+" to PatternProblem.UnsupportedCharacter,
            "415x" to PatternProblem.UnsupportedCharacter,
            "[" to PatternProblem.BadSet,
            "4]" to PatternProblem.BadSet,
            "[]" to PatternProblem.BadSet,
            "[^]" to PatternProblem.BadSet,
            "[a]" to PatternProblem.BadSet,
            "[5-2]" to PatternProblem.BadSet,
            "[2-]" to PatternProblem.BadSet,
            "[^0-9]" to PatternProblem.BadSet,
            "[1|2]" to PatternProblem.BadSet,
            "1".repeat(MOST_PATTERN_DIGITS + 1) to PatternProblem.TooLong,
            "1" + " ".repeat(LONGEST_PATTERN) to PatternProblem.TooLong,
            List(MOST_PATTERN_CHOICES + 1) { "1" }.joinToString("|") to PatternProblem.TooManyChoices,
        ).forEach { (text, expected) -> assertEquals(text, expected, problem(text)) }
    }

    @Test
    fun theLongestPatternsAreAccepted() {
        assertTrue(fits("+" + "?".repeat(MOST_PATTERN_DIGITS) + "*", "+" + "1".repeat(MOST_PATTERN_DIGITS), null))
        pattern(List(MOST_PATTERN_CHOICES) { "415*" }.joinToString("|"))
    }

    /** A backtracking matcher would take longer than the age of the universe on these. */
    @Test(timeout = 5_000)
    fun manyStarsOnALongNumberStayQuick() {
        val stars = pattern("*1".repeat(MOST_PATTERN_DIGITS - 1) + "*2")
        val number = PhoneNumber("1".repeat(200_000))

        repeat(5) { assertEquals(false, stars.matches(number, null)) }
    }

    /** The same answers as a regular expression gives, over every short number of three digits. */
    @Test
    fun agreesWithARegularExpression() {
        val digits = "012"
        val numbers = (1..5).fold(listOf("")) { all, length ->
            all + all.filter { it.length == length - 1 }.flatMap { start -> digits.map { start + it } }
        }.filter { it.isNotEmpty() }
        val pieces = listOf("0", "1", "?", "*", "[01]", "[^1]")
        val patterns = pieces.flatMap { a -> pieces.flatMap { b -> pieces.map { c -> listOf(a, b, "*", c) } } }
        // Stars alone are not a pattern.
        for (parts in patterns.filterNot { all -> all.all { it == "*" } }) {
            val text = parts.joinToString("")
            val written = parts.joinToString("") { part ->
                when (part) {
                    "?" -> "[0-9]"
                    "*" -> "[0-9]*"
                    else -> part
                }
            }
            val expected = Regex(written)
            val read = pattern(text)
            for (number in numbers) {
                assertEquals("$text on $number", expected.matches(number), read.matches(PhoneNumber(number), null))
            }
        }
    }
}
