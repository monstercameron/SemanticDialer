package dev.smartdialer.feature.records.messages

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.MessageFilter
import dev.smartdialer.domain.data.MessageRepository
import dev.smartdialer.domain.data.PersonPrefsRepository
import dev.smartdialer.domain.speech.Summarizer
import dev.smartdialer.domain.telecom.PlaceResult
import dev.smartdialer.domain.telecom.TelecomGateway
import dev.smartdialer.domain.telecom.placeWithSavedSim
import dev.smartdialer.domain.telecom.savedSim
import dev.smartdialer.domain.voicemail.VoicemailAudio
import dev.smartdialer.domain.voicemail.VoicemailChange
import dev.smartdialer.domain.voicemail.VoicemailRepository
import dev.smartdialer.domain.voicemail.VoicemailTranscription
import dev.smartdialer.domain.voicemail.VoicemailTranscripts
import dev.smartdialer.domain.voicemail.voicemailRow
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
import dev.smartdialer.model.LineId
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.model.VoiceMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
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

    /**
     * [hasAudio] is false when nothing was saved to play. [voicemail] says the message is the
     * phone's voicemail, whose sound may still have to be fetched, and whose deletion cannot be
     * undone.
     */
    data class One(val item: MessageItem, val hasAudio: Boolean, val voicemail: Boolean = false) : Shown
}

internal data class MessageTodo(val text: String, val done: Boolean = false)

internal sealed interface MessageSummaryState {
    data object Idle : MessageSummaryState

    data object Working : MessageSummaryState

    data class Ready(val points: List<String>, val todos: List<MessageTodo>) : MessageSummaryState

