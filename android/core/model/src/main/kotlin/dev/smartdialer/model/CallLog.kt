package dev.smartdialer.model

import java.time.Duration
import java.time.Instant

/** What happened to a call in the history. */
enum class CallKind { Incoming, Outgoing, Missed, Rejected, Blocked, Screened }

/** What the carrier said about whether the caller's number is genuine. */
enum class CallerVerification { NotChecked, Passed, Failed }

/** The saved place a call was made at. It keeps the name, so it still reads after the place is gone. */
data class PlaceTag(val place: PlaceId, val name: String)

/** One call in the history. */
data class CallEntry(
    val id: CallId,
    val party: Party,
    val kind: CallKind,
    val startedAt: Instant,
    /** Time connected; zero for a call that never connected. */
    val duration: Duration = Duration.ZERO,
    val sim: SimId? = null,
    val place: PlaceTag? = null,
    val verification: CallerVerification = CallerVerification.NotChecked,
    /** False only for a missed call the user has not looked at yet. */
    val seen: Boolean = true,
)
