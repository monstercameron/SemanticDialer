package dev.smartdialer.androiddata.calllog

import android.provider.CallLog.Calls
import dev.smartdialer.androiddata.DataResult
import dev.smartdialer.androiddata.UnavailableReason
import dev.smartdialer.androiddata.WriteResult
import dev.smartdialer.androiddata.contacts.ContactMatcher
import dev.smartdialer.androiddata.contacts.ContactMatching
import dev.smartdialer.androiddata.contacts.mayBeLookupKey
import dev.smartdialer.androiddata.provider.ChangeSignal
import dev.smartdialer.androiddata.provider.ProviderGateway
import dev.smartdialer.androiddata.provider.SELECTION_CHUNK
import dev.smartdialer.androiddata.provider.Table
import dev.smartdialer.androiddata.provider.inClause
import dev.smartdialer.androiddata.valueOrNull
import dev.smartdialer.domain.data.CallFilter
import dev.smartdialer.domain.data.CallLogRepository
import dev.smartdialer.domain.data.CallPage
import dev.smartdialer.domain.data.HistoryEnd
import dev.smartdialer.domain.data.personId
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PlaceTag
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The place each call was tagged with. Android's log has no room for it, so the app keeps it and
 * hands it to the repository.
 */
fun interface CallPlaces {
    /** The tags now and after each change. */
    fun tags(): Flow<Map<CallId, PlaceTag>>

    companion object {
        val None = CallPlaces { flowOf(emptyMap()) }
    }
}

/**
 * The call history in Android's call log. Telecom writes it; this reads it, deletes from it and
 * marks missed calls as seen. It changes by itself while collected.
 *
 * The functions of [CallLogRepository] give or do nothing when the log cannot be used; the ones
 * ending in `Result` or starting with `try` also say why. Without the contacts, calls are listed
 * with their numbers only.
 */
