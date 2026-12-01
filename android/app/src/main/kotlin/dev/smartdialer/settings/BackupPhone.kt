// What the export file needs from the phone: its contacts and call history, and a new database to
// import into when the saved one cannot be used.

package dev.smartdialer.settings

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.provider.CallLog.Calls
import dev.smartdialer.androiddata.AndroidData
import dev.smartdialer.androiddata.contacts.AndroidContactDirectory
import dev.smartdialer.androiddata.valueOrNull
import dev.smartdialer.data.AppFiles
import dev.smartdialer.data.AppMedia
import dev.smartdialer.data.storageParts
import dev.smartdialer.domain.export.CallHistoryStore
import dev.smartdialer.domain.export.DataTransfer
import dev.smartdialer.domain.export.HISTORY_BATCH
import dev.smartdialer.domain.export.HistoryCall
import dev.smartdialer.domain.export.HistoryKind
import dev.smartdialer.domain.export.HistoryLine
import dev.smartdialer.domain.export.HistoryPresentation
import dev.smartdialer.domain.export.HistoryRestore
import dev.smartdialer.domain.export.PhoneStores
import dev.smartdialer.domain.export.matchLine
import dev.smartdialer.domain.export.missingCalls
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.storage.db.openRecoveryStorage
import dev.smartdialer.storage.export.dataTransfer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.net.URLDecoder
import java.net.URLEncoder
import java.time.Duration
import java.time.Instant

/** One row of Android's call log, as far as a backup carries it. */
internal data class LogRow(
    val number: String,
    val presentation: Int,
    val type: Int,
    val date: Long,
    val seconds: Long,
    /** The phone account the call used, as Android names it, or null when it holds none. */
    val accountComponent: String? = null,
    val accountId: String? = null,
    /** Android's number for the row; 0 for one not read from the log. */
    val id: Long = 0,
)

/** Android's call log as rows, without voicemail. Calls block, and none throws for a refusal. */
internal interface CallLogRows {
    /**
     * At most [limit] calls, newest first and among those of one moment highest [LogRow.id] first:
     * the newest, or those next after [after]. Null when the log cannot be read.
     */
    fun page(after: LogRow?, limit: Int): List<LogRow>?

    /** Every call that began at one of [times], or null when the log cannot be read. */
    fun at(times: List<Long>): List<LogRow>?

    /** Adds rows and answers how many were added, which is fewer when Android refuses. */
    fun insert(rows: List<LogRow>): Int
}

private val types = mapOf(
    HistoryKind.Incoming to Calls.INCOMING_TYPE,
    HistoryKind.Outgoing to Calls.OUTGOING_TYPE,
    HistoryKind.Missed to Calls.MISSED_TYPE,
    HistoryKind.Rejected to Calls.REJECTED_TYPE,
    HistoryKind.Blocked to Calls.BLOCKED_TYPE,
    HistoryKind.AnsweredElsewhere to Calls.ANSWERED_EXTERNALLY_TYPE,
)

/** Android's numbers for how a caller's number was presented. */
private val presentations = mapOf(
    HistoryPresentation.Allowed to 1,
    HistoryPresentation.Restricted to 2,
    HistoryPresentation.Unknown to 3,
    HistoryPresentation.Payphone to 4,
    HistoryPresentation.Unavailable to 5,
)

/**
 * How the log names a line that is no account of the phone it was restored to. The account id holds
 * what the line was, so that a later export carries it on, and it can be no real account's id, which
 * the same small number from another phone could be.
 */
private const val KEPT_LINE = "dev.smartdialer.line:"
private const val KEPT_PARTS = 4
private const val ENCODING = "UTF-8"

private fun keptId(line: HistoryLine): String = KEPT_LINE +
    listOf(line.accountId, line.number, line.label, line.slot?.toString().orEmpty())
        .joinToString(";") { URLEncoder.encode(it, ENCODING) }

/** The line a row of the log used, as well as [here], this phone's accounts, can tell it. */
private fun LogRow.line(here: List<HistoryLine>): HistoryLine? {
    val component = accountComponent?.takeIf { it.isNotEmpty() } ?: return null
    val id = accountId?.takeIf { it.isNotEmpty() } ?: return null
    if (id.startsWith(KEPT_LINE)) {
        val parts = runCatching {
            id.removePrefix(KEPT_LINE).split(';').map { URLDecoder.decode(it, ENCODING) }
        }.getOrNull()
        if (parts != null && parts.size == KEPT_PARTS) {
            return HistoryLine(component, parts[0], parts[1], parts[2], parts[3].toIntOrNull())
        }
    }
    return here.firstOrNull { it.component == component && it.accountId == id } ?: HistoryLine(component, id)
}

