package dev.smartdialer.domain.data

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

/** The words of recorded calls. */
interface TranscriptRepository {
    /** All lines of one call in time order; lines at the same moment keep the order they arrived. */
    fun lines(id: CallId): Flow<List<TranscriptLine>>

    /**
     * Adds a line. A line with an id the call already has replaces its time, speaker and wording
     * and keeps the user's correction.
     */
    suspend fun append(id: CallId, line: TranscriptLine)

    /** Puts [lines] in place of the whole transcript, corrections included. */
    suspend fun replace(id: CallId, lines: List<TranscriptLine>)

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
