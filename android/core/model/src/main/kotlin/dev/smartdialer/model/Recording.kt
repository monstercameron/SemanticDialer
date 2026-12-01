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
