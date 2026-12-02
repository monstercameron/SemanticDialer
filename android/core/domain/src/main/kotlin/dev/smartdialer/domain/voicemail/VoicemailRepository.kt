package dev.smartdialer.domain.voicemail

import dev.smartdialer.domain.data.MessageFilter
import dev.smartdialer.domain.data.MessageRepository
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.VoiceMessage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import java.time.Instant

private const val ID_PREFIX = "voicemail:"

/** The message id of the phone's voicemail number [row]. */
fun voicemailId(row: Long): MessageId = MessageId("$ID_PREFIX$row")

/** The phone's number for this voicemail, or null for a message that is not the phone's voicemail. */
val MessageId.voicemailRow: Long?
    get() = value.takeIf { it.startsWith(ID_PREFIX) }?.removePrefix(ID_PREFIX)?.toLongOrNull()

/** The phone's voicemail as one page shows it. */
data class VoicemailInbox(
    val state: VoicemailState,
    /** The matching voicemails, newest first. Some may be listed whatever the [state]. */
    val messages: List<VoiceMessage> = emptyList(),
    /** Each source's own report, to tell one SIM from another. */
    val sources: List<VoicemailSource> = emptyList(),
    /**
     * Whether this read reached the end of the matching voicemail. On a partial or blocked read,
     * absence from [messages] does not establish deletion.
     */
    val whole: Boolean = true,
) {
    /**
     * Whether to put "Call voicemail" forward: the list may be incomplete, or one of the sources
     * is not working. The button is worth keeping even when this is false, as a SIM without any
     * visual voicemail reports nothing at all.
     */
    val callVoicemailInstead: Boolean
        get() = state.mayMissMessages || sources.any { it.setup != VoicemailSetup.Ready }
}

/** What came of marking or deleting a voicemail. */
sealed interface VoicemailChange {
    /** It is done on this phone. The source passes it on to the carrier in its own time. */
    data object Done : VoicemailChange

    /** There is no such voicemail. */
    data object Gone : VoicemailChange

    data class Unavailable(val block: VoicemailBlock) : VoicemailChange
}

/** What came of asking for a voicemail's sound. */
sealed interface VoicemailAudio {
    /** The sound is on the phone. [mimeType] is as the source gave it. */
    data class Ready(val audio: FileRef, val mimeType: String? = null) : VoicemailAudio

    /** The source did not deliver the sound. Asking again later, or calling voicemail, may work. */
    data object NotDownloaded : VoicemailAudio

    /** There is no such voicemail. */
    data object Gone : VoicemailAudio

    data class Unavailable(val block: VoicemailBlock) : VoicemailAudio
}

/**
 * The voicemail that carrier and system apps keep on this phone, as messages. [markRead] and
 * [delete] do nothing when they cannot be done; [tryMarkRead] and [tryDelete] also say why.
 */
interface VoicemailRepository : MessageRepository {
    /** The state and the matching voicemails, now and after each change. */
    fun inbox(filter: MessageFilter = MessageFilter(), limit: Int): Flow<VoicemailInbox>

    /** A finite scan of provider messages, newest first, without fetching audio. */
    fun transcriptionPages(pageSize: Int): Flow<List<VoiceMessage>> = flow {
        emit(inbox(limit = pageSize).first().messages)
    }

    /** True only after a successful read establishes that this message is gone or its ID was reused. */
    suspend fun confirmedMissing(id: MessageId, receivedAt: Instant): Boolean = false

    suspend fun tryMarkRead(id: MessageId): VoicemailChange

    suspend fun tryDelete(id: MessageId): VoicemailChange

    /**
     * The sound of one voicemail, ready to play. When it is not on the phone yet, its source is
     * asked to fetch it, and this waits a limited time.
     */
    suspend fun audio(id: MessageId): VoicemailAudio

    /** Asks the sources to look for new voicemail. Returns false when there was no one to ask. */
    suspend fun requestSync(): Boolean

    /** Reads again, for after the app became the default phone app or a permission changed. */
    fun refresh()
}
