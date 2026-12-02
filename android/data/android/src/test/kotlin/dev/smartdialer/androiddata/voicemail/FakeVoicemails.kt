package dev.smartdialer.androiddata.voicemail

import android.provider.VoicemailContract.Status
import android.provider.VoicemailContract.Voicemails
import dev.smartdialer.androiddata.DataResult
import dev.smartdialer.androiddata.UnavailableReason
import dev.smartdialer.androiddata.WriteResult
import dev.smartdialer.androiddata.provider.Row
import dev.smartdialer.domain.voicemail.VoicemailBlock

internal typealias FakeRow = MutableMap<String, Any?>

internal const val CARRIER = "com.carrier.vvm"

/** The voicemail provider of a pretend phone, as seen by an app that is not a source. */
internal class FakeVoicemails : VoicemailGateway {
    val rows = mutableListOf<FakeRow>()
    val reports = mutableListOf<FakeRow>()

    /** Why nothing can be used, or null. */
    var block: VoicemailBlock? = null

    var voicemailsFail = false
    val pageReads = mutableListOf<Int>()
    var statusesFail = false
    var writesFail = false
    var packages: Set<String>? = setOf(CARRIER)

    /** Whether a request to a source can be sent. */
    var sends = true

    /** What the source does when asked for a voicemail's sound. */
    var onFetch: (Long) -> Unit = {}

    val fetches = mutableListOf<Pair<Long, String>>()
    val syncs = mutableListOf<String>()
    var writes = 0
    private val observers = mutableListOf<() -> Unit>()
    private var nextRow = 0L

    val observerCount get() = observers.size

    fun add(
        date: Long,
        number: String? = "7075550190",
        read: Boolean = false,
        content: Boolean = true,
        transcript: String? = null,
        source: String? = CARRIER,
        omtp: Boolean = true,
        seconds: Long = 12,
    ): Long {
        val id = ++nextRow
        rows += mutableMapOf(
            Voicemails._ID to id,
            Voicemails.NUMBER to number,
            Voicemails.DATE to date,
            Voicemails.DURATION to seconds,
            Voicemails.IS_READ to if (read) 1 else 0,
            Voicemails.HAS_CONTENT to if (content) 1 else 0,
            Voicemails.MIME_TYPE to "audio/amr",
            Voicemails.TRANSCRIPTION to transcript,
            Voicemails.SOURCE_PACKAGE to source,
            Voicemails.IS_OMTP_VOICEMAIL to if (omtp) 1 else 0,
            Voicemails.DELETED to 0,
        )
        announce()
        return id
    }

    fun report(
        configuration: Int? = Status.CONFIGURATION_STATE_OK,
        source: String = CARRIER,
        type: String? = "vvm_type_omtp",
        data: Int? = Status.DATA_CHANNEL_STATE_OK,
        notifications: Int? = Status.NOTIFICATION_CHANNEL_STATE_OK,
        quotaUsed: Long? = null,
        quotaTotal: Long? = null,
        account: String = "1",
    ): FakeRow {
        val report: FakeRow = mutableMapOf(
            Status.SOURCE_PACKAGE to source,
            Status.SOURCE_TYPE to type,
            Status.PHONE_ACCOUNT_COMPONENT_NAME to "phone/Account",
            Status.PHONE_ACCOUNT_ID to account,
            Status.CONFIGURATION_STATE to configuration,
            Status.DATA_CHANNEL_STATE to data,
            Status.NOTIFICATION_CHANNEL_STATE to notifications,
            Status.QUOTA_OCCUPIED to quotaUsed,
            Status.QUOTA_TOTAL to quotaTotal,
        )
        reports += report
        announce()
        return report
    }

    fun row(id: Long): FakeRow = rows.first { it[Voicemails._ID] == id }

    /** The source stores the sound. */
    fun deliver(id: Long) {
        row(id)[Voicemails.HAS_CONTENT] = 1
        announce()
    }

    fun announce() = observers.toList().forEach { it() }

    override fun blocker(write: Boolean): VoicemailBlock? = block

    override fun voicemails(rowId: Long?, limit: Int, before: VoicemailPosition?): DataResult<List<VoicemailRow>> {
        if (rowId == null) pageReads += limit
        if (voicemailsFail) return DataResult.Unavailable(UnavailableReason.ProviderFailed)
        val found = rows.asSequence()
            .filter { rowId == null || it[Voicemails._ID] == rowId }
            .mapNotNull { voicemailRow(Columns(it)) }
            .filter { before == null || it.position < before }
            .sortedByDescending { it.position }
            .take(limit)
            .toList()
        return DataResult.Ready(found)
    }

    override fun <T : Any> statuses(map: (Row) -> T?): DataResult<List<T>> = if (statusesFail) {
        DataResult.Unavailable(UnavailableReason.ProviderFailed)
    } else {
        DataResult.Ready(reports.mapNotNull { map(Columns(it)) })
    }

    override fun markRead(rowId: Long): WriteResult = write {
        row(rowId)[Voicemails.IS_READ] = 1
    }

    // Android flags the row and leaves it for the source to remove.
    override fun delete(rowId: Long): WriteResult = write { row(rowId)[Voicemails.DELETED] = 1 }

    private fun write(change: () -> Unit): WriteResult {
        if (writesFail) return WriteResult.Unavailable(UnavailableReason.ProviderFailed)
        writes++
        change()
        announce()
        return WriteResult.Done(1)
    }

    override fun visualVoicemailPackages(): Set<String>? = packages

    override fun requestContent(rowId: Long, sourcePackage: String): Boolean {
        if (!sends) return false
        fetches += rowId to sourcePackage
        onFetch(rowId)
        return true
    }

    override fun requestSync(sourcePackage: String): Boolean {
        if (sends) syncs += sourcePackage
        return sends
    }

    override fun observe(onChange: () -> Unit): AutoCloseable? {
        if (block != null) return null
        observers += onChange
        return AutoCloseable { observers -= onChange }
    }

    private class Columns(private val columns: FakeRow) : Row {
        override fun text(column: String): String? = columns[column]?.toString()

        override fun number(column: String): Long? = (columns[column] as? Number)?.toLong()
    }
}
