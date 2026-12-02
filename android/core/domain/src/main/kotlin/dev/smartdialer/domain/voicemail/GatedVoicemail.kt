// The one place where the visual voicemail feature decides whether the phone's voicemail is used.
// The pages, the combined message list and the transcription all see voicemail through this.

package dev.smartdialer.domain.voicemail

import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.domain.data.MessageFilter
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.VoiceMessage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant

/** How long an action waits to learn whether voicemail may be used. */
private const val CHECK_MILLIS = 5_000L

/**
 * [source], used only while [capability], the feature registry's answer for visual voicemail, is
 * available. Otherwise no voicemail is listed, every action answers why it cannot be done, and
 * [source] is not asked for any. "Call voicemail" is not part of this and always works.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class GatedVoicemail(
    /** Made when first used. */
    private val source: () -> VoicemailRepository,
    private val capability: Flow<CapabilityState>,
) : VoicemailRepository {
    private sealed interface Gate {
        data object Open : Gate

        /** The check has not answered yet. */
        data object Checking : Gate

        data class Closed(val block: VoicemailBlock) : Gate
    }

    private fun gateOf(state: CapabilityState): Gate = when (state) {
        CapabilityState.Available -> Gate.Open

        CapabilityState.NotEnabled -> Gate.Closed(VoicemailBlock.NotEnabled)

        is CapabilityState.Paused -> when (state.reason) {
            PauseReason.Unknown -> Gate.Checking
            PauseReason.NotDefaultDialer -> Gate.Closed(VoicemailBlock.NotDefaultPhoneApp)
            else -> Gate.Closed(VoicemailBlock.SystemError)
        }
    }

    private val gates: Flow<Gate> get() = capability.map(::gateOf).distinctUntilChanged()

    override fun inbox(filter: MessageFilter, limit: Int): Flow<VoicemailInbox> = gates.flatMapLatest { gate ->
        when (gate) {
            Gate.Open -> source().inbox(filter, limit)

            // Nothing is claimed before it is known.
            Gate.Checking -> emptyFlow()

            is Gate.Closed -> flowOf(VoicemailInbox(VoicemailState.Blocked(gate.block), whole = false))
        }
    }

    // The app's own messages are listed beside these, so they are never kept waiting.
    override fun messages(filter: MessageFilter, limit: Int): Flow<List<VoiceMessage>> = gates.flatMapLatest { gate ->
        if (gate == Gate.Open) source().messages(filter, limit) else flowOf(emptyList())
    }

    // Waits for the answer, so that a message is never called gone while that is being checked.
    override fun message(id: MessageId): Flow<VoiceMessage?> = gates.flatMapLatest { gate ->
        when (gate) {
            Gate.Open -> source().message(id)
            Gate.Checking -> emptyFlow()
            is Gate.Closed -> flowOf(null)
        }
    }

    /** Why nothing may be done now, or null when it may. */
    private suspend fun blocked(): VoicemailBlock? {
        val gate = withTimeoutOrNull(CHECK_MILLIS) { gates.first { it != Gate.Checking } }
        return when (gate) {
            Gate.Open -> null
            is Gate.Closed -> gate.block
            Gate.Checking, null -> VoicemailBlock.SystemError
        }
    }

    override suspend fun markRead(id: MessageId) {
        tryMarkRead(id)
    }

    override suspend fun delete(id: MessageId) {
        tryDelete(id)
    }

    override suspend fun confirmedMissing(id: MessageId, receivedAt: Instant): Boolean =
        blocked() == null && source().confirmedMissing(id, receivedAt)

    override fun transcriptionPages(pageSize: Int): Flow<List<VoiceMessage>> = flow {
        if (blocked() == null) emitAll(source().transcriptionPages(pageSize).takeWhile { blocked() == null })
    }

    override suspend fun tryMarkRead(id: MessageId): VoicemailChange =
        blocked()?.let(VoicemailChange::Unavailable) ?: source().tryMarkRead(id)

    override suspend fun tryDelete(id: MessageId): VoicemailChange =
        blocked()?.let(VoicemailChange::Unavailable) ?: source().tryDelete(id)

    override suspend fun audio(id: MessageId): VoicemailAudio =
        blocked()?.let(VoicemailAudio::Unavailable) ?: source().audio(id)

    override suspend fun requestSync(): Boolean = blocked() == null && source().requestSync()

    override fun refresh() = source().refresh()
}
