package dev.smartdialer.androiddata.voicemail

import android.content.Context
import android.net.Uri
import dev.smartdialer.androiddata.DataResult
import dev.smartdialer.androiddata.UnavailableReason
import dev.smartdialer.androiddata.WriteResult
import dev.smartdialer.androiddata.contacts.AndroidContactRepository
import dev.smartdialer.androiddata.contacts.ContactMatching
import dev.smartdialer.domain.data.MessageFilter
import dev.smartdialer.domain.data.personId
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.domain.voicemail.VoicemailAudio
import dev.smartdialer.domain.voicemail.VoicemailBlock
import dev.smartdialer.domain.voicemail.VoicemailChange
import dev.smartdialer.domain.voicemail.VoicemailInbox
import dev.smartdialer.domain.voicemail.VoicemailRepository
import dev.smartdialer.domain.voicemail.VoicemailState
import dev.smartdialer.domain.voicemail.voicemailRow
import dev.smartdialer.domain.voicemail.voicemailState
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.MessageOrigin
import dev.smartdialer.model.VoiceMessage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration

/** How long a source is given to fetch a voicemail's sound. */
internal val FETCH_TIMEOUT: Duration = Duration.ofSeconds(30)

/**
 * The address that plays the sound a voicemail message names, for `MediaPlayer.setDataSource` or
 * the content resolver, or null when [audio] is not a voicemail's. Only the default phone app can
 * open it.
 */
fun voicemailAudioUri(audio: FileRef): Uri? = rowOf(audio)?.let(::voicemailUri)

/**
 * The voicemail that carrier and system apps put in Android's voicemail provider. This reads it,
 * marks it as read and deletes it; the app that put it there passes changes to the carrier. It
 * never fetches voicemail itself and needs no network (docs/voicemail.md). It changes by itself
 * while collected, and throws for no missing permission.
 */
