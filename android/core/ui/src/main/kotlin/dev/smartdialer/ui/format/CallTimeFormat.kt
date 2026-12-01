package dev.smartdialer.ui.format

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

/** How far back a call was, in calendar days of the user's time zone. */
enum class CallDay { Today, Yesterday, ThisYear, OtherYear }

/**
 * Where [date] falls seen from [today]. A date after today (the clock was moved) is shown as a
 * date, never as "Today".
 */
fun callDay(date: LocalDate, today: LocalDate): CallDay = when {
    date == today -> CallDay.Today
    date == today.minusDays(1) -> CallDay.Yesterday
    date.year == today.year -> CallDay.ThisYear
    else -> CallDay.OtherYear
}

/**
 * Writes a date or time chosen by an ICU skeleton, such as `MMMd` or `Hm`, in the order, words and
 * digits of one locale.
 */
fun interface SkeletonFormatter {
    fun format(skeleton: String, local: LocalDateTime): String
}

/** The translated words. [dayAndTime] is a format with `%1$s` for the day and `%2$s` for the time. */
data class CallTimeWords(val today: String, val yesterday: String, val dayAndTime: String)

/**
 * Times of calls and messages: "Today", "Yesterday", dates and clock times. The caller passes the
 * current instant, normally from `TimeSource`, so that nothing here reads a clock.
 *
 * Screens get one from `rememberCallTimeFormat()`.
 */
class CallTimeFormat(
    private val words: CallTimeWords,
    private val locale: Locale,
    private val zone: ZoneId,
    private val use24Hour: Boolean,
    private val formatter: SkeletonFormatter,
) {
    /** The clock time, such as "2:14 PM" or "14:14". */
    fun time(at: Instant): String = formatter.format(if (use24Hour) "Hm" else "hm", local(at))

    /** "Today", "Yesterday", "Nov 24", or with the year when it is not this year. */
    fun day(at: Instant, now: Instant): String {
        val local = local(at)
        return when (callDay(local.toLocalDate(), local(now).toLocalDate())) {
            CallDay.Today -> words.today
            CallDay.Yesterday -> words.yesterday
            CallDay.ThisYear -> formatter.format("MMMd", local)
            CallDay.OtherYear -> formatter.format("yMMMd", local)
        }
    }

    /** The day and the clock time, such as "Today, 2:14 PM". */
    fun dayAndTime(at: Instant, now: Instant): String = String.format(locale, words.dayAndTime, day(at, now), time(at))

    private fun local(at: Instant): LocalDateTime = LocalDateTime.ofInstant(at, zone)
}
