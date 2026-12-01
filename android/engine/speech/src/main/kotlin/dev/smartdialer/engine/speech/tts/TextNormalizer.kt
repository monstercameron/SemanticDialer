/*
 * Turns written text into plain words before Kokoro sees it. The runtime looks English words up in
 * a dictionary and silently leaves out everything else, numbers included (inference.md section
 * 3.1). So nothing here is dropped quietly: whatever cannot be put into words comes out as
 * SpeechPart.Unreadable, and is reported to the caller.
 *
 * Regular expressions use [0-9], since \d means other digits too on Android.
 */
package dev.smartdialer.engine.speech.tts

import java.text.Normalizer
import java.util.Locale

/** One piece of a normalized text, in reading order. */
internal sealed interface SpeechPart {
    /** [source], as it was written, is read as [words]: lowercase letters a to z and apostrophes. */
    data class Spoken(val source: String, val words: List<String>) : SpeechPart

    /** A break in speaking, marked by one of `, ; : . ! ?`. */
    data class Pause(val mark: Char) : SpeechPart

    /** Something that cannot be put into words, such as an emoji, a date or a foreign script. */
    data class Unreadable(val source: String) : SpeechPart
}

internal object TextNormalizer {
    fun normalize(text: String): List<SpeechPart> = Reading(clean(text)).read()

    /** Makes the many ways of writing the same character alike, and drops accents from Latin letters. */
    private fun clean(text: String): String {
        val plain = StringBuilder(text.length)
        for (character in text) {
            when (character) {
                '\u2018', '\u2019', '\u02BC', '\u2032' -> plain.append('\'')
                '\u201C', '\u201D', '\u201E' -> plain.append('"')
                '\u2026' -> plain.append("...")
                '\u2010', '\u2011', '\u2012', '\u2013', '\u2212' -> plain.append('-')
                '\u00A0', '\u2007', '\u202F' -> plain.append(' ')
                '\u00AD', '\u200B', '\u200C', '\u200D', '\u2060', '\uFEFF' -> Unit
                else -> plain.append(character)
            }
        }
        val split = Normalizer.normalize(plain, Normalizer.Form.NFD)
        return Normalizer.normalize(split.replace(LATIN_ACCENTS, ""), Normalizer.Form.NFC)
    }

    private val LATIN_ACCENTS = Regex("(?<=[A-Za-z])\\p{Mn}+")
}

/** The reading of one text, from left to right: the first rule that fits wins. */
private class Reading(private val text: String) {
    private val parts = mutableListOf<SpeechPart>()

    /** Where the last unreadable piece ended, so that neighbours are reported as one. */
    private var unreadableEnd = -1

    fun read(): List<SpeechPart> {
        var at = 0
        while (at < text.length) {
            val character = text[at]
            if (character.isWhitespace()) {
                if (character == '\n') pause('.')
                at++
                continue
            }
            val matched = RULES.firstNotNullOfOrNull { rule ->
                rule.pattern.matchAt(text, at)?.takeIf { rule.apply(this, it) }
            }
            if (matched != null) {
                at = matched.range.last + 1
            } else {
                val end = at + Character.charCount(text.codePointAt(at))
                unreadable(at, end)
                at = end
            }
        }
        return parts
    }

    private fun say(source: String, words: List<String>): Boolean {
        parts += SpeechPart.Spoken(source, words)
        return true
    }

    private fun say(match: MatchResult, vararg words: String) = say(match.value, words.toList())

    private fun pause(mark: Char): Boolean {
        val last = parts.lastOrNull() ?: return true
        if (last !is SpeechPart.Pause) {
            parts += SpeechPart.Pause(mark)
        } else if (mark in SENTENCE_ENDS && last.mark !in SENTENCE_ENDS) {
            parts[parts.lastIndex] = SpeechPart.Pause(mark)
        }
        return true
    }

    private fun unreadable(start: Int, end: Int): Boolean {
        val last = parts.lastOrNull()
        val piece = text.substring(start, end)
        if (last is SpeechPart.Unreadable && unreadableEnd == start) {
            parts[parts.lastIndex] = SpeechPart.Unreadable(last.source + piece)
        } else {
            parts += SpeechPart.Unreadable(piece)
        }
        unreadableEnd = end
        return true
    }