private fun LogRow.call(here: List<HistoryLine>) = HistoryCall(
    number = number,
    presentation = presentations.entries.firstOrNull { it.value == presentation }?.key ?: HistoryPresentation.Unknown,
    // A type this app does not know is shown as an incoming call, and carried as one.
    kind = types.entries.firstOrNull { it.value == type }?.key ?: HistoryKind.Incoming,
    startedAt = Instant.ofEpochMilli(date),
    duration = Duration.ofSeconds(seconds.coerceAtLeast(0)),
    line = line(here),
)

/** The row to write for a call, its line tied to [account], or kept apart when there is none. */
private fun HistoryCall.row(account: HistoryLine?) = LogRow(
    number = number,
    presentation = presentations.getValue(presentation),
    type = types.getValue(kind),
    date = startedAt.toEpochMilli(),
    seconds = duration.seconds,
    accountComponent = account?.component ?: line?.component,
    accountId = account?.accountId ?: line?.let(::keptId),
)

/** The most start times asked about at once, within what one query can name. */
internal const val TIMES_AT_ONCE = 200

/**
 * The call history for export and import. It only reads, and adds calls that are not there, a batch
 * at a time.
 *
 * @param accounts this phone's calling accounts, or none when Android will not say
 */
internal class BackupCallHistory(
    private val log: CallLogRows,
    private val accounts: suspend () -> List<HistoryLine>,
    private val io: CoroutineDispatcher,
) : CallHistoryStore {
    override suspend fun read(take: suspend (List<HistoryCall>) -> Unit): Boolean = withContext(io) {
        val here = accounts()
        var after: LogRow? = null
        var whole: Boolean? = null
        while (whole == null) {
            ensureActive()
            val page = log.page(after, HISTORY_BATCH)
            val last = after
            // A log that gives the same rows again would never end.
            if (page == null || (last != null && page.any { !it.isAfter(last) })) {
                whole = false
            } else {
                if (page.isNotEmpty()) take(page.map { it.call(here) })
                if (page.size < HISTORY_BATCH) whole = true else after = page.last()
            }
        }
        whole
    }

    private fun LogRow.isAfter(other: LogRow) = date < other.date || (date == other.date && id < other.id)

    override suspend fun add(calls: List<HistoryCall>, lines: Set<HistoryLine>): HistoryRestore = withContext(io) {
        val here = calls.map { it.startedAt.toEpochMilli() }.distinct().chunked(TIMES_AT_ONCE).flatMap {
            // Without knowing what is there, adding could double every call.
            log.at(it) ?: return@withContext HistoryRestore(failed = calls.size)
        }
        val wanted = missingCalls(here.map { it.call(emptyList()) }, calls)
        val own = if (wanted.any { it.line != null }) accounts() else emptyList()
        val matched = HashMap<HistoryLine, HistoryLine?>()
        val rows = wanted.map { call ->
            val account = call.line?.let { line -> matched.getOrPut(line) { matchLine(line, lines, own) } }
            call.row(account) to (call.line != null && account == null)
        }
        val added = if (rows.isEmpty()) 0 else log.insert(rows.map { it.first })
        HistoryRestore(
            added = added,
            alreadyThere = calls.size - wanted.size,
            failed = wanted.size - added,
            unmatchedLines = rows.take(added).count { it.second },
        )
    }
}

/** The most rows given to Android at once. */
private const val INSERTED_AT_ONCE = 200

private val logColumns = arrayOf(
    Calls.NUMBER,
    Calls.NUMBER_PRESENTATION,
    Calls.TYPE,
    Calls.DATE,
    Calls.DURATION,
    Calls.PHONE_ACCOUNT_COMPONENT_NAME,
    Calls.PHONE_ACCOUNT_ID,
    Calls._ID,
)

private fun Cursor.logRow() = LogRow(
    number = getString(0).orEmpty(),
    presentation = getInt(1),
    type = getInt(2),
    date = getLong(3),
    seconds = getLong(4),
    accountComponent = getString(5),
    accountId = getString(6),
    id = getLong(7),
)

