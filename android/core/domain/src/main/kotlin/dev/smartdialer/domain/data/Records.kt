package dev.smartdialer.domain.data

import dev.smartdialer.domain.recording.RecordingGrant
import dev.smartdialer.model.CallId
import dev.smartdialer.model.LineId
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.MessageOrigin
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.Recording
import dev.smartdialer.model.RecordingId
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.model.VoiceMessage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow

/**
 * Why words of a call may be saved. Nothing is written down without the notice given where one is
 * needed and the call still up, except from a recording that was made that way.
 */
sealed interface TranscriptProof {
    /**
     * Words heard on a call that may be recorded now. [grant] must be that call's, still active, and
     * one that [keeps][RecordingGrant.keeps].
     */
    data class LiveCall(val grant: RecordingGrant) : TranscriptProof

    /** Words written down from a stored recording of the call, which has its consent record. */
    data class StoredRecording(val recording: RecordingId) : TranscriptProof
}

/** Something heard on a call was to be saved without the permission it needs. */
class NoConsentException(message: String) : IllegalStateException(message)

/**
 * Throws [NoConsentException] unless this allows saving words of [call]. [callOf] gives the call a
 * stored recording belongs to, or null when there is no such recording.
 */
fun TranscriptProof.requireFor(call: CallId, callOf: (RecordingId) -> CallId?) {
    val allowed = when (this) {
        is TranscriptProof.LiveCall -> grant.call == call && grant.isActive && grant.keeps
        is TranscriptProof.StoredRecording -> callOf(recording) == call
    }
    if (!allowed) throw NoConsentException("There is no permission to save words of this call.")
}

/**
 * The words of recorded calls. Saving words takes a [TranscriptProof]; correcting, restoring and
 * removing saved ones takes none.
 */
interface TranscriptRepository {
    /** All lines of one call in time order; lines at the same moment keep the order they arrived. */
    fun lines(id: CallId): Flow<List<TranscriptLine>>

    /** One scan of the lines, in batches with no ordering guarantee. */
    fun lineBatches(id: CallId): Flow<List<TranscriptLine>> = flow {
        lines(id).first().chunked(200).forEach { emit(it) }
    }

    /**
     * Adds a line. A line with an id the call already has replaces its time, speaker and wording
     * and keeps the user's correction. Throws [NoConsentException], saving nothing, unless [proof]
     * allows it.
     */
    suspend fun append(id: CallId, line: TranscriptLine, proof: TranscriptProof)

    /**
     * Puts [lines] in place of the whole transcript, corrections included. Throws
     * [NoConsentException], changing nothing, unless [proof] allows it.
     */
    suspend fun replace(id: CallId, lines: List<TranscriptLine>, proof: TranscriptProof)

    /**
     * Removes only the superseded lines that still match [candidates] and have no correction or
     * highlight. Compares with current lines and notes in the same write, under [proof].
     */
    suspend fun removeSuperseded(id: CallId, candidates: List<TranscriptLine>, proof: TranscriptProof.StoredRecording)

    /**
     * Sets the user's wording of a line. Null, or the wording first written down, removes the
     * correction. Returns false when there is no such line.
     */
    suspend fun correct(id: CallId, line: LineId, text: String?): Boolean

    /** Removes every correction of one call. */
    suspend fun restore(id: CallId)

    /** Removes a call's transcript. */
    suspend fun delete(id: CallId)
}

/**
 * What is known about saved recordings. New recordings are made and saved only through the
 * recording package, which requires consent.
 */
interface RecordingRepository {
    /** Recordings, newest first. */
    fun recordings(limit: Int): Flow<List<Recording>>

    /** The recordings of one call, oldest first. */
    fun forCall(call: CallId): Flow<List<Recording>>

    /**
     * The recordings of these calls, oldest first. A list asks this for the calls it shows, so
     * that it does not read every recording there is.
     */
    fun forCalls(calls: Set<CallId>): Flow<List<Recording>>

    /** Removes a recording and its audio. */
    suspend fun delete(id: RecordingId)
}

/** Which voice messages to list. */
data class MessageFilter(
    /** The origins wanted, or empty for every origin. */
    val origins: Set<MessageOrigin> = emptySet(),
    /** Messages from this [person][personId]. */
    val person: PersonId? = null,
)

/** The messages callers left. */
interface MessageRepository {
    /** The matching messages, newest first. */
    fun messages(filter: MessageFilter = MessageFilter(), limit: Int): Flow<List<VoiceMessage>>

    /** One message, or null when there is no message with this id. */
    fun message(id: MessageId): Flow<VoiceMessage?>

    /** Marks a message as read. */
    suspend fun markRead(id: MessageId)

    /** Removes a message and its audio. */
    suspend fun delete(id: MessageId)
}