    private fun unreadable(match: MatchResult) = unreadable(match.range.first, match.range.last + 1)

    private fun before(match: MatchResult): Char? = text.getOrNull(match.range.first - 1)

    private fun after(match: MatchResult): Char? = text.getOrNull(match.range.last + 1)

    /** Whether a minus sign may start here, rather than join two things. */
    private fun mayBeNegative(match: MatchResult): Boolean = before(match).let {
        it == null || it.isWhitespace() ||
            it == '('
    }

    /** Whether nothing but a new sentence follows. */
    private fun sentenceEndsAfter(match: MatchResult): Boolean {
        val next = match.range.last + 1
        return text.substring(next).isBlank() || NEW_SENTENCE.matchAt(text, next) != null
    }

    private fun nameFollows(match: MatchResult): Boolean {
        val name = CAPITALIZED.matchAt(text, match.range.last + 1) ?: return false
        return name.groupValues[1] !in SENTENCE_STARTERS
    }

    // ---- Rules ---------------------------------------------------------------------------------

    private fun email(match: MatchResult) = say(match.value, spellAddress(match.value))

    private fun time(match: MatchResult): Boolean {
        val hour = match.groupValues[1].toInt()
        val minute = match.groupValues[2].toInt()
        val half = match.groupValues[3].lowercase(Locale.ROOT)
        val valid = minute < 60 && if (half.isEmpty()) hour < 24 else hour in 1..12
        if (!valid) return unreadable(match)
        val words = NumberWords.cardinal(hour.toLong()).toMutableList()
        when {
            minute == 0 -> if (half.isEmpty()) words += if (hour in 1..12) "o'clock" else "hundred"
            minute < 10 -> words += listOf("oh") + NumberWords.cardinal(minute.toLong())
            else -> words += NumberWords.cardinal(minute.toLong())
        }
        words += meridiem(half)
        say(match.value, words)
        if (match.value.endsWith('.') && sentenceEndsAfter(match)) pause('.')
        return true
    }

    private fun hourOfDay(match: MatchResult): Boolean {
        val hour = match.groupValues[1].toInt()
        if (hour !in 1..12) return false
        val half = match.groupValues[2].lowercase(Locale.ROOT)
        say(match.value, NumberWords.cardinal(hour.toLong()) + meridiem(half))
        if (match.value.endsWith('.') && sentenceEndsAfter(match)) pause('.')
        return true
    }

    /** "a m" is spelled, since "am" is the verb; the dictionary says "pm" as two letters. */
    private fun meridiem(half: String): List<String> = when (half) {
        "a" -> listOf("a", "m")
        "p" -> listOf("pm")
        else -> emptyList()
    }

    private fun money(match: MatchResult): Boolean {
        val (sign, symbol, grouped, fraction, scale) = match.destructured
        if (sign.isNotEmpty() && !mayBeNegative(match)) return false
        val unit = CURRENCIES.getValue(symbol[0])
        val whole = grouped.replace(",", "")
        val one = whole.trimStart('0') == "1"
        val words = mutableListOf<String>()
        if (sign.isNotEmpty()) words += "minus"
        if (scale.isNotEmpty()) {
            words += number(whole, fraction)
            words += SCALE_WORDS[scale.lowercase(Locale.ROOT)] ?: scale.lowercase(Locale.ROOT)
            words += unit.many
        } else if (fraction.isEmpty()) {
            words += number(whole, fraction)
            words += if (one) unit.one else unit.many
        } else if (unit.small != null && fraction.length <= 2) {
            val small = fraction.padEnd(2, '0').toLong()
            val noWhole = whole.all { it == '0' } && small > 0
            if (!noWhole) {
                words += number(whole, "")
                words += if (one) unit.one else unit.many
            }
            if (small > 0) {
                if (!noWhole) words += "and"
                words += NumberWords.cardinal(small)
                words += if (small == 1L) unit.small.first else unit.small.second
            }
        } else {
            words += number(whole, fraction)
            words += unit.many
        }
        return say(match.value, words)
    }

    private fun number(whole: String, fraction: String): List<String> {
        val long = whole.toLongOrNull()?.takeIf { it <= NumberWords.LARGEST }
        val words = if (long != null) NumberWords.cardinal(long) else NumberWords.digits(whole)
        return if (fraction.isEmpty()) words else words + "point" + NumberWords.digits(fraction)
    }

