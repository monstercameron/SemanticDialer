package dev.smartdialer.feature.records.notes

import androidx.compose.runtime.Immutable
import dev.smartdialer.domain.recording.RecordingRegions
import dev.smartdialer.feature.records.common.Who
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallNotes
import dev.smartdialer.model.ConsentBasis
import dev.smartdialer.model.ConsentRule
import dev.smartdialer.model.ConsentSide
import dev.smartdialer.model.Recording
import dev.smartdialer.model.RegionCode
import dev.smartdialer.model.TranscriptLine
import java.time.Duration

/** What the Call notes page shows once it has been read. */
internal sealed interface NotesShown {
    /**
     * There are no notes to show. [call] is the call asked for, or null when no call has notes at
     * all. [canStart] is true when the call is in the history, so notes can be started for it.
     * Another call's notes are never shown in place of a missing one.
     */
    data class Missing(val call: CallId?, val canStart: Boolean = false) : NotesShown

    /** One call's notes and everything shown with them. */
    @Immutable
    data class Call(
        val notes: CallNotes,
        val who: Who,
        val lines: List<TranscriptLine>,
        /** The saved audio, or null when there is none. */
        val recording: Recording?,
        /** There is something to play: saved audio, or the pretend audio of a sample call. */
        val playable: Boolean,
        val tagging: Boolean,
        /** The regions to show under "Where and consent", worked out when notes have none. */
        val sides: List<ConsentSide>,
    ) : NotesShown {
        val id: CallId get() = notes.id

        /** The summary or the transcript differs from how it was first made. */
        val edited: Boolean get() = notes.summaryEdited || lines.any { it.correction != null }

        /** The call was saved as sound, or allowed to be, so both sides are in it. */
        val recorded: Boolean get() = recording != null || notes.consent.isNotEmpty()

        /** The time in the call at which the audio begins. */
        val audioStart: Duration
            get() = recording?.let { Duration.between(notes.call.startedAt, it.startedAt) }
                ?.takeUnless { it.isNegative } ?: Duration.ZERO

        val audioLength: Duration get() = recording?.duration ?: notes.call.duration

        /** The line being spoken [at] this time in the call, or null before the first. */
        fun lineAt(at: Duration): TranscriptLine? {
            // Lines are in time order, so this stays quick in a very long transcript.
            var low = 0
            var high = lines.size
            while (low < high) {
                val middle = (low + high) ushr 1
                if (lines[middle].at <= at) low = middle + 1 else high = middle
            }
            return lines.getOrNull(low - 1)
        }
    }
}

/**
 * The regions of a sample call, whose records keep none: where the user was, and a guess from the
 * other number. Real notes show only what was recorded at the time.
 */
internal fun sampleSides(yourRegion: RegionCode?, number: String?): List<ConsentSide> {
    val guess = number?.let { RecordingRegions.guessFromNumber(it, listOf(yourRegion)) }
    fun side(basis: ConsentBasis, region: RegionCode?) =
        ConsentSide(basis, region, RecordingRegions.byCode(region)?.rule ?: ConsentRule.Unknown)
    return listOf(side(ConsentBasis.YourPlace, yourRegion), side(ConsentBasis.TheirNumber, guess))
}
