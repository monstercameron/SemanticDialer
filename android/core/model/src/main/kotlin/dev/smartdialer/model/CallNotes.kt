package dev.smartdialer.model

import java.time.Duration
import java.time.Instant

/** A saved record's own copy of the call, because Android trims old entries from its call log. */
data class SavedCall(
    val party: Party,
    /** When the call connected, or when it began if it never did. Times within the call count from here. */
    val startedAt: Instant,
    val duration: Duration,
    /** The name shown at the time, if one was known. */
    val name: String? = null,
    val place: PlaceTag? = null,
)

/** Who said a line. [Assistant] is the app speaking for the user. */
enum class Speaker { Me, Them, Assistant }

/** One line of a transcript, said [at] this time from the start of the call. */
data class TranscriptLine(
    val id: LineId,
    val at: Duration,
    val speaker: Speaker,
    /** The wording as first written down. */
    val text: String,
    /** The user's corrected wording. */
    val correction: String? = null,
) {
    /** The wording to show and search. */
    val shownText: String get() = correction ?: text
}

/** What a summarizer makes from a transcript. */
data class CallSummary(val points: List<String>, val nextSteps: List<String> = emptyList())

/** Something to do after a call. */
data class NextStep(val id: StepId, val text: String, val done: Boolean = false)

/** A note about one moment, [at] this time from the start of the call. */
data class TimedNote(val id: NoteId, val at: Duration, val text: String)

/**
 * Everything written about one call. Its transcript lines are kept separately. A call that was not
 * recorded can still have notes.
 */
data class CallNotes(
    val id: CallId,
    val call: SavedCall,
    val summary: List<String> = emptyList(),
    /** The summary as first made, for restoring it. */
    val originalSummary: List<String> = summary,
    val nextSteps: List<NextStep> = emptyList(),
    val note: String = "",
    val timedNotes: List<TimedNote> = emptyList(),
    val highlights: Set<LineId> = emptySet(),
    val tags: List<String> = emptyList(),
    /** One entry for each time recording was allowed to start, oldest first. */
    val consent: List<ConsentRecord> = emptyList(),
) {
    /** The user changed the summary. Transcript corrections are marked on their own lines. */
    val summaryEdited: Boolean get() = summary != originalSummary
}
