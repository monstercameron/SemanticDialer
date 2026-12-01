// What the export file needs from the phone: its contacts and call history, and a new database to
// import into when the saved one cannot be used.

package dev.smartdialer.settings

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.provider.CallLog.Calls
import dev.smartdialer.androiddata.AndroidData
import dev.smartdialer.androiddata.contacts.AndroidContactDirectory
import dev.smartdialer.data.AppFiles
import dev.smartdialer.data.AppMedia
import dev.smartdialer.data.storageParts
import dev.smartdialer.domain.export.CallHistoryStore
import dev.smartdialer.domain.export.DataTransfer
import dev.smartdialer.domain.export.HistoryCall
import dev.smartdialer.domain.export.HistoryKind
import dev.smartdialer.domain.export.HistoryPresentation
import dev.smartdialer.domain.export.HistoryRestore
import dev.smartdialer.domain.export.PhoneStores
import dev.smartdialer.domain.export.missingCalls
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.storage.db.openRecoveryStorage
import dev.smartdialer.storage.export.dataTransfer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant

/** One row of Android's call log, as far as a backup carries it. */
internal data class LogRow(val number: String, val presentation: Int, val type: Int, val date: Long, val seconds: Long)

/** Android's call log as rows. Calls block, and neither throws for a refusal. */
internal interface CallLogRows {
    /** Every call, without voicemail, or null when the log cannot be read. */
    fun read(): List<LogRow>?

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

private fun LogRow.call() = HistoryCall(
    number = number,
    presentation = presentations.entries.firstOrNull { it.value == presentation }?.key ?: HistoryPresentation.Unknown,
    // A type this app does not know is shown as an incoming call, and carried as one.
    kind = types.entries.firstOrNull { it.value == type }?.key ?: HistoryKind.Incoming,
    startedAt = Instant.ofEpochMilli(date),
    duration = Duration.ofSeconds(seconds.coerceAtLeast(0)),
)

private fun HistoryCall.row() = LogRow(
    number = number,
    presentation = presentations.getValue(presentation),
    type = types.getValue(kind),
    date = startedAt.toEpochMilli(),
    seconds = duration.seconds,
)

/** The call history for export and import. It only reads, and adds calls that are not there. */
internal class BackupCallHistory(private val log: CallLogRows, private val io: CoroutineDispatcher) : CallHistoryStore {
    override suspend fun read(): List<HistoryCall>? = withContext(io) { log.read()?.map { it.call() } }

    override suspend fun add(calls: List<HistoryCall>): HistoryRestore = withContext(io) {
        // Without knowing what is there, adding could double every call.
        val here = log.read()?.map { it.call() } ?: return@withContext HistoryRestore(failed = calls.size)
        val wanted = missingCalls(here, calls)
        val added = if (wanted.isEmpty()) 0 else log.insert(wanted.map { it.row() })
        val doubled = calls.size - wanted.size
        HistoryRestore(added = added, alreadyThere = doubled, failed = wanted.size - added)
    }
}

/** The most rows given to Android at once. */
private const val INSERTED_AT_ONCE = 200

/** [CallLogRows] over Android's provider, which asks for the call log permissions. */
internal class ProviderCallLog(private val resolver: ContentResolver) : CallLogRows {
    override fun read(): List<LogRow>? = try {
        val columns = arrayOf(Calls.NUMBER, Calls.NUMBER_PRESENTATION, Calls.TYPE, Calls.DATE, Calls.DURATION)
        val noVoicemail = arrayOf(Calls.VOICEMAIL_TYPE.toString())
        resolver.query(Calls.CONTENT_URI, columns, "${Calls.TYPE} != ?", noVoicemail, "${Calls.DATE} DESC")
            ?.use { found ->
                buildList {
                    while (found.moveToNext()) {
                        add(
                            LogRow(
                                found.getString(0).orEmpty(),
                                found.getInt(1),
                                found.getInt(2),
                                found.getLong(3),
                                found.getLong(4),
                            ),
                        )
                    }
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
    BackupCallHistory(ProviderCallLog(context.contentResolver), dispatchers.io),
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
