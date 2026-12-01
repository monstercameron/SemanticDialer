package dev.smartdialer.domain.platform

import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** The only way to read the time, so that tests can control it. */
interface TimeSource {
    /** The wall clock time. It jumps when the user or the network changes the clock. */
    fun now(): Instant

    /**
     * Time that only moves forward, for measuring how long something took. It counts from an
     * arbitrary point, so only the difference between two readings means anything.
     */
    fun elapsed(): Duration

    /** The phone's current time zone. */
    fun zone(): ZoneId
}

/**
 * The system's clock and time zone, for real use. [elapsedNanos] must never go backwards. The
 * default stops while some devices sleep, so the app should pass Android's elapsed realtime.
 */
class SystemTimeSource(private val elapsedNanos: () -> Long = System::nanoTime) : TimeSource {
    override fun now(): Instant = Instant.now()

    override fun elapsed(): Duration = Duration.ofNanos(elapsedNanos())

    override fun zone(): ZoneId = ZoneId.systemDefault()
}
