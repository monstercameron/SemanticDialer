package dev.smartdialer.ui.format

import java.time.Duration
import java.util.Locale

/** The units a length is worded in. */
enum class DurationField { Hours, Minutes, Seconds }

/** An [amount] of one unit, such as 4 minutes. */
data class DurationPart(val field: DurationField, val amount: Long)

/**
 * The parts of a length that are worth saying, largest first: parts that are zero are left out,
 * except that a length under a second is "0 seconds". Fractions of a second are dropped, and a
 * negative length counts as zero.
 */
fun durationParts(length: Duration): List<DurationPart> {
    val total = length.seconds.coerceAtLeast(0)
    val parts = listOf(
        DurationPart(DurationField.Hours, total / 3600),
        DurationPart(DurationField.Minutes, total / 60 % 60),
        DurationPart(DurationField.Seconds, total % 60),
    ).filter { it.amount > 0 }
    return parts.ifEmpty { listOf(DurationPart(DurationField.Seconds, 0)) }
}

/** Words the parts of a length in one locale, with its plurals. [full] spells the units out. */
fun interface DurationWords {
    fun format(parts: List<DurationPart>, full: Boolean): String
}

/** Lengths of calls and recordings. Screens get one from `rememberDurationFormat()`. */
class DurationFormat(private val locale: Locale, private val words: DurationWords) {
    /** A timer, such as "0:38", "4:12" or "1:02:05", in the digits of the locale. */
    fun clock(length: Duration): String {
        val total = length.seconds.coerceAtLeast(0)
        val hours = total / 3600
        val minutes = total / 60 % 60
        val seconds = total % 60
        val text = if (hours > 0) {
            String.format(locale, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(locale, "%d:%02d", minutes, seconds)
        }
        return isolateLtr(text)
    }

    /** Short words to show, such as "4 min, 12 sec". */
    fun short(length: Duration): String = words.format(durationParts(length), full = false)

    /** Full words for a screen reader, such as "4 minutes, 12 seconds". */
    fun spoken(length: Duration): String = words.format(durationParts(length), full = true)
}
