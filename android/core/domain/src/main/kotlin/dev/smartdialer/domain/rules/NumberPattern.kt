/*
 * The patterns a rule can match numbers with. It is a small syntax of its own, not regular
 * expressions, so that no pattern can take long to check while a call rings:
 *
 *   0-9      that digit
 *   +        only first: the pattern is compared with the full international number
 *   ?        any one digit
 *   *        any number of digits, also none
 *   [135]    one of these digits; ranges as in [2-4]
 *   [^01]    any digit but these
 *   |        or: the number fits one of the patterns on either side
 *
 * Spaces and hyphens outside brackets are ignored. Everything else is refused rather than guessed
 * at. There are no groups and no repeat counts.
 *
 * A pattern always has to fit the whole number. As with prefixes, one without `+` is domestic: it
 * is compared with the number as written at home, with and without the trunk prefix, and never fits
 * a foreign number.
 */
package dev.smartdialer.domain.rules

import dev.smartdialer.model.PhoneNumber

/** The most characters a pattern may have, spaces included. */
const val LONGEST_PATTERN = 100

/** The most patterns that `|` may join. */
const val MOST_PATTERN_CHOICES = 8

/** The most digits, `?` and sets in one choice. Their positions are bits of a [Long]. */
const val MOST_PATTERN_DIGITS = 32

/** Why a text is not a pattern. */
enum class PatternProblem {
    Empty,

    /** Longer than [LONGEST_PATTERN], or with more than [MOST_PATTERN_DIGITS] digits in a choice. */
    TooLong,
    TooManyChoices,
    UnsupportedCharacter,

    /** A `+` that is not the first character of a choice. */
    MisplacedPlus,

    /** A `[ ]` that does not close, is empty, runs backwards or leaves no digit. */
    BadSet,

    /** A choice with no digit, `?` or set, such as `*`, which would fit every number. */
    NoDigit,
}

/** A text read as a pattern. */
sealed interface PatternRead {
    data class Valid(val pattern: NumberPattern) : PatternRead

    data class Invalid(val problem: PatternProblem) : PatternRead
}

private const val ANY_DIGIT = 0x3FF

/**
 * One choice of a pattern, run as a small automaton. State `i` means that the first `i` digit
 * places have been filled; all states are followed at once, so each digit of a number costs a fixed
 * few operations and nothing is ever tried twice.
 */
private class Choice(
    val international: Boolean,
    /** The digits each place accepts, one bit for each digit. */
    private val places: IntArray,
    /** The states that may take any digit and stay, because a `*` stands there. */
    private val stars: Long,
) {
    /** For each digit, the places that accept it. */
    private val accepting = LongArray(10) { digit ->
        places.indices.fold(0L) { bits, place ->
            if (places[place] and (1 shl digit) != 0) bits or (1L shl place) else bits
        }
    }

    fun fits(digits: String): Boolean {
        var states = 1L
        for (char in digits) {
            val digit = char - '0'
            if (digit !in 0..9) return false
            states = (states and stars) or ((states and accepting[digit]) shl 1)
            if (states == 0L) return false
        }
        return states and (1L shl places.size) != 0L
    }

    /** This choice with its first [count] places taken off and read as the `+` of a number. */
    fun withoutPrefix(count: Int) = Choice(true, places.copyOfRange(count, places.size), stars ushr count)

    /** Whether the choice begins with exactly these digits and has no `*` among them. */
    fun startsWith(digits: String): Boolean = places.size >= digits.length &&
        digits.indices.all { places[it] == 1 shl (digits[it] - '0') && stars and (1L shl it) == 0L }

    val length: Int get() = places.size
}

private class Refused(val problem: PatternProblem) : RuntimeException()

/** A pattern that has been read. Checking a number takes time in proportion to its length only. */
class NumberPattern private constructor(private val choices: List<Choice>) {
    /** Whether [number] fits. A number that is not plain digits fits nothing. */
    fun matches(number: PhoneNumber, home: DiallingPlan?): Boolean {
        val actual = comparable(number, home) ?: return false
        return choices.any { fits(atHome(it, home), actual, home) }
    }

