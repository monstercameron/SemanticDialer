package dev.smartdialer.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

class ScheduleTest {
    private fun at(hour: Int, minute: Int = 0) = LocalTime.of(hour, minute)

    @Test
    fun aWindowIncludesItsStartButNotItsEnd() {
        val window = TimeWindow(at(9), at(17))

        assertTrue(at(9) in window)
        assertTrue(at(16, 59) in window)
        assertFalse(at(17) in window)
        assertFalse(at(8, 59) in window)
    }

    @Test
    fun aWindowCanRunPastMidnight() {
        val nights = RuleSchedule.Nights

        assertTrue(nights.includes(at(22)))
        assertTrue(nights.includes(LocalTime.MIDNIGHT))
        assertTrue(nights.includes(at(6, 59)))
        assertFalse(nights.includes(at(7)))
        assertFalse(nights.includes(at(21, 59)))
    }

    @Test
    fun alwaysIncludesEveryTime() {
        assertTrue(RuleSchedule.Always.includes(LocalTime.MIN))
        assertTrue(RuleSchedule.Always.includes(LocalTime.MAX))
    }

    @Test
    fun customHoursAreUsed() {
        val lunch = RuleSchedule.Custom(TimeWindow(at(12), at(13)))

        assertTrue(lunch.includes(at(12, 30)))
        assertFalse(lunch.includes(at(13)))
    }

    @Test
    fun anEmptyWindowIsRefused() {
        assertThrows(IllegalArgumentException::class.java) { TimeWindow(at(9), at(9)) }
    }
}