    data object Failed : MessageSummaryState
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
    private val prefs: PersonPrefsRepository,
    private val telecom: TelecomGateway,
    private val actions: SystemActions,
    private val deletions: MessageDeletions,
    capability: Flow<CapabilityState>,
    private val origin: DataOrigin,
    players: PlayerFactory,
    private val voicemail: VoicemailRepository? = null,
    private val transcripts: VoicemailTranscripts? = null,
    private val summarizer: Summarizer? = null,
) : ViewModel() {
    val canTranscribeVoicemail = transcripts != null
    val canSummarize = summarizer != null

    private val summaryState = MutableStateFlow<MessageSummaryState>(MessageSummaryState.Idle)
    val summary: StateFlow<MessageSummaryState> = summaryState.asStateFlow()
    private var summarizing: Job? = null
    private var summarizedId: MessageId? = null

    /** How far writing down this voicemail is. */
    fun transcription(id: MessageId): Flow<VoicemailTranscription?> = transcripts?.stateFor(id) ?: flowOf(null)

    private val player: Player = players.create(viewModelScope)
    val playback: StateFlow<PlayerState> = player.state

    private val front = MutableStateFlow(false)
    private val retry = Retry()
    private val markedRead = mutableSetOf<MessageId>()

    /** Where the sound of a voicemail was found when it was asked for. */
    private val fetched = mutableMapOf<MessageId, FileRef>()
    private var fetching: Job? = null
    private var deleting: Job? = null
    private var calling: Job? = null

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
        return if (item == null) {
            Shown.Empty
        } else {
            Shown.One(item, hasAudio(item.message), isVoicemail(item.message))
        }
    }

    private fun isVoicemail(message: VoiceMessage) = voicemail != null && message.id.voicemailRow != null

    private fun hasAudio(message: VoiceMessage) =
        origin == DataOrigin.Sample || message.audio != null || isVoicemail(message)

    /** Readies the player for what is shown, and marks a message the user opened as read. */
    private fun follow(load: Load<Shown>, inFront: Boolean) {
        val shown = (load as? Load.Ready)?.value as? Shown.One ?: return
        val message = shown.item.message
        if (summarizedId != message.id) {
            summarizing?.cancel()
            summarizedId = message.id
            summaryState.value = summaryCache[message.id] ?: MessageSummaryState.Idle
        }
        if (shown.voicemail) {
            // Its sound may not be on the phone yet. It counts as read only once it is played.
            player.load(message.audio ?: fetched[message.id], message.duration)
            return
        }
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
        if (shown.voicemail && !playback.value.playing) {
            playVoicemail(shown.item.message)
        } else {
            player.togglePlay()
            markRead(shown.item.message)
        }
    }

    /** Asks for the sound first: its app may still have to fetch it, or it may be gone. */
    private fun playVoicemail(message: VoiceMessage) {
        val source = voicemail ?: return
        if (fetching?.isActive == true) return
        said.value = Notice.VoicemailFetching.takeIf { message.audio == null && message.id !in fetched }
        fetching = viewModelScope.launch {
            var found: VoicemailAudio? = null
            attempt { found = source.audio(message.id) }
            // Another message may be shown by now.
            if (current?.item?.message?.id != message.id) return@launch
            when (val audio = found) {
                is VoicemailAudio.Ready -> {
                    said.value = null
                    fetched[message.id] = audio.audio
                    player.load(audio.audio, message.duration)
                    player.togglePlay()
                    markRead(message)
                }

                VoicemailAudio.NotDownloaded -> said.value = Notice.VoicemailNotDownloaded

                VoicemailAudio.Gone -> said.value = Notice.VoicemailGone

                is VoicemailAudio.Unavailable, null -> said.value = Notice.VoicemailUnavailable
            }
        }
    }

    /**
     * Deletes the voicemail [id], once the user has confirmed it: it cannot be undone, and the app
     * that provides it may delete it from the carrier too. Nothing happens unless it is the one
     * shown. [done] runs if it is gone.
     */
    fun deleteVoicemail(id: MessageId, done: () -> Unit) {
        val source = voicemail ?: return
        val shown = current?.takeIf { it.voicemail && it.item.message.id == id } ?: return
        if (deleting?.isActive == true) return
        fetching?.cancel()
        player.release()
        deleting = viewModelScope.launch {
            var change: VoicemailChange? = null
            attempt { change = source.tryDelete(shown.item.message.id) }
            when (change) {
                VoicemailChange.Done, VoicemailChange.Gone -> done()
                is VoicemailChange.Unavailable, null -> said.value = Notice.VoicemailNotDeleted
            }
        }
    }

    /** Writes down the voicemail shown, also again after it could not be. */
    fun writeDown() {
        val shown = current?.takeIf { it.voicemail } ?: return
        transcripts?.writeDown(shown.item.message.id)
    }

    fun seekTo(position: Duration) = player.seekTo(position)

    /**
     * Deletes the message shown, which can be undone for [undoFor]. False when none is shown, and
     * for voicemail, which goes only through [deleteVoicemail].
     */
    fun delete(undoFor: Duration): Boolean {
        val shown = current?.takeUnless { it.voicemail } ?: return false
        player.release()
        deletions.delete(shown.item.message.id, undoFor)
        return true
    }

    /**
     * Calls the sender with the SIM saved for them, as the keypad would. [showPreview] opens the
     * pretend call screen of a sample page.
     */
    fun callBack(showPreview: () -> Unit) {
        val number = current?.item?.who?.number ?: return
        // A second tap while the first is still looking places nothing more.
        if (calling?.isActive == true) return
        player.pause()
        said.value = null
        calling = viewModelScope.launch {
            var simUnknown = false
            val result = telecom.placeWithSavedSim(
                number,
                saved = { savedSim(number, null, contacts, prefs) },
                unknown = { simUnknown = true },
            )
            said.value = result.notice() ?: Notice.SimUnknown.takeIf { simUnknown }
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

    /** Summarizes the message's transcript on-device and extracts actionable to-dos/reminders. */
    fun summarize() {
        val engine = summarizer ?: return
        val shown = current ?: return
        val message = shown.item.message
        val transcript = message.transcript?.trim()
            ?.takeIf { it.isNotEmpty() && !it.equals(UNAVAILABLE_TRANSCRIPT, ignoreCase = true) }
            ?: return
        if (summarizing?.isActive == true) return
        summaryState.value = MessageSummaryState.Working
        summarizedId = message.id
        summarizing = viewModelScope.launch {
            val result = try {
                withContext(Dispatchers.Default) {
                    val line = TranscriptLine(
                        id = LineId("vm-${message.id.value}"),
                        at = Duration.ZERO,
                        speaker = Speaker.Them,
                        text = transcript,
                    )
                    engine.summarize(listOf(line))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (current?.item?.message?.id != message.id) return@launch
            if (result == null) {
                summaryState.value = MessageSummaryState.Failed
            } else {
                val ready = MessageSummaryState.Ready(
                    points = result.points,
                    todos = result.nextSteps.map(::MessageTodo),
                )
                summaryCache[message.id] = ready
                summaryState.value = ready
            }
        }
    }

    fun toggleTodo(index: Int) {
        val currentReady = summaryState.value as? MessageSummaryState.Ready ?: return
        if (index !in currentReady.todos.indices) return
        val updated = currentReady.copy(
            todos = currentReady.todos.mapIndexed { i, item ->
                if (i == index) item.copy(done = !item.done) else item
            },
        )
        summarizedId?.let { summaryCache[it] = updated }
        summaryState.value = updated
    }

    fun addTodoToCalendar(title: String, description: String) {
        said.value = when (actions.addToCalendar(title, description)) {
            ActionOutcome.Done -> null
            ActionOutcome.Simulated -> Notice.CalendarPreview(title)
            ActionOutcome.Unavailable -> Notice.NoCalendarApp
        }
    }

    fun retry() = retry.again()

    fun hidden() {
        // Nothing starts playing on a page that has been left.
        fetching?.cancel()
        summarizing?.cancel()
        player.release()
        said.value = null
    }

    override fun onCleared() = player.release()

    private companion object {
        /** Enough of the newest messages to find one that is not being deleted. */
        const val NEWEST = 5
        const val UNAVAILABLE_TRANSCRIPT = "Transcript not available"
        val summaryCache = ConcurrentHashMap<MessageId, MessageSummaryState.Ready>()
    }
}