    /** Phone numbers and other long runs of digits are read digit by digit, group by group. */
    private fun phone(match: MatchResult): Boolean {
        if (after(match)?.isLetter() == true) return false
        val groups = DIGITS.findAll(match.value).map { it.value }.toList()
        val digits = groups.sumOf { it.length }
        val international = match.value.startsWith('+')
        val decimal = groups.size == 2 && DECIMAL.matches(match.value)
        if (decimal || digits < if (international) SHORTEST_INTERNATIONAL else SHORTEST_PHONE) return false
        if (international) say(match.value, listOf("plus"))
        groups.forEachIndexed { index, group ->
            if (index > 0) pause(',')
            say(match.value, NumberWords.digits(group))
        }
        return true
    }

    private fun version(match: MatchResult): Boolean {
        val words = match.value.split('.').map { number(it, "") }
        return say(match.value, words.reduce { all, next -> all + "point" + next })
    }

    private fun ordinal(match: MatchResult): Boolean {
        val value = match.groupValues[1].replace(",", "").toLongOrNull()
        if (value == null || value > NumberWords.LARGEST) return unreadable(match)
        return say(match.value, NumberWords.ordinal(value))
    }

    private fun decade(match: MatchResult): Boolean {
        val digits = match.groupValues[1]
        if (!digits.endsWith('0')) return false
        val value = digits.toInt()
        val words = if (digits.length == 4) NumberWords.year(value) else NumberWords.cardinal(value.toLong())
        return say(match.value, NumberWords.plural(words))
    }

    private fun plainNumber(match: MatchResult): Boolean {
        val (sign, grouped, fraction, suffix) = match.destructured
        if (sign.isNotEmpty() && !mayBeNegative(match)) return false
        val whole = grouped.replace(",", "")
        val bare = fraction.isEmpty() && suffix.isEmpty() && ',' !in grouped
        val previous = (parts.lastOrNull() as? SpeechPart.Spoken)?.words?.last()
        val words = mutableListOf<String>()
        if (sign.isNotEmpty()) words += "minus"
        words += when {
            // A code, such as 007, or a number to be dialled.
            fraction.isEmpty() && whole.length > 1 && whole.startsWith('0') -> NumberWords.digits(whole)

            bare && whole.length >= 3 && previous in DIALLED_AFTER -> NumberWords.digits(whole)

            bare && sign.isEmpty() && whole.length == 4 && isYear(whole.toInt()) -> NumberWords.year(whole.toInt())

            else -> number(whole, fraction)
        }
        val one = whole == "1" && fraction.isEmpty()
        val unit = suffix.trim()
        when {
            unit.isEmpty() -> Unit

            unit == "%" -> words += "percent"

            unit == "\u20AC" -> words += if (one) "euro" else "euros"

            unit.startsWith('\u00B0') -> {
                words += if (one) "degree" else "degrees"
                when (unit.last().lowercaseChar()) {
                    'c' -> words += "celsius"
                    'f' -> words += "fahrenheit"
                }
            }

            else -> words += UNITS.getValue(unit).let { if (one) it.first else it.second }.split(' ')
        }
        return say(match.value, words)
    }

    private fun isYear(value: Int) = value in 1100..1999 || value in 2000..2099

    private fun abbreviation(match: MatchResult): Boolean {
        val short = match.groupValues[1].lowercase(Locale.ROOT)
        val words = when {
            short == "dr" -> if (nameFollows(match)) "doctor" else "drive"
            short == "st" -> if (nameFollows(match)) "saint" else "street"
            else -> ABBREVIATIONS.getValue(short)
        }
        say(match.value, words.split(' '))
        val mayEnd = short in MAY_END_A_SENTENCE || words == "drive" || words == "street"
        if (mayEnd && match.value.endsWith('.') && sentenceEndsAfter(match)) pause('.')
        return true
    }

    private fun month(match: MatchResult) = say(match, MONTHS.getValue(match.groupValues[1]))

