// The call log queries, what their rows mean, and the ids of calls.

package dev.smartdialer.androiddata.calllog

import android.provider.CallLog.Calls
import dev.smartdialer.androiddata.provider.ProviderQuery
import dev.smartdialer.androiddata.provider.Row
import dev.smartdialer.androiddata.provider.Table
import dev.smartdialer.androiddata.provider.inClause
import dev.smartdialer.androiddata.sims.simIdOf
import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.PlaceTag
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant

/** The rows read at a time. */
internal const val CALL_PAGE = 200

private val callColumns = listOf(
    Calls._ID,
    Calls.NUMBER,
    Calls.NUMBER_PRESENTATION,
    Calls.TYPE,
    Calls.DATE,
    Calls.DURATION,
    Calls.NEW,
    Calls.IS_READ,
    Calls.PHONE_ACCOUNT_ID,
    Calls.PHONE_ACCOUNT_COMPONENT_NAME,
)

private val newestFirst = "${Calls.DATE} DESC, ${Calls._ID} DESC"

/** Android's call types that mean [kind]; none for a kind Android does not record. */
internal fun callTypes(kind: CallKind): List<Int> = when (kind) {
    CallKind.Incoming -> listOf(Calls.INCOMING_TYPE, Calls.ANSWERED_EXTERNALLY_TYPE)
    CallKind.Outgoing -> listOf(Calls.OUTGOING_TYPE)
    CallKind.Missed -> listOf(Calls.MISSED_TYPE)
    CallKind.Rejected -> listOf(Calls.REJECTED_TYPE)
    CallKind.Blocked -> listOf(Calls.BLOCKED_TYPE)
    CallKind.Screened -> emptyList()
}

internal fun callKind(type: Int): CallKind = CallKind.entries.firstOrNull { type in callTypes(it) } ?: CallKind.Incoming

/** A place in the log, newest first: just past the row with this [date] and [rowId]. */
internal data class CallCursor(val date: Long, val rowId: Long)

/** What a query adds to its selection to start past a [CallCursor]. */
internal val olderThanCursor =
    "(${Calls.DATE} < ? OR (${Calls.DATE} = ? AND ${Calls._ID} < ?))"

/**
 * One page of calls of the [kinds], or of every kind when empty, starting [after] a place already
 * read. It names that place instead of counting rows, so that calls arriving or deleted meanwhile
 * neither repeat nor skip any. Voicemail rows are not calls. Null when Android records none of the
 * kinds.
 */
internal fun callsQuery(kinds: Set<CallKind>, limit: Int, after: CallCursor?): ProviderQuery? {
    val types = kinds.flatMap(::callTypes).sorted()
    if (kinds.isNotEmpty() && types.isEmpty()) return null
    val ofKinds = if (types.isEmpty()) "${Calls.TYPE} != ?" else inClause(Calls.TYPE, types.size)
    val args = (if (types.isEmpty()) listOf(Calls.VOICEMAIL_TYPE) else types).map(Int::toString)
    return ProviderQuery(
        Table.Calls,
        callColumns,
        limit = limit,
        selection = if (after == null) ofKinds else "$ofKinds AND $olderThanCursor",
        args = if (after == null) {
            args
        } else {
            args + listOf(after.date, after.date, after.rowId).map(Long::toString)
        },
        sort = newestFirst,
    )
}

/** The calls that started at one of these times, in milliseconds. */
internal fun callsAtQuery(times: List<Long>) = ProviderQuery(
    Table.Calls,
    callColumns,
    limit = Int.MAX_VALUE,
    selection = inClause(Calls.DATE, times.size),
    args = times.map(Long::toString),
    sort = newestFirst,
)

internal data class CallRow(
    val rowId: Long,
    val number: String,
    val presentation: Int,
    val type: Int,
    val date: Long,
    val seconds: Long,
    val isNew: Boolean,
    val isRead: Boolean,
    val accountId: String?,
    val accountComponent: String?,
)

/** Never null for a row with an id, so that a short page always means the log has ended. */
internal fun callRow(row: Row): CallRow? = CallRow(
    rowId = row.number(Calls._ID) ?: return null,
    number = row.text(Calls.NUMBER).orEmpty(),
    presentation = row.number(Calls.NUMBER_PRESENTATION)?.toInt() ?: Calls.PRESENTATION_ALLOWED,
    type = row.number(Calls.TYPE)?.toInt() ?: Calls.INCOMING_TYPE,
    date = row.number(Calls.DATE) ?: 0L,
    seconds = row.number(Calls.DURATION) ?: 0L,
    isNew = row.number(Calls.NEW) == 1L,
    isRead = row.number(Calls.IS_READ) == 1L,
    accountId = row.text(Calls.PHONE_ACCOUNT_ID),
    accountComponent = row.text(Calls.PHONE_ACCOUNT_COMPONENT_NAME),
)

private const val ID_PREFIX = "log:"
private const val HASH_BYTES = 8

/**
 * Our id for a call: when it started and a digest of its number. It does not use Android's row id,
 * which may change when the log is trimmed, restored or copied after the first unlock, nor the
 * account, which Android has rewritten in an upgrade. [date] is the call log's, in milliseconds,
 * and [number] is empty for a hidden one.
 */
fun callIdOf(date: Long, number: String): CallId {
    val digest = MessageDigest.getInstance("SHA-256")
        .digest(PhoneNumber(number).normalized().raw.toByteArray())
    val hash = digest.take(HASH_BYTES).joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    return CallId("$ID_PREFIX$date:$hash")
}

internal val CallRow.callId: CallId get() = callIdOf(date, number)

/** When the call with [id] started, or null for an id that is not from the call log. */
internal fun startOf(id: CallId): Long? =
    id.value.takeIf { it.startsWith(ID_PREFIX) }?.split(':')?.takeIf { it.size == 3 }?.get(1)?.toLongOrNull()

/** The number to show, or null when it is withheld, unknown or not given. */
internal fun CallRow.shownNumber(): PhoneNumber? {
    // Old logs wrote these in place of a withheld number.
    val unusable = number.isBlank() || number in setOf("-1", "-2", "-3")
    return if (presentation != Calls.PRESENTATION_ALLOWED || unusable) null else PhoneNumber(number)
}

internal fun CallRow.entry(personFor: (PhoneNumber) -> PersonId?, places: Map<CallId, PlaceTag>): CallEntry {
    val id = callId
    val kind = callKind(type)
    return CallEntry(
        id = id,
        party = shownNumber()?.let { Party.Known(it, personFor(it)) } ?: Party.Hidden,
        kind = kind,
        startedAt = Instant.ofEpochMilli(date),
        duration = Duration.ofSeconds(seconds.coerceAtLeast(0)),
        sim = simIdOf(accountComponent, accountId),
        place = places[id],
        seen = !(kind == CallKind.Missed && isNew && !isRead),
    )
}
