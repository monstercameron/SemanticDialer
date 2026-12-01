package dev.smartdialer.domain.voicemail

import dev.smartdialer.domain.data.MessageFilter
import dev.smartdialer.domain.data.MessageRepository
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.VoiceMessage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * The app's own messages and the phone's voicemail in one list. Each change goes to the one that
 * holds the message. Voicemail that cannot be read leaves the app's own messages in place. Not for
 * export: the phone's voicemail is not the app's to copy.
 */
class CombinedMessages(private val own: MessageRepository, private val voicemail: MessageRepository) :
    MessageRepository {
    override fun messages(filter: MessageFilter, limit: Int): Flow<List<VoiceMessage>> = combine(
        own.messages(filter, limit),
        voicemail.messages(filter, limit).catch { emit(emptyList()) },
    ) { ours, theirs ->
        (ours + theirs).sortedByDescending { it.receivedAt }.take(limit.coerceAtLeast(0))
    }.distinctUntilChanged()

    override fun message(id: MessageId): Flow<VoiceMessage?> = holder(id).message(id)

    override suspend fun markRead(id: MessageId) = holder(id).markRead(id)

    override suspend fun delete(id: MessageId) = holder(id).delete(id)

    private fun holder(id: MessageId): MessageRepository = if (id.voicemailRow != null) voicemail else own
}
