// Discarding what the app saved about one call. The phone's call history is Android's and is never
// touched: nothing here is given it.

package dev.smartdialer.feature.records.notes

import dev.smartdialer.domain.data.CallNotesRepository
import dev.smartdialer.domain.data.RecordingRepository
import dev.smartdialer.domain.data.TranscriptRepository
import dev.smartdialer.feature.records.common.attempt
import dev.smartdialer.model.CallId
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** A kind of thing saved about a call. */
internal sealed interface DiscardPart {
    /** [count] recordings, or null when it could not be checked how many. */
    data class Recordings(val count: Int?) : DiscardPart

    data object Transcript : DiscardPart

    /** The summary, next steps, the user's notes, and the call's saved page. */
    data object Notes : DiscardPart
}

/**
 * How a discard went, as read back afterwards. [left] is what is still saved, or could not be
 * checked.
 */
internal data class DiscardReport(val call: CallId, val deleted: List<DiscardPart>, val left: List<DiscardPart>) {
    val complete: Boolean get() = left.isEmpty()
}

/**
 * Deletes a call's recordings, transcript, and notes with their summary. The records of why
 * recording was allowed go with the last thing that uses them, which the saved data sees to: one
 * that a message from the call still uses stays with the message.
 */
internal class DiscardCall(
    private val notes: CallNotesRepository,
    private val transcripts: TranscriptRepository,
    private val recordings: RecordingRepository,
) {
    /**
     * Every recording and the transcript are tried, whatever else fails. The notes go last, and
     * only when the rest is gone, so that their page remains for trying again. Once begun it is not
     * cancelled by leaving the page.
     */
    suspend operator fun invoke(call: CallId): DiscardReport = withContext(NonCancellable) {
        val deleted = mutableListOf<DiscardPart>()
        val left = mutableListOf<DiscardPart>()

        // Recordings first: without them, nothing can write more words of the call down.
        val before = read { recordings.forCall(call).first() }
        before?.forEach { attempt { recordings.delete(it.id) } }
        val after = read { recordings.forCall(call).first() }
        val gone = if (before != null && after != null) before.size - after.size else 0
        if (gone > 0) deleted += DiscardPart.Recordings(gone)
        if (after == null || after.isNotEmpty()) left += DiscardPart.Recordings(after?.size)

        val hadWords = read { transcripts.lines(call).first().isNotEmpty() }
        val wordsGone = attempt { transcripts.delete(call) } &&
            read { transcripts.lines(call).first().isEmpty() } == true
        if (!wordsGone) {
            left += DiscardPart.Transcript
        } else if (hadWords == true) {
            deleted += DiscardPart.Transcript
        }

        val notesGone = left.isEmpty() &&
            attempt { notes.delete(call) } &&
            read { notes.notes(call).first() == null } == true
        if (notesGone) deleted += DiscardPart.Notes else left += DiscardPart.Notes

        DiscardReport(call, deleted, left)
    }

    /** What [block] reads, or null when it cannot be read. */
    private suspend fun <T : Any> read(block: suspend () -> T): T? {
        var found: T? = null
        attempt { found = block() }
        return found
    }
}
