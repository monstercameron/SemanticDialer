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
import dev.smartdialer.model.RecordingId
import dev.smartdialer.model.RegionCode
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.model.endIn
import dev.smartdialer.model.holding
import dev.smartdialer.model.startIn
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
        /** The saved audio of the call, the earliest first. */
        val recordings: List<Recording>,
        /** There is something to play: saved audio, or the pretend audio of a sample call. */
        val playable: Boolean,
        val tagging: Boolean,
        /** The regions to show under "Where and consent", worked out when notes have none. */
        val sides: List<ConsentSide>,
        /** The recording chosen for playing, or null for the first. */
        val selected: RecordingId? = null,
    ) : NotesShown {
        val id: CallId get() = notes.id

        /** The recording being played, or null when there is none. */
        val recording: Recording? get() = recordings.firstOrNull { it.id == selected } ?: recordings.firstOrNull()

        /** The time in the call at which [audio] begins. */
        fun startOf(audio: Recording): Duration = audio.startIn(notes.call.startedAt)

        /** The time in the call at which [audio] ends, or null while it is being made. */
        fun endOf(audio: Recording): Duration? = audio.endIn(notes.call.startedAt)

        /** The recording that holds the moment [at] in the call, or null when no saved sound does. */
        fun recordingAt(at: Duration): Recording? = recordings.holding(at, notes.call.startedAt)

        /** Whether the moment [at] in the call can be heard. A sample call has all of it. */
        fun canPlay(at: Duration): Boolean = playable && (recordings.isEmpty() || recordingAt(at) != null)

        /**
         * The transcript is shown divided by recording: the call has several, or some of its words
         * have no saved sound beside a recording that remains.
         */
        val divided: Boolean by lazy {
            recordings.size > 1 || (recordings.size == 1 && lines.any { recordingAt(it.at) == null })
        }

        /** The transcript by recording, in the order of the call. One unnumbered section if not [divided]. */
        val sections: List<TranscriptSection> by lazy {
            if (divided) {
                transcriptSections(recordings, lines, notes.call.startedAt)
            } else {
                listOf(TranscriptSection(number = null, from = null, to = null, lines = lines))
            }
        }

        /**
         * The numbers, counted from 1, of the finished recordings that have no words while the call
         * has some, so that a summary cannot cover them.
         */
        val unwritten: List<Int> by lazy {
            if (!divided || lines.isEmpty()) {
                emptyList()
            } else {
                sections.filter { it.lines.isEmpty() }
                    .mapNotNull { it.number }
                    .filter { recordings[it - 1].finished }
            }
        }

        /** A recording of this call is still being made. */
        val recordingInProgress: Boolean get() = recordings.any { !it.finished }

        /** The summary or the transcript differs from how it was first made. */
        val edited: Boolean get() = notes.summaryEdited || lines.any { it.correction != null }

        /** The call was saved as sound, or allowed to be, so both sides are in it. */
        val recorded: Boolean get() = recording != null || notes.consent.isNotEmpty()

        /** The time in the call at which the audio begins. */
        val audioStart: Duration get() = recording?.let(::startOf) ?: Duration.ZERO

        val audioLength: Duration get() = recording?.duration ?: notes.call.duration

        /**
         * The line being heard at this [position] of the recording being played, or null when no
         * line of that recording has been reached.
         */
        fun lineHeard(position: Duration): TranscriptLine? = lineAt(position + audioStart)
            ?.takeIf { recordings.isEmpty() || recordingAt(it.at)?.id == recording?.id }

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

/** A recording still being made has no length yet: it is written when the recording ends. */
internal val Recording.finished: Boolean get() = complete || !duration.isZero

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