    private fun initials(match: MatchResult): Boolean {
        say(match.value, match.value.filter { it != '.' }.map { it.toString().lowercase(Locale.ROOT) })
        if (!match.value.all { it == '.' || it in 'A'..'Z' || it in 'a'..'z' }) {
            parts[parts.lastIndex] = SpeechPart.Unreadable(match.value)
        }
        if (sentenceEndsAfter(match)) pause('.')
        return true
    }

    private fun domain(match: MatchResult) = say(match.value, spellAddress(match.value))

    /** An email or web address: its words, with the marks between them named. */
    private fun spellAddress(address: String): List<String> = ADDRESS_PIECES.findAll(address).flatMap { piece ->
        val value = piece.value
        when {
            value[0].isDigit() -> NumberWords.digits(value)
            value[0].isLetter() -> listOf(value.lowercase(Locale.ROOT))
            else -> listOf(ADDRESS_MARKS.getValue(value[0]))
        }
    }.toList()

    /** Letters and digits together: a code in capitals is spelled, anything else is unreadable. */
    private fun mixed(match: MatchResult): Boolean {
        val code = match.value
        val spellable = code.length <= LONGEST_CODE && code.all { it in 'A'..'Z' || it in '0'..'9' }
        if (!spellable) return unreadable(match)
        return say(
            code,
            code.flatMap {
                if (it.isDigit()) NumberWords.digits(it.toString()) else listOf(it.lowercaseChar().toString())
            },
        )
    }

    private fun word(match: MatchResult): Boolean {
        val written = match.value.removeSuffix("'")
        val lower = written.lowercase(Locale.ROOT)
        if (!PLAIN_WORD.matches(lower)) return unreadable(match)
        val capitals = written.length in 2..5 && written.all { it in 'A'..'Z' }
        val words = when {
            written == "OK" -> listOf("okay")
            capitals && (written in SPELLED || written.none { it in "AEIOUY" }) -> lower.map { it.toString() }
            else -> listOf(lower)
        }
        return say(written, words)
    }

    private fun dash(match: MatchResult): Boolean {
        val previous = before(match)
        val next = after(match)
        val spaced = previous?.isWhitespace() != false && next?.isWhitespace() != false
        return when {
            // "$5-$10" would be read as two amounts with the "to" lost.
            previous?.isDigit() == true && next != null && (next.isDigit() || next in CURRENCIES) -> unreadable(match)

            match.value != "-" || spaced -> pause(',')

            // A hyphen inside a word only parts it.
            else -> true
        }
    }

    private fun slash(match: MatchResult): Boolean =
        if (before(match)?.isLetter() == true && after(match)?.isLetter() == true) true else unreadable(match)

    private fun symbol(match: MatchResult): Boolean {
        val mark = match.value[0]
        if (mark == '#') return say(match, if (after(match)?.isDigit() == true) "number" else "hash")
        return say(match, SYMBOLS.getValue(mark))
    }

    private class Rule(val pattern: Regex, val apply: Reading.(MatchResult) -> Boolean)

    private class Currency(val one: String, val many: String, val small: Pair<String, String>?)

