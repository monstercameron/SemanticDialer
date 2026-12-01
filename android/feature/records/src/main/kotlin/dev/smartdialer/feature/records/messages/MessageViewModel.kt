package dev.smartdialer.feature.records.messages

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.MessageFilter
import dev.smartdialer.domain.data.MessageRepository
import dev.smartdialer.domain.telecom.PlaceResult
import dev.smartdialer.domain.telecom.TelecomGateway
import dev.smartdialer.feature.records.common.ActionOutcome
import dev.smartdialer.feature.records.common.Load
import dev.smartdialer.feature.records.common.Notice
import dev.smartdialer.feature.records.common.Retry
import dev.smartdialer.feature.records.common.SystemActions
import dev.smartdialer.feature.records.common.attempt
import dev.smartdialer.feature.records.common.named
import dev.smartdialer.feature.records.common.notice
import dev.smartdialer.feature.records.player.Player
import dev.smartdialer.feature.records.player.PlayerFactory
import dev.smartdialer.feature.records.player.PlayerState
import dev.smartdialer.feature.records.player.togglePlay
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.VoiceMessage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Duration

/** What the page of one message shows. */
internal sealed interface Shown {
    /** There are no messages at all. */
    data object Empty : Shown

    /** The message asked for is not there. Another one is never shown in its place. */
    data object Gone : Shown

    /** [hasAudio] is false when nothing was saved to play. */
    data class One(val item: MessageItem, val hasAudio: Boolean) : Shown
}

internal data class MessageState(
    val load: Load<Shown> = Load.Loading,
    val capability: CapabilityState = CapabilityState.Available,
)

/**
 * The message [id], or the newest one when none was chosen. A page that is not in front, such as
 * an empty detail pane beside the list, shows the newest instead of a message that has gone.
 */
internal class MessageViewModel(
    private val id: MessageId?,
    private val messages: MessageRepository,
    private val contacts: ContactRepository,
    private val telecom: TelecomGateway,
    private val actions: SystemActions,
    private val deletions: MessageDeletions,
    capability: Flow<CapabilityState>,
    private val origin: DataOrigin,
    players: PlayerFactory,
) : ViewModel() {
    private val player: Player = players.create(viewModelScope)
    val playback: StateFlow<PlayerState> = player.state

    private val front = MutableStateFlow(false)
    private val retry = Retry()
    private val markedRead = mutableSetOf<MessageId>()

    private val read = retry.load {
        val asked = id?.let { messages.message(it) } ?: flowOf(null)
        combine(asked, messages.messages(MessageFilter(), NEWEST)) { wanted, newest -> listOfNotNull(wanted) to newest }
            .map { (wanted, newest) -> wanted + newest }
            .named(contacts, { it.party }, ::MessageItem)
    }

    val state: StateFlow<MessageState> =
        combine(read, deletions.state, front, capability) { load, gone, inFront, state ->
            val shown = when (load) {
                is Load.Ready -> Load.Ready(choose(load.value, gone.hidden, inFront))
                Load.Failed -> Load.Failed
                Load.Loading -> Load.Loading
            }
            MessageState(shown, state) to inFront
        }
            .onEach { (state, inFront) -> follow(state.load, inFront) }
            .map { it.first }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_AFTER_MILLIS), MessageState())

    private val said = MutableStateFlow<Notice?>(null)
    val notice: StateFlow<Notice?> = said.asStateFlow()

    private val current: Shown.One? get() = (state.value.load as? Load.Ready)?.value as? Shown.One

    private fun choose(found: List<MessageItem>, hidden: Set<MessageId>, inFront: Boolean): Shown {
        val left = found.filterNot { it.message.id in hidden }
        val asked = left.firstOrNull { it.message.id == id }
        val item = asked ?: when {
            id != null && inFront -> return Shown.Gone
            else -> left.maxByOrNull { it.message.receivedAt }
        }
        return if (item == null) Shown.Empty else Shown.One(item, hasAudio(item.message))
    }

    private fun hasAudio(message: VoiceMessage) = origin == DataOrigin.Sample || message.audio != null

    /** Readies the player for what is shown, and marks a message the user opened as read. */
    private fun follow(load: Load<Shown>, inFront: Boolean) {
        val shown = (load as? Load.Ready)?.value as? Shown.One ?: return
        val message = shown.item.message
        // A sample message has no file, so its id stands in to tell one from another.
        if (shown.hasAudio) player.load(message.audio ?: FileRef(message.id.value), message.duration)
        if (inFront) markRead(message)
    }

    private fun markRead(message: VoiceMessage) {
        if (!message.unread || !markedRead.add(message.id)) return
        viewModelScope.launch {
            if (!attempt { messages.markRead(message.id) }) said.value = Notice.SaveFailed
        }
    }

    /** Whether this is the page in front, rather than a pane beside it. */
    fun setFront(inFront: Boolean) {
        front.value = inFront
    }

    fun playPause() {
        val shown = current ?: return
        player.togglePlay()
        markRead(shown.item.message)
    }

    fun seekTo(position: Duration) = player.seekTo(position)

    /** Deletes the message shown, which can be undone for [undoFor]. False when none is shown. */
    fun delete(undoFor: Duration): Boolean {
        val shown = current ?: return false
        player.release()
        deletions.delete(shown.item.message.id, undoFor)
        return true
    }

    /** Calls the sender. [showPreview] opens the pretend call screen of a sample page. */
    fun callBack(showPreview: () -> Unit) {
        val number = current?.item?.who?.number ?: return
        player.pause()
        said.value = null
        viewModelScope.launch {
            val result = telecom.place(number)
            said.value = result.notice()
            // A real call brings its own screen.
            if (origin == DataOrigin.Sample && result is PlaceResult.Placed) showPreview()
        }
    }

    fun text() {
        val number = current?.item?.who?.number ?: return
        said.value = when (actions.text(number)) {
            ActionOutcome.Done -> null
            ActionOutcome.Simulated -> Notice.TextPreview
            ActionOutcome.Unavailable -> Notice.NoMessagingApp
        }
    }

    fun retry() = retry.again()

    fun hidden() {
        player.release()
        said.value = null
    }

    override fun onCleared() = player.release()

    private companion object {
        /** Enough of the newest messages to find one that is not being deleted. */
        const val NEWEST = 5
    }
}
