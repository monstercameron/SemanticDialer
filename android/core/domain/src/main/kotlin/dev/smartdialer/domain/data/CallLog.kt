package dev.smartdialer.domain.data

import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.PlaceTag
import kotlinx.coroutines.flow.Flow

/** Which calls to list. Every part that is set must hold. */
data class CallFilter(
    /** The kinds wanted, or empty for every kind. */
    val kinds: Set<CallKind> = emptySet(),
    /** Only calls with someone in the contacts. */
    val contactsOnly: Boolean = false,
    /** Only calls tagged with this place. */
    val place: PlaceId? = null,
    /** Calls with this [person][personId]. */
    val person: PersonId? = null,
)

/** The call history. */
interface CallLogRepository {
    /** The matching calls, newest first. */
    fun calls(filter: CallFilter = CallFilter(), limit: Int): Flow<List<CallEntry>>

    /** One call, or null when there is no call with this id. */
    fun call(id: CallId): Flow<CallEntry?>

    /** Each place that some call is tagged with, once, the most recently used first. */
    fun places(): Flow<List<PlaceTag>>

    /** Removes calls from the history. Notes, recordings and messages stay. */
    suspend fun delete(ids: Set<CallId>)

    /** Removes every call with [person] from the history. */
    suspend fun deleteHistory(person: PersonId)

    /** Marks missed calls as looked at. */
    suspend fun markSeen(ids: Set<CallId>)
}
