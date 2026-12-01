package dev.smartdialer.ui.format

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class CallTimeFormatTest {
    private val newYork = ZoneId.of("America/New_York")
    private val words = CallTimeWords("Today", "Yesterday", "%1\$s, %2\$s")

    /** Stands in for the phone's formatter, with fixed US patterns for the skeletons in use. */
    private val formatter = SkeletonFormatter { skeleton, local ->
        val pattern = mapOf("Hm" to "HH:mm", "hm" to "h:mm a", "MMMd" to "MMM d", "yMMMd" to "MMM d, y")
        DateTimeFormatter.ofPattern(pattern.getValue(skeleton), Locale.US).format(local)
    }

    private fun format(zone: ZoneId = newYork, use24Hour: Boolean = false, words: CallTimeWords = this.words) =
        CallTimeFormat(words, Locale.US, zone, use24Hour, formatter)

    private fun at(text: String) = Instant.parse(text)

    @Test
    fun sortsDatesByCalendarDay() {
        val today = LocalDate.of(2026, 1, 1)
        assertEquals(CallDay.Today, callDay(today, today))
        assertEquals(CallDay.Yesterday, callDay(LocalDate.of(2025, 12, 31), today))
        assertEquals(CallDay.OtherYear, callDay(LocalDate.of(2025, 12, 30), today))
        assertEquals(CallDay.ThisYear, callDay(LocalDate.of(2026, 11, 2), LocalDate.of(2026, 12, 1)))
        // The clock was moved back: a later date is shown as a date.
        assertEquals(CallDay.ThisYear, callDay(LocalDate.of(2026, 1, 2), today))
    }

    @Test
    fun followsThe12Or24HourSetting() {
        val call = at("2026-12-01T19:14:00Z")
        assertEquals("2:14 PM", format().time(call))
        assertEquals("14:14", format(use24Hour = true).time(call))
    }

    @Test
    fun namesTodayAndYesterdayThenGivesDates() {
        val now = at("2026-12-01T17:00:00Z")
        assertEquals("Today", format().day(at("2026-12-01T05:00:00Z"), now))
        assertEquals("Yesterday", format().day(at("2026-12-01T04:59:00Z"), now))
        assertEquals("Nov 24", format().day(at("2026-11-24T17:00:00Z"), now))
        assertEquals("Nov 24, 2025", format().day(at("2025-11-24T17:00:00Z"), now))
    }

    @Test
    fun theDayDependsOnTheTimeZone() {
        val call = at("2026-12-01T03:00:00Z")
        val now = at("2026-12-01T12:00:00Z")
        assertEquals("Yesterday", format().day(call, now))
        assertEquals("Today", format(zone = ZoneId.of("Europe/Paris")).day(call, now))
    }

    @Test
    fun aDayShortenedByTheClockChangeIsStillOneDay() {
        // 8 March 2026 has 23 hours in New York.
        val now = at("2026-03-09T04:30:00Z")
        assertEquals("Yesterday", format().day(at("2026-03-08T04:30:00Z").plusSeconds(3600), now))
    }

    @Test
    fun theTranslationChoosesTheOrderOfDayAndTime() {
        val now = at("2026-12-01T20:00:00Z")
        val call = at("2026-12-01T19:14:00Z")
        assertEquals("Today, 2:14 PM", format().dayAndTime(call, now))
        val reversed = words.copy(dayAndTime = "%2\$s (%1\$s)")
        assertEquals("2:14 PM (Today)", format(words = reversed).dayAndTime(call, now))
    }
}