class AndroidVoicemailRepository internal constructor(
    private val gateway: VoicemailGateway,
    private val contacts: ContactMatching,
    private val dispatchers: AppDispatchers,
) : VoicemailRepository,
    AutoCloseable {
    private val changes = MutableStateFlow(0L)
    private var watcher: AutoCloseable? = null

    override fun inbox(filter: MessageFilter, limit: Int): Flow<VoicemailInbox> =
        combine(versions(), contacts.changes()) { _, _ -> }
            .conflate()
            .map { withContext(dispatchers.io) { load(filter, limit) } }
            .distinctUntilChanged()

    override fun messages(filter: MessageFilter, limit: Int): Flow<List<VoiceMessage>> = if (!filter.wantsVoicemail()) {
        flowOf(emptyList())
    } else {
        inbox(filter, limit).map { it.messages }.distinctUntilChanged()
    }

    override fun message(id: MessageId): Flow<VoiceMessage?> {
        val rowId = id.voicemailRow ?: return flowOf(null)
        return combine(versions(), contacts.changes()) { _, _ -> }
            .conflate()
            .map {
                withContext(dispatchers.io) {
                    (find(rowId) as? Found.Row)?.row?.message(contacts.matcher()::personFor)
                }
            }
            .distinctUntilChanged()
    }

    private fun MessageFilter.wantsVoicemail() = origins.isEmpty() || MessageOrigin.CarrierVoicemail in origins

    private suspend fun load(filter: MessageFilter, limit: Int): VoicemailInbox {
        gateway.blocker()?.let { return blocked(it) }
        val current = gateway.visualVoicemailPackages()
        var whole = true
        val rows = when (val read = gateway.voicemails(null, MAX_VOICEMAILS, ::voicemailRow)) {
            is DataResult.Ready -> {
                // As many as may be read: there may be more, and one not seen is not known to be gone.
                whole = read.value.size < MAX_VOICEMAILS
                read.value.filter { it.isShown(current) }
            }

            is DataResult.Unavailable -> return blocked(read.reason.block())
        }
        val sources = when (val read = gateway.statuses(::statusRow)) {
            is DataResult.Ready -> read.value.mapNotNull { it.report(current) }

            // Without the reports it is not known that there is no source.
            is DataResult.Unavailable -> if (rows.isEmpty()) return blocked(read.reason.block()) else emptyList()
        }
        val matcher = contacts.matcher()
        val messages = if (!filter.wantsVoicemail()) {
            emptyList()
        } else {
            rows.asSequence()
                .sortedByDescending { it.date }
                .map { it.message(matcher::personFor) }
                .filter { filter.person == null || it.party.personId == filter.person }
                .take(limit.coerceAtLeast(0))
                .toList()
        }
        return VoicemailInbox(voicemailState(sources, rows.isNotEmpty()), messages, sources, whole)
    }

    private fun blocked(block: VoicemailBlock) = VoicemailInbox(VoicemailState.Blocked(block))

    private fun UnavailableReason.block(): VoicemailBlock = when (this) {
        is UnavailableReason.PermissionMissing -> VoicemailBlock.PermissionMissing(permission)
        UnavailableReason.ProviderFailed -> VoicemailBlock.SystemError
    }

    /** What looking for one voicemail gave. */
    private sealed interface Found {
        data class Row(val row: VoicemailRow) : Found

        data object Nothing : Found

        data class Blocked(val block: VoicemailBlock) : Found
    }

    private fun find(rowId: Long): Found {
        gateway.blocker()?.let { return Found.Blocked(it) }
        return when (val read = gateway.voicemails(rowId, 1, ::voicemailRow)) {
            is DataResult.Ready -> read.value.firstOrNull()
                ?.takeIf { it.isShown(gateway.visualVoicemailPackages()) }
                ?.let(Found::Row)
                ?: Found.Nothing

            is DataResult.Unavailable -> Found.Blocked(read.reason.block())
        }
    }

    override suspend fun markRead(id: MessageId) {
        tryMarkRead(id)
    }

    override suspend fun tryMarkRead(id: MessageId): VoicemailChange =
        // One already read is left alone, so that its source is not asked to sync for nothing.
        change(id) { row -> if (row.isRead) null else gateway.markRead(row.rowId) }

    override suspend fun delete(id: MessageId) {
        tryDelete(id)
    }

    override suspend fun tryDelete(id: MessageId): VoicemailChange = change(id) { gateway.delete(it.rowId) }

    /** Makes [write] to a voicemail that is there; a null from it means nothing needed doing. */
    private suspend fun change(id: MessageId, write: (VoicemailRow) -> WriteResult?): VoicemailChange {
        val rowId = id.voicemailRow ?: return VoicemailChange.Gone
        return withContext(dispatchers.io) {
            gateway.blocker(write = true)?.let { return@withContext VoicemailChange.Unavailable(it) }
            val row = when (val found = find(rowId)) {
                is Found.Row -> found.row
                Found.Nothing -> return@withContext VoicemailChange.Gone
                is Found.Blocked -> return@withContext VoicemailChange.Unavailable(found.block)
            }
            when (val result = write(row)) {
                null -> VoicemailChange.Done

                is WriteResult.Done -> if (result.changed > 0) {
                    changed()
                    VoicemailChange.Done
                } else {
                    VoicemailChange.Gone
                }

                is WriteResult.Unavailable -> VoicemailChange.Unavailable(result.reason.block())
            }
        }
    }

    override suspend fun audio(id: MessageId): VoicemailAudio {
        val rowId = id.voicemailRow ?: return VoicemailAudio.Gone
        return withContext(dispatchers.io) {
            when (val found = find(rowId)) {
                is Found.Row -> sound(found.row) ?: fetch(found.row)
                Found.Nothing -> VoicemailAudio.Gone
                is Found.Blocked -> VoicemailAudio.Unavailable(found.block)
            }
        }
    }

    private fun sound(row: VoicemailRow): VoicemailAudio.Ready? =
        if (row.hasContent) VoicemailAudio.Ready(audioRef(row.rowId), row.mimeType) else null

    private suspend fun fetch(row: VoicemailRow): VoicemailAudio {
        val source = row.source ?: return VoicemailAudio.NotDownloaded
        if (!gateway.requestContent(row.rowId, source)) return VoicemailAudio.NotDownloaded
        return withTimeoutOrNull(FETCH_TIMEOUT.toMillis()) {
            // The first value is the present one, so sound that has already arrived is not missed.
            versions().mapNotNull {
                when (val found = find(row.rowId)) {
                    is Found.Row -> sound(found.row)
                    Found.Nothing -> VoicemailAudio.Gone
                    is Found.Blocked -> VoicemailAudio.Unavailable(found.block)
                }
            }.first()
        } ?: VoicemailAudio.NotDownloaded
    }

    override suspend fun requestSync(): Boolean = withContext(dispatchers.io) {
        if (gateway.blocker() != null) return@withContext false
        val current = gateway.visualVoicemailPackages()
        val reporting = (gateway.statuses(::statusRow) as? DataResult.Ready)?.value.orEmpty().map { it.source }
        // All are asked, even after one request could not be sent.
        (current.orEmpty() + reporting).map(gateway::requestSync).any { it }
    }

    /** A number now and after each change to the voicemail. */
    private fun versions(): Flow<Long> = flow {
        watch()
        emitAll(changes)
    }.flowOn(dispatchers.io).conflate()

    // Without permission nothing can be watched; it is tried again the next time.
    @Synchronized
    private fun watch() {
        if (watcher == null) watcher = gateway.observe(::changed)
    }

    private fun changed() = changes.update { it + 1 }

    override fun refresh() {
        watch()
        changed()
    }

    @Synchronized
    override fun close() {
        watcher?.close()
        watcher = null
    }

    companion object {
        /** Makes one for the app to keep. This reads nothing and needs no permission. */
        fun create(
            context: Context,
            contacts: AndroidContactRepository,
            dispatchers: AppDispatchers,
        ): AndroidVoicemailRepository = AndroidVoicemailRepository(
            AndroidVoicemailGateway(context.applicationContext),
            contacts.matching,
            dispatchers,
        )
    }
}
