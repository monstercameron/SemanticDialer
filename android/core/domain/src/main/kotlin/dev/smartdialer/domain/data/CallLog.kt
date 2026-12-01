package dev.smartdialer.domain.data

import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.PlaceTag
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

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

/** What lies past the last call of a [CallPage]. */
enum class HistoryEnd {
    /** There may be older calls: ask again with a larger limit. */
    More,

    /** The history has no older matching call. */
    Complete,

    /** Older calls could not be read, so nothing is known about them. */
    Failed,
}

/** The newest matching calls, and what lies past them. */
data class CallPage(val calls: List<CallEntry>, val end: HistoryEnd)

/** The call history. */
interface CallLogRepository {
    /** The matching calls, newest first. */
    fun calls(filter: CallFilter = CallFilter(), limit: Int): Flow<List<CallEntry>>

    /**
     * At most [limit] matching calls, newest first, saying whether the history goes on. There is no
     * largest limit: a list reaches the oldest call by asking again with a larger one. A source that
     * can fail part way through overrides this, as [calls] cannot say that it did.
     */
    fun page(filter: CallFilter = CallFilter(), limit: Int): Flow<CallPage> = calls(filter, limit).map {
        CallPage(it, if (it.size < limit) HistoryEnd.Complete else HistoryEnd.More)
    }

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
