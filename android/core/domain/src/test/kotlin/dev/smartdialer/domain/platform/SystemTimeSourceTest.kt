package dev.smartdialer.domain.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

class SystemTimeSourceTest {
    @Test
    fun elapsedFollowsTheGivenCounter() {
        var nanos = -5_000L
        val time = SystemTimeSource { nanos }
        val first = time.elapsed()
        nanos += 2_000_000_000L

        assertEquals(Duration.ofSeconds(2), time.elapsed() - first)
    }

    @Test
    fun defaultElapsedDoesNotGoBackwards() {
        val time = SystemTimeSource()
        val first = time.elapsed()

        assertFalse(time.elapsed() < first)
    }

    @Test
    fun nowIsTheSystemClock() {
        val before = Instant.now()
        val now = SystemTimeSource().now()
        val after = Instant.now()

        assertFalse(now.isBefore(before))
        assertFalse(now.isAfter(after))
    }

    @Test
    fun zoneIsTheSystemZone() {
        assertEquals(ZoneId.systemDefault(), SystemTimeSource().zone())
    }
}
