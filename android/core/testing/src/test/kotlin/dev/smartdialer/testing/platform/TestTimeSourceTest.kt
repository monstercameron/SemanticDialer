package dev.smartdialer.testing.platform

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class TestTimeSourceTest {
    private val start = Instant.parse("2026-03-04T05:06:07Z")

    @Test
    fun startsWhereToldInUtc() {
        val time = TestTimeSource(start = start)

        assertEquals(start, time.now())
        assertEquals(Duration.ZERO, time.elapsed())
        assertEquals(ZoneOffset.UTC, time.zone())
    }

    @Test
    fun hasAFixedDefaultStart() {
        assertEquals(TestTimeSource.DEFAULT_START, TestTimeSource().now())
    }

    @Test
    fun followsDelaysInVirtualTime() = runTest {
        val time = TestTimeSource(testScheduler, start)

        delay(90_000)

        assertEquals(start.plusSeconds(90), time.now())
        assertEquals(Duration.ofSeconds(90), time.elapsed())
    }

    @Test
    fun startsAtTheGivenTimeEvenIfVirtualTimeHasMoved() = runTest {
        delay(5_000)
        val time = TestTimeSource(testScheduler, start)

        assertEquals(start, time.now())
        assertEquals(Duration.ofSeconds(5), time.elapsed())
    }

    @Test
    fun advancingRunsWhatIsDueIncludingAtTheEnd() = runTest {
        val time = TestTimeSource(testScheduler, start)
        val ran = mutableListOf<Duration>()
        for (millis in listOf(10L, 20L, 21L)) {
            backgroundScope.launch {
                delay(millis)
                ran += time.elapsed()
            }
        }

        time.advanceBy(Duration.ofMillis(20))

        assertEquals(listOf(Duration.ofMillis(10), Duration.ofMillis(20)), ran)
        assertEquals(start.plusMillis(20), time.now())
    }

    @Test
    fun settingTheClockLeavesElapsedTimeAlone() {
        val time = TestTimeSource(start = start)
        time.advanceBy(Duration.ofMinutes(1))
        val earlier = start.minus(Duration.ofDays(1))

        time.setNow(earlier)
        assertEquals(earlier, time.now())
        assertEquals(Duration.ofMinutes(1), time.elapsed())

        time.advanceBy(Duration.ofSeconds(1))
        assertEquals(earlier.plusSeconds(1), time.now())
    }

    @Test
    fun theZoneCanChange() {
        val time = TestTimeSource(zone = ZoneId.of("Europe/Berlin"))
        assertEquals(ZoneId.of("Europe/Berlin"), time.zone())

        time.setZone(ZoneId.of("America/Chicago"))

        assertEquals(ZoneId.of("America/Chicago"), time.zone())
    }

    @Test
    fun refusesToGoBackwardsOrToSplitAMillisecond() {
        val time = TestTimeSource()

        assertThrows(IllegalArgumentException::class.java) { time.advanceBy(Duration.ofMillis(-1)) }
        assertThrows(IllegalArgumentException::class.java) { time.advanceBy(Duration.ofNanos(1)) }
        assertEquals(Duration.ZERO, time.elapsed())
    }
}
