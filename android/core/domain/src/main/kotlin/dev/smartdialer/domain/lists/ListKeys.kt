/*
 * The form a number or prefix takes in an imported list, and the keys a ringing number is looked up
 * by. Emergency numbers and short codes get no key, so no list can ever match them.
 */
package dev.smartdialer.domain.lists

import dev.smartdialer.domain.rules.ComparableNumber
import dev.smartdialer.domain.rules.DiallingPlan
import dev.smartdialer.domain.rules.comparable
import dev.smartdialer.domain.rules.isWellKnownEmergencyNumber
import dev.smartdialer.model.PhoneNumber

/**
 * A whole number, or the start of numbers when [isPrefix]. [value] is `+` and the digits with the
 * country code where the country is known, and otherwise the digits as written.
 */
data class NumberKey(val value: String, val isPrefix: Boolean)

/** Fewer digits than this make a short code or an emergency number, which is never listed. */
const val SHORTEST_LISTED_NUMBER = 7

/** A prefix with fewer digits than this, country code included, would cover too many callers. */
const val SHORTEST_LISTED_PREFIX = 4

/** Neither a number nor a prefix is longer than this. */
const val LONGEST_LISTED_NUMBER = 20

/** At least this many digits must follow the home country code in a whole number. */
private const val SHORTEST_NATIONAL_NUMBER = 5

/** At least this many digits must follow the home country code in a prefix. */
private const val SHORTEST_NATIONAL_PREFIX = 2

private val written = Regex("\\+?[0-9]+")

internal fun isWrittenNumber(text: String) = written.matches(text)

internal fun digitCount(text: String) = text.length - if (text.startsWith("+")) 1 else 0

/**
 * The key of a whole [number], or null when it may not be listed or looked up: not plain digits,
 * too long, an emergency number or a short code. [home] says how domestic numbers are written.
 */
fun listNumberKey(number: PhoneNumber, home: DiallingPlan?): NumberKey? {
    if (isWellKnownEmergencyNumber(number)) return null
    val form = comparable(number, home) ?: return null
    val digits = when (form) {
        is ComparableNumber.International -> form.digits
        is ComparableNumber.Local -> form.digits
    }
    if (digits.length !in SHORTEST_LISTED_NUMBER..LONGEST_LISTED_NUMBER) return null
    if (form is ComparableNumber.Local) return NumberKey(digits, isPrefix = false)
    // A short code written with the home country code in front is still a short code.
    if (home != null && digits.startsWith(home.countryCode)) {
        val national = digits.drop(home.countryCode.length)
        if (national.length < SHORTEST_NATIONAL_NUMBER) return null
        if (isWellKnownEmergencyNumber(PhoneNumber(national))) return null
    }
    return NumberKey("+$digits", isPrefix = false)
}

/**
 * The key of a [prefix], given without any wildcard, or null when it is not plain digits, is too
 * long or too broad, or is an emergency number.
 *
 * With a [home] plan, a prefix without `+` is domestic: it is given the home country code, in place
 * of the trunk prefix if it starts with that.
 */
fun listPrefixKey(prefix: String, home: DiallingPlan?): NumberKey? {
    val text = PhoneNumber(prefix).normalized().raw
    if (!isWrittenNumber(text) || isWellKnownEmergencyNumber(PhoneNumber(text))) return null
    val international = home?.internationalPrefixes?.firstOrNull { text.startsWith(it) && text.length > it.length }
    val full = when {
        text.startsWith("+") -> text
        international != null -> "+" + text.drop(international.length)
        home != null -> "+" + home.countryCode + text.removePrefix(home.trunkPrefix)
        else -> text
    }
    if (digitCount(full) !in SHORTEST_LISTED_PREFIX..LONGEST_LISTED_NUMBER) return null
    if (home != null && full.startsWith("+" + home.countryCode)) {
        if (digitCount(full) - home.countryCode.length < SHORTEST_NATIONAL_PREFIX) return null
    }
    return NumberKey(full, isPrefix = true)
}

/**
 * Every key that can match a ringing [number]: the number itself, then each prefix of it, longest
 * first. Empty for a number no list may match. There are never more than
 * `LONGEST_LISTED_NUMBER - SHORTEST_LISTED_PREFIX + 2` keys.
 */
fun lookupKeys(number: PhoneNumber, home: DiallingPlan?): List<NumberKey> {
    val exact = listNumberKey(number, home) ?: return emptyList()
    val value = exact.value
    val shortest = SHORTEST_LISTED_PREFIX + value.length - digitCount(value)
    return listOf(exact) + (value.length downTo shortest).map { NumberKey(value.take(it), isPrefix = true) }
}