    /** A choice starting with the home international prefix, such as `011`, means the same as `+`. */
    private fun atHome(choice: Choice, home: DiallingPlan?): Choice {
        if (choice.international || home == null) return choice
        val prefix = home.internationalPrefixes.firstOrNull { choice.length > it.length && choice.startsWith(it) }
        return if (prefix == null) choice else choice.withoutPrefix(prefix.length)
    }

    private fun fits(choice: Choice, actual: ComparableNumber, home: DiallingPlan?): Boolean = when (actual) {
        is ComparableNumber.Local -> !choice.international && choice.fits(actual.digits)

        is ComparableNumber.International -> if (choice.international) {
            choice.fits(actual.digits)
        } else if (home != null && actual.digits.startsWith(home.countryCode)) {
            val national = actual.digits.drop(home.countryCode.length)
            choice.fits(national) || choice.fits(home.trunkPrefix + national)
        } else {
            false
        }
    }

    companion object {
        fun read(text: String): PatternRead {
            if (text.isBlank()) return PatternRead.Invalid(PatternProblem.Empty)
            if (text.length > LONGEST_PATTERN) return PatternRead.Invalid(PatternProblem.TooLong)
            // A `|` inside a set is refused there, as the set is then cut in two.
            val parts = text.split('|')
            if (parts.size > MOST_PATTERN_CHOICES) return PatternRead.Invalid(PatternProblem.TooManyChoices)
            return try {
                PatternRead.Valid(NumberPattern(parts.map(::choice)))
            } catch (refused: Refused) {
                PatternRead.Invalid(refused.problem)
            }
        }

        private fun choice(text: String): Choice {
            val places = ArrayList<Int>()
            var stars = 0L
            var international = false
            var started = false
            var index = 0
            while (index < text.length) {
                val char = text[index]
                if (char == ' ' || char == '-') {
                    index++
                    continue
                }
                var place: Int? = null
                when (char) {
                    in '0'..'9' -> place = 1 shl (char - '0')

                    '?' -> place = ANY_DIGIT

                    '*' -> stars = stars or (1L shl places.size)

                    '+' -> if (started) throw Refused(PatternProblem.MisplacedPlus) else international = true

                    '[' -> {
                        val end = text.indexOf(']', index + 1)
                        if (end < 0) throw Refused(PatternProblem.BadSet)
                        place = set(text.substring(index + 1, end))
                        index = end
                    }

                    ']' -> throw Refused(PatternProblem.BadSet)

                    else -> throw Refused(PatternProblem.UnsupportedCharacter)
                }
                if (place != null) {
                    if (places.size == MOST_PATTERN_DIGITS) throw Refused(PatternProblem.TooLong)
                    places.add(place)
                }
                started = true
                index++
            }
            if (places.isEmpty()) throw Refused(PatternProblem.NoDigit)
            return Choice(international, places.toIntArray(), stars)
        }

        /** The digits of what stands between `[` and `]`. */
        private fun set(body: String): Int {
            val negated = body.startsWith("^")
            val items = if (negated) body.drop(1) else body
            var digits = 0
            var index = 0
            while (index < items.length) {
                val first = items[index]
                val range = items.getOrNull(index + 1) == '-'
                val last = if (range) items.getOrNull(index + 2) else first
                if (first !in '0'..'9' || last == null || last !in '0'..'9' || last < first) {
                    throw Refused(PatternProblem.BadSet)
                }
                for (digit in first..last) digits = digits or (1 shl (digit - '0'))
                index += if (range) 3 else 1
            }
            if (digits == 0) throw Refused(PatternProblem.BadSet)
            val accepted = if (negated) ANY_DIGIT and digits.inv() else digits
            if (accepted == 0) throw Refused(PatternProblem.BadSet)
            return accepted
        }
    }
}