    private companion object {
        const val SENTENCE_ENDS = ".!?"
        const val SHORTEST_PHONE = 7
        const val SHORTEST_INTERNATIONAL = 5
        const val LONGEST_CODE = 12

        /** Neither a letter nor a digit follows. */
        const val END = "(?![\\p{L}0-9])"

        /** A whole number, perhaps with commas between its thousands. */
        const val WHOLE = "(?>[0-9]{1,3}(?:,[0-9]{3})+(?![0-9])|[0-9]+)"

        /** "am", "a.m." or "p.m", after the first letter. */
        const val M = "(?:\\.m\\.|\\.?[mM](?!\\p{L}))"

        val NEW_SENTENCE = Regex("\\s+\\p{Lu}")
        val CAPITALIZED = Regex("\\s+(\\p{Lu}[\\p{L}']*)")
        val DIGITS = Regex("[0-9]+")
        val DECIMAL = Regex("[0-9]+\\.[0-9]+")
        val PLAIN_WORD = Regex("[a-z]+(?:'[a-z]+)*")
        val ADDRESS_PIECES = Regex("[A-Za-z]+|[0-9]+|[.@_+-]")
        val ADDRESS_MARKS = mapOf('.' to "dot", '@' to "at", '_' to "underscore", '-' to "dash", '+' to "plus")

        val CURRENCIES = mapOf(
            '$' to Currency("dollar", "dollars", "cent" to "cents"),
            '\u00A3' to Currency("pound", "pounds", "penny" to "pence"),
            '\u20AC' to Currency("euro", "euros", "cent" to "cents"),
            '\u00A5' to Currency("yen", "yen", null),
        )
        val SCALE_WORDS = mapOf("k" to "thousand", "m" to "million", "b" to "billion", "bn" to "billion")
        val UNITS = mapOf(
            "km/h" to ("kilometer per hour" to "kilometers per hour"),
            "mph" to ("mile per hour" to "miles per hour"),
            "km" to ("kilometer" to "kilometers"),
            "cm" to ("centimeter" to "centimeters"),
            "mi" to ("mile" to "miles"),
            "kg" to ("kilogram" to "kilograms"),
            "lb" to ("pound" to "pounds"),
            "lbs" to ("pound" to "pounds"),
            "ft" to ("foot" to "feet"),
            "min" to ("minute" to "minutes"),
            "mins" to ("minute" to "minutes"),
            "hr" to ("hour" to "hours"),
            "hrs" to ("hour" to "hours"),
            "sec" to ("second" to "seconds"),
            "secs" to ("second" to "seconds"),
        )
        val ABBREVIATIONS = mapOf(
            "mr" to "mister",
            "mrs" to "mrs",
            "ms" to "ms",
            "prof" to "professor",
            "mt" to "mount",
            "ave" to "avenue",
            "blvd" to "boulevard",
            "rd" to "road",
            "apt" to "apartment",
            "jr" to "junior",
            "sr" to "senior",
            "vs" to "versus",
            "etc" to "etc",
            "e.g" to "for example",
            "i.e" to "that is",
            "approx" to "approximately",
            "appt" to "appointment",
            "ext" to "extension",
            "no" to "number",
        )
        val MAY_END_A_SENTENCE = setOf("ave", "blvd", "rd", "apt", "jr", "sr", "etc", "appt")
        val MONTHS = mapOf(
            "Jan" to "january",
            "Feb" to "february",
            "Mar" to "march",
            "Apr" to "april",
            "Aug" to "august",
            "Sept" to "september",
            "Sep" to "september",
            "Oct" to "october",
            "Nov" to "november",
            "Dec" to "december",
        )

        /** Capitalized words after "St." or "Dr." that start a sentence rather than name someone. */
        val SENTENCE_STARTERS = setOf(
            "And", "But", "Call", "Can", "I", "I'm", "I'll", "If", "Is", "It", "My", "Or", "Please",
            "Thanks", "The", "Then", "We", "You",
        )

        /** After these words a number is one to dial or type, so it is read digit by digit. */
        val DIALLED_AFTER = setOf("call", "code", "dial", "extension", "number", "pin", "press", "text")

        /** Said letter by letter when written in capitals, although they have vowels. */
        val SPELLED = setOf("AI", "ATM", "ETA", "EU", "FBI", "ID", "IRS", "UK", "UPS", "USA")

        val SYMBOLS = mapOf(
            '&' to "and",
            '+' to "plus",
            '=' to "equals",
            '@' to "at",
            '*' to "star",
            '%' to "percent",
            '\u00B0' to "degrees",
            '$' to "dollars",
            '\u00A3' to "pounds",
            '\u20AC' to "euros",
        )

        /** In order: where two rules could fit, the first one is right. */
        val RULES = listOf(
            // Web addresses with a path are not worth reading out.
            Rule(Regex("(?i)(?:https?://|www\\.)\\S*[^\\s.,;:!?)\"']")) { unreadable(it) },
            Rule(Regex("[A-Za-z0-9._+-]*[A-Za-z0-9]@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)+"), Reading::email),
            Rule(Regex("24/7(?![0-9/])")) { say(it, "twenty", "four", "seven") },
            // Dates and fractions can be meant in several ways, so they are not guessed at.
            Rule(Regex("[0-9]{4}-[0-9]{1,2}-[0-9]{1,2}(?![0-9])|[0-9]+(?:/[0-9]+)+")) { unreadable(it) },
            Rule(Regex("[0-9]+(?::[0-9]+){2,}")) { unreadable(it) },
            Rule(Regex("([0-9]{1,2}):([0-9]{2})(?:\\s?([aApP])$M)?(?![0-9:])"), Reading::time),
            Rule(Regex("([0-9]{1,2})\\s?([aApP])$M"), Reading::hourOfDay),
            Rule(
                Regex(
                    "(-)?([$\u00A3\u20AC\u00A5])\\s?($WHOLE)(?>(?:\\.([0-9]+))?)" +
                        "(?:\\s?((?i:thousand|million|billion|trillion|bn|k|m|b))(?!\\p{L}))?",
                ),
                Reading::money,
            ),
            Rule(
                Regex(
                    "(?:\\+\\s?)?(?:\\([0-9]{1,5}\\)|[0-9]+)(?:\\s?\\([0-9]{1,5}\\)|(?:-|\\.| - )[0-9]+|" +
                        "\\s?(?<=\\))[0-9]+|\\s[0-9]{2,}(?![0-9:]|\\s?[aApP]$M))*",
                ),
                Reading::phone,
            ),
            Rule(Regex("[0-9]+(?:\\.[0-9]+){2,}$END"), Reading::version),
            // "3-4" may be a range or a score.
            Rule(Regex("[0-9]+(?:\\.[0-9]+)?\\s?-\\s?[0-9]+(?:\\.[0-9]+)?")) { unreadable(it) },
            Rule(Regex("($WHOLE)(?i:st|nd|rd|th)$END"), Reading::ordinal),
            Rule(Regex("([0-9]{4}|[0-9]{2})'?s$END"), Reading::decade),
            Rule(
                Regex(
                    "(-)?($WHOLE)(?>(?:\\.([0-9]+))?)(\\s?%|\\s?\u00B0\\s?(?:[CFcf](?!\\p{L}))?|\\s?\u20AC|" +
                        "\\s?(?:km/h|mph|km|cm|mi|kg|lbs|lb|ft|mins|min|hrs|hr|secs|sec)$END)?$END",
                ),
                Reading::plainNumber,
            ),
            Rule(Regex("(Jan|Feb|Mar|Apr|Aug|Sept|Sep|Oct|Nov|Dec)\\.?(?=\\s[0-9])"), Reading::month),
            Rule(Regex("(?i)(no)\\.(?=\\s?[0-9])"), Reading::abbreviation),
            Rule(Regex("(?i)(ext)\\.?(?=\\s?[0-9])"), Reading::abbreviation),
            Rule(
                Regex("(?i)(mrs|mr|ms|dr|prof|st|mt|ave|blvd|rd|apt|jr|sr|vs|etc|e\\.g|i\\.e|approx|appt|ext)\\."),
                Reading::abbreviation,
            ),
            Rule(Regex("(?i)([ap])\\.m\\.")) {
                say(it.value, meridiem(it.groupValues[1].lowercase(Locale.ROOT)))
                if (sentenceEndsAfter(it)) pause('.')
                true
            },
            Rule(Regex("(?:\\p{L}\\.){2,}(?!\\p{L})"), Reading::initials),
            Rule(
                Regex(
                    "[A-Za-z][A-Za-z0-9-]*(?:\\.[A-Za-z0-9-]+)*\\.(?:com|org|net|edu|gov|io|uk|us|co)$END",
                ),
                Reading::domain,
            ),
            Rule(Regex("\\p{L}*[0-9][\\p{L}0-9]*(?:\\.[\\p{L}0-9]+)*"), Reading::mixed),
            Rule(Regex("\\p{L}+(?:'\\p{L}+)*'?"), Reading::word),
            Rule(Regex("\\.+|[,;:]")) { pause(it.value[0]) },
            Rule(Regex("[!?]+")) { pause(it.value[0]) },
            Rule(Regex("-+|\u2014"), Reading::dash),
            Rule(Regex("[()\\[\\]\\{\\}]")) { pause(',') },
            // Quotation marks are not spoken.
            Rule(Regex("[\"'`\u00AB\u00BB]")) { true },
            Rule(Regex("/"), Reading::slash),
            Rule(Regex("[&+=@#*%\u00B0$\u00A3\u20AC]"), Reading::symbol),
        )
    }
}