/** [CallLogRows] over Android's provider, which asks for the call log permissions. */
internal class ProviderCallLog(private val resolver: ContentResolver) : CallLogRows {
    override fun page(after: LogRow?, limit: Int): List<LogRow>? {
        val older = "(${Calls.DATE} < ? OR (${Calls.DATE} = ? AND ${Calls._ID} < ?))"
        val from = after?.let { listOf(it.date, it.date, it.id) }.orEmpty()
        return query(if (after == null) null else older, from, limit)
    }

    override fun at(times: List<Long>): List<LogRow>? {
        val among = "${Calls.DATE} IN (${times.joinToString { "?" }})"
        return query(among, times, Int.MAX_VALUE)
    }

    private fun query(also: String?, args: List<Long>, limit: Int): List<LogRow>? = try {
        val uri = Calls.CONTENT_URI.buildUpon()
            .appendQueryParameter(Calls.LIMIT_PARAM_KEY, limit.toString())
            .build()
        val noVoicemail = "${Calls.TYPE} != ?"
        val selection = if (also == null) noVoicemail else "$noVoicemail AND $also"
        val values = (listOf(Calls.VOICEMAIL_TYPE.toLong()) + args).map(Long::toString).toTypedArray()
        resolver.query(uri, logColumns, selection, values, "${Calls.DATE} DESC, ${Calls._ID} DESC")?.use { found ->
            buildList {
                // Counted here too, in case the provider ignores the limit.
                while (size < limit && found.moveToNext()) add(found.logRow())
            }
        }
    } catch (_: SecurityException) {
        null
    } catch (_: RuntimeException) {
        null
    }

    override fun insert(rows: List<LogRow>): Int {
        var added = 0
        try {
            rows.chunked(INSERTED_AT_ONCE).forEach { some ->
                val values = some.map { row ->
                    ContentValues().apply {
                        put(Calls.NUMBER, row.number)
                        put(Calls.NUMBER_PRESENTATION, row.presentation)
                        put(Calls.TYPE, row.type)
                        put(Calls.DATE, row.date)
                        put(Calls.DURATION, row.seconds)
                        row.accountComponent?.let { put(Calls.PHONE_ACCOUNT_COMPONENT_NAME, it) }
                        row.accountId?.let { put(Calls.PHONE_ACCOUNT_ID, it) }
                        // An old call is not news: no missed-call alert for it.
                        put(Calls.NEW, 0)
                        put(Calls.IS_READ, 1)
                    }
                }
                added += resolver.bulkInsert(Calls.CONTENT_URI, values.toTypedArray())
            }
        } catch (_: SecurityException) {
            // What was added stays; the rest is reported.
        } catch (_: RuntimeException) {
            // The same.
        }
        return added
    }
}

/** The phone's contacts and call history, for [dataTransfer]. */
internal fun phoneStores(context: Context, phone: AndroidData, dispatchers: AppDispatchers) = PhoneStores(
    AndroidContactDirectory(phone.contacts),
    BackupCallHistory(
        ProviderCallLog(context.contentResolver),
        { phone.sims.lines().valueOrNull().orEmpty() },
        dispatchers.io,
    ),
)

/** A new database holding nothing yet. End it with [keep] or [discard]. */
internal interface FreshData {
    val transfer: DataTransfer

    /** From the next start of the app, this is the saved data. */
    fun keep()

    fun discard()
}

/** The way back when the saved data cannot be opened: a new database to import a backup into. */
internal interface BackupRecovery {
    /** Whether the saved data cannot be opened. */
    suspend fun needed(): Boolean

    /** Null when no new database can be made. The old one is left as it is either way. */
    suspend fun open(): FreshData?
}

/** [BackupRecovery] over the app's own storage. */
internal fun databaseRecovery(
    context: Context,
    unusable: suspend () -> Boolean,
    phone: () -> AndroidData,
    dispatchers: AppDispatchers,
    time: TimeSource,
    files: () -> AppMedia<AppFiles>,
): BackupRecovery = object : BackupRecovery {
    override suspend fun needed() = unusable()

    override suspend fun open(): FreshData? {
        val media = files()
        val fresh = openRecoveryStorage(context, storageParts(context, dispatchers, time, media)) ?: return null
        return object : FreshData {
            override val transfer = fresh.storage.dataTransfer(media, time, phoneStores(context, phone(), dispatchers))

            override fun keep() = fresh.keep()

            override fun discard() = fresh.discard()
        }
    }
}
