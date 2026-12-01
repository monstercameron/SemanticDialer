package dev.smartdialer.model

import java.time.Duration
import java.time.Instant

/** The recorded audio of one call. It cannot exist without a record of why it was allowed. */
data class Recording(
    val id: RecordingId,
    val call: CallId,
    val startedAt: Instant,
    val duration: Duration,
    val audio: FileRef,
    val consent: ConsentRecord,
    /** False while recording, and after a recording was cut short, such as by the app stopping. */
    val complete: Boolean = true,
)

/**
 * How far outside a recording a moment may lie and still be part of it. Words and notes are timed
 * by clocks that are not exactly the recorder's, and a note's time is rounded to a whole second.
 */
private val SLACK: Duration = Duration.ofSeconds(2)

/** The time in a call that began at [callStart] at which this recording begins. */
fun Recording.startIn(callStart: Instant): Duration =
    Duration.between(callStart, startedAt).coerceAtLeast(Duration.ZERO)

/**
 * The time in the call at which this recording ends, or null while its length is not known, as
 * while it is being made.
 */
fun Recording.endIn(callStart: Instant): Duration? =
    if (duration.isZero && !complete) null else startIn(callStart) + duration

/**
 * Which of one call's recordings, given oldest first, holds the moment [at] in the call that began
 * at [callStart], or null when no saved sound does: before recording began, between two recordings,
 * or where a recording has been deleted. A call can have several recordings, so a time in the call
 * is never assumed to lie in the first.
 */
fun List<Recording>.holding(at: Duration, callStart: Instant): Recording? {
    fun distance(recording: Recording): Duration {
        val start = recording.startIn(callStart)
        val end = recording.endIn(callStart)
        return when {
            at < start -> start - at
            end != null && at > end -> at - end
            else -> Duration.ZERO
        }
    }
    // Of two equally near, the later one.
    return asReversed().minByOrNull(::distance)?.takeIf { distance(it) <= SLACK }
}

/** How long recordings are kept. A null [maxAge] means until the user deletes them. */
enum class Retention(val maxAge: Duration?) {
    Never(null),
    Month(Duration.ofDays(30)),
    Quarter(Duration.ofDays(90)),
    Year(Duration.ofDays(365)),
}

/** Which calls are recorded automatically, where the location rules allow it, and what follows. */
data class RecordingSettings(
    val unknownNumbers: Boolean = true,
    val allContacts: Boolean = false,
    /** People who are always recorded. */
    val selectedPeople: Set<PersonId> = emptySet(),
    val transcribe: Boolean = true,
    val summarize: Boolean = true,
    val retention: Retention = Retention.Never,
)
