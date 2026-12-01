package dev.smartdialer.testing.platform

import dev.smartdialer.domain.platform.TimeSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestCoroutineScheduler
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * A clock that runs on the virtual time of [scheduler], so a `delay` in a test also moves this
 * clock. In `runTest`, pass `testScheduler`. It starts at [start] in [zone].
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TestTimeSource(
    /** The virtual time this clock reads. */
    val scheduler: TestCoroutineScheduler = TestCoroutineScheduler(),
    start: Instant = DEFAULT_START,
    private var zone: ZoneId = ZoneOffset.UTC,
) : TimeSource {
    /** The wall clock time when the virtual time was zero. */
    private var origin: Instant = start.minus(elapsed())

    override fun now(): Instant = origin.plus(elapsed())

    override fun elapsed(): Duration = Duration.ofMillis(scheduler.currentTime)

    override fun zone(): ZoneId = zone

    /** Moves virtual time on by [duration] and runs everything due by then. Whole milliseconds only. */
    fun advanceBy(duration: Duration) {
        require(!duration.isNegative) { "Time cannot go backwards: $duration" }
        require(duration.nano % NANOS_PER_MILLI == 0) { "Virtual time counts whole milliseconds: $duration" }
        scheduler.advanceTimeBy(duration.toMillis())
        scheduler.runCurrent()
    }

    /** Sets the wall clock, as a user or the network can. [elapsed] does not change. */
    fun setNow(now: Instant) {
        origin = now.minus(elapsed())
    }

    /** Changes the time zone, as travelling does. */
    fun setZone(zone: ZoneId) {
        this.zone = zone
    }

    companion object {
        /** Where the clock starts unless told otherwise: noon UTC on 1 January 2026. */
        val DEFAULT_START: Instant = Instant.parse("2026-01-01T12:00:00Z")

        private const val NANOS_PER_MILLI = 1_000_000
    }
}