class AndroidCallLogRepository internal constructor(
    private val gateway: ProviderGateway,
    private val contacts: ContactMatching,
    private val callPlaces: CallPlaces,
    private val dispatchers: AppDispatchers,
) : CallLogRepository,
    AutoCloseable {
    private val signal = ChangeSignal(gateway, Table.Calls, dispatchers.io)

    private data class Inputs(val log: Long, val contacts: Long, val tags: Map<CallId, PlaceTag>)

    private fun inputs(): Flow<Inputs> = combine(
        signal.versions(),
        contacts.changes(),
        callPlaces.tags().onStart { emit(emptyMap()) },
        ::Inputs,
    ).conflate()

    /** At most [limit] matching calls, newest first, read afresh after each change. */
    fun callsResult(filter: CallFilter = CallFilter(), limit: Int): Flow<DataResult<List<CallEntry>>> = inputs()
        .map { inputs ->
            withContext(dispatchers.io) {
                val scan = Scan(filter, inputs)
                val why = extend(scan, limit)
                if (why == null) DataResult.Ready(scan.found.toList()) else DataResult.Unavailable(why)
            }
        }
        .distinctUntilChanged()

    override fun calls(filter: CallFilter, limit: Int): Flow<List<CallEntry>> =
        callsResult(filter, limit).map { it.valueOrNull().orEmpty() }.distinctUntilChanged()

    /**
     * The same calls for a list that grows. While nothing has changed, asking with a larger limit
     * reads on from where the last page stopped. A failure keeps what was read and says so.
     */
    override fun page(filter: CallFilter, limit: Int): Flow<CallPage> = inputs()
        .map { inputs -> withContext(dispatchers.io) { grow(filter, limit, inputs) } }
        .distinctUntilChanged()

    /** How far the matching calls of one filter have been read, as things were at [inputs]. */
    private class Scan(val filter: CallFilter, val inputs: Inputs) {
        val found = ArrayList<CallEntry>()

        /** Where to read on, or null to start at the newest call. */
        var after: CallCursor? = null

        /** The log has no older row. */
        var ended = false
    }

    private val paging = Mutex()

    /** The scans a growing list goes on with, the least lately used first. */
    private val scans = LinkedHashMap<CallFilter, Scan>()

    private suspend fun grow(filter: CallFilter, limit: Int, inputs: Inputs): CallPage = paging.withLock {
        val kept = scans.remove(filter)
        // Only for reading further: any other request reads the log again, in case word of a change
        // has not arrived yet.
        val scan = kept?.takeIf { it.inputs == inputs && limit > it.found.size && signal.watch() }
            ?: Scan(filter, inputs)
        scans[filter] = scan
        while (scans.size > KEPT_SCANS) scans.remove(scans.keys.first())
        val why = extend(scan, limit)
        val end = when {
            why != null -> HistoryEnd.Failed
            scan.ended -> HistoryEnd.Complete
            else -> HistoryEnd.More
        }
        CallPage(scan.found.take(limit.coerceAtLeast(0)), end)
    }

    /** Reads on until [scan] holds [wanted] calls or the log ends. Null, or why reading stopped. */
    private suspend fun extend(scan: Scan, wanted: Int): UnavailableReason? {
        gateway.blocker(Table.Calls)?.let { return it }
        val filter = scan.filter
        val tags = scan.inputs.tags
        if (filter.place != null && tags.values.none { it.place == filter.place }) scan.ended = true
        if (scan.ended || scan.found.size >= wanted) return null
        val matcher = contacts.matcher()
        val filtered = filter.contactsOnly || filter.place != null || filter.person != null
        val pageSize = if (filtered) CALL_PAGE else minOf(wanted - scan.found.size, CALL_PAGE)
        // Pre-filter by number suffix when querying one person so non-matching rows never trigger
        // PhoneLookup IPC queries inside matcher.personFor().
        val personEndings = filter.person?.let { matcher.numbersFor(it) }
            ?.map { it.normalized().raw.takeLast(7) }
            ?.filter { it.isNotEmpty() }
            ?.takeIf { it.isNotEmpty() }
            ?.toSet()
        val read = read(filter.kinds, pageSize, scan.after) { row ->
            if (personEndings != null) {
                val raw = row.shownNumber()?.normalized()?.raw
                if (raw == null || personEndings.none { raw.endsWith(it) || it.endsWith(raw) }) {
                    scan.after = CallCursor(row.date, row.rowId)
                    return@read true
                }
            }
            val entry = row.entry(matcher::personFor, tags)
            if (filter.includes(entry)) scan.found.add(entry)
            scan.after = CallCursor(row.date, row.rowId)
            scan.found.size < wanted
        }
        return when (read) {
            is DataResult.Ready -> {
                scan.ended = read.value
                null
            }

            is DataResult.Unavailable -> read.reason
        }
    }

    // The kinds are already chosen by the query.
    private fun CallFilter.includes(entry: CallEntry): Boolean =
        (!contactsOnly || (entry.party as? Party.Known)?.person != null) &&
            (place == null || entry.place?.place == place) &&
            (person == null || entry.party.personId == person)

    /**
     * Gives [visit] the rows of these [kinds] older than [after], newest first, a page at a time,
     * until it says no. True when the log has no further row.
     */
    private suspend fun read(
        kinds: Set<CallKind>,
        pageSize: Int,
        after: CallCursor?,
        visit: (CallRow) -> Boolean,
    ): DataResult<Boolean> {
        // A row is given once, even should a provider repeat it.
        val seen = HashSet<Long>()
        var from = after
        while (true) {
            currentCoroutineContext().ensureActive()
            val query = callsQuery(kinds, pageSize, from) ?: return DataResult.Ready(true)
            val page = when (val answer = gateway.read(query, ::callRow)) {
                is DataResult.Ready -> answer.value
                is DataResult.Unavailable -> return answer
            }
            val fresh = page.filter { seen.add(it.rowId) }
            val last = page.size < pageSize || fresh.isEmpty()
            fresh.forEachIndexed { index, row ->
                if (!visit(row)) return DataResult.Ready(last && index == fresh.lastIndex)
            }
            if (last) return DataResult.Ready(true)
            from = fresh.last().let { CallCursor(it.date, it.rowId) }
        }
    }

    /** The rows of the calls with these ids that are still in the log. */
    private fun rows(ids: Set<CallId>): DataResult<List<CallRow>> {
        gateway.blocker(Table.Calls)?.let { return DataResult.Unavailable(it) }
        val times = ids.mapNotNull(::startOf).distinct()
        val found = mutableListOf<CallRow>()
        for (chunk in times.chunked(SELECTION_CHUNK)) {
            when (val read = gateway.read(callsAtQuery(chunk), ::callRow)) {
                is DataResult.Ready -> found += read.value.filter { it.callId in ids }
                is DataResult.Unavailable -> return read
            }
        }
        return DataResult.Ready(found)
    }

    fun callResult(id: CallId): Flow<DataResult<CallEntry?>> = inputs()
        .map { inputs ->
            withContext(dispatchers.io) {
                when (val read = rows(setOf(id))) {
                    is DataResult.Ready -> {
                        val matcher = contacts.matcher()
                        DataResult.Ready(read.value.firstOrNull()?.entry(matcher::personFor, inputs.tags))
                    }

                    is DataResult.Unavailable -> read
                }
            }
        }
        .distinctUntilChanged()

    override fun call(id: CallId): Flow<CallEntry?> = callResult(id).map { it.valueOrNull() }.distinctUntilChanged()

    override fun places(): Flow<List<PlaceTag>> = combine(signal.versions(), callPlaces.tags()) { _, tags -> tags }
        .conflate()
        .map { tags ->
            withContext(dispatchers.io) {
                rows(tags.keys).valueOrNull().orEmpty()
                    .sortedByDescending { it.date }
                    .mapNotNull { tags[it.callId] }
                    .distinctBy { it.place }
            }
        }
        .distinctUntilChanged()

    override suspend fun delete(ids: Set<CallId>) {
        tryDelete(ids)
    }

    /** Removes calls from Android's log. */
    suspend fun tryDelete(ids: Set<CallId>): WriteResult = withContext(dispatchers.io) {
        gateway.blocker(Table.Calls, write = true)?.let { return@withContext WriteResult.Unavailable(it) }
        when (val read = rows(ids)) {
            is DataResult.Ready -> deleteRows(read.value.map { it.rowId })
            is DataResult.Unavailable -> WriteResult.Unavailable(read.reason)
        }
    }

    override suspend fun deleteHistory(person: PersonId) {
        tryDeleteHistory(person)
    }

    /** Removes every call with [person]. A contact's calls cannot be found without the contacts. */
    suspend fun tryDeleteHistory(person: PersonId): WriteResult = withContext(dispatchers.io) {
        gateway.blocker(Table.Calls, write = true)?.let { return@withContext WriteResult.Unavailable(it) }
        val matcher: ContactMatcher = contacts.matcher()
        val unmatched = matcher.unavailable
        if (unmatched != null && mayBeLookupKey(person)) return@withContext WriteResult.Unavailable(unmatched)
        // All are found before any is deleted, so that deleting does not shift the pages.
        val theirs = mutableListOf<Long>()
        val read = read(emptySet(), CALL_PAGE, after = null) { row ->
            if (row.entry(matcher::personFor, emptyMap()).party.personId == person) theirs.add(row.rowId)
            true
        }
        when (read) {
            is DataResult.Ready -> deleteRows(theirs)
            is DataResult.Unavailable -> WriteResult.Unavailable(read.reason)
        }
    }

    private fun deleteRows(rowIds: List<Long>): WriteResult = inChunks(rowIds) { selection, args ->
        gateway.delete(Table.Calls, selection, args)
    }

    override suspend fun markSeen(ids: Set<CallId>) {
        tryMarkSeen(ids)
    }

    /** Marks calls as looked at, so that Android no longer counts them as new. */
    suspend fun tryMarkSeen(ids: Set<CallId>): WriteResult = withContext(dispatchers.io) {
        gateway.blocker(Table.Calls, write = true)?.let { return@withContext WriteResult.Unavailable(it) }
        val found = when (val read = rows(ids)) {
            is DataResult.Ready -> read.value
            is DataResult.Unavailable -> return@withContext WriteResult.Unavailable(read.reason)
        }
        val unseen = found.filter { it.isNew || !it.isRead }.map { it.rowId }
        inChunks(unseen) { selection, args ->
            gateway.update(Table.Calls, mapOf(Calls.NEW to 0, Calls.IS_READ to 1), selection, args)
        }
    }

    private fun inChunks(rowIds: List<Long>, write: (String, List<String>) -> WriteResult): WriteResult {
        var changed = 0
        try {
            for (chunk in rowIds.chunked(SELECTION_CHUNK)) {
                when (val result = write(inClause(Calls._ID, chunk.size), chunk.map(Long::toString))) {
                    is WriteResult.Done -> changed += result.changed
                    is WriteResult.Unavailable -> return result
                }
            }
        } finally {
            if (changed > 0) signal.changed()
        }
        return WriteResult.Done(changed)
    }

    /** Reads the log again, for after a permission was granted. */
    fun refresh() = signal.refresh()

    override fun close() = signal.close()

    private companion object {
        /** Enough for Home and a person's history with room to spare. */
        const val KEPT_SCANS = 4
    }
}
