package dev.smartdialer.domain.voicemail

import dev.smartdialer.domain.data.MessageFilter
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.VoiceMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

/**
 * [source] with the words written down on this phone in place of those a voicemail came without.
 * Words its source gave are never replaced. Deleting a voicemail deletes the written ones too.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TranscribedVoicemail(
    private val source: VoicemailRepository,
    /** Null when the app's saved data cannot be used. */
    private val store: suspend () -> VoicemailTextStore?,
) : VoicemailRepository by source {
    // Voicemail is listed before, and without, the saved data.
    private fun texts(ids: Set<MessageId>): Flow<Map<MessageId, SavedVoicemailText>> =
        flow<Map<MessageId, SavedVoicemailText>> { store()?.let { emitAll(it.textsFor(ids)) } }
            .onStart { emit(emptyMap()) }
            .catch { emit(emptyMap()) }

    private fun VoiceMessage.with(saved: Map<MessageId, SavedVoicemailText>): VoiceMessage {
        if (!transcript.isNullOrBlank()) return this
        val own = saved[id]?.takeIf { it.receivedAt == receivedAt }?.text
        return if (own.isNullOrBlank()) this else copy(transcript = own)
    }

    override fun inbox(filter: MessageFilter, limit: Int): Flow<VoicemailInbox> =
        source.inbox(filter, limit).distinctUntilChanged().flatMapLatest { inbox ->
            texts(inbox.messages.mapTo(HashSet()) { it.id }).map { saved ->
                inbox.copy(messages = inbox.messages.map { it.with(saved) })
            }
        }.distinctUntilChanged()

    override fun messages(filter: MessageFilter, limit: Int): Flow<List<VoiceMessage>> =
        source.messages(filter, limit).flatMapLatest { messages ->
            texts(messages.mapTo(HashSet()) { it.id }).map { saved -> messages.map { it.with(saved) } }
        }.distinctUntilChanged()

    override fun message(id: MessageId): Flow<VoiceMessage?> = source.message(id).flatMapLatest { message ->
        texts(setOf(id)).map { saved -> message?.with(saved) }
    }.distinctUntilChanged()

    override suspend fun delete(id: MessageId) {
        tryDelete(id)
    }

    override suspend fun tryDelete(id: MessageId): VoicemailChange {
        val change = source.tryDelete(id)
        if (change == VoicemailChange.Done || change == VoicemailChange.Gone) forget(id)
        return change
    }

    private suspend fun forget(id: MessageId) {
        try {
            store()?.delete(id)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // The voicemail is gone. Its words are removed the next time the list is looked at.
        }
    }
}
