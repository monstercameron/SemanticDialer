package dev.smartdialer.feature.records.notes

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.data.CallNotesRepository
import dev.smartdialer.domain.data.TranscriptRepository
import dev.smartdialer.domain.platform.IdSource
import dev.smartdialer.feature.records.common.ActionOutcome
import dev.smartdialer.feature.records.common.Load
import dev.smartdialer.feature.records.common.Notice
import dev.smartdialer.feature.records.common.Retry
import dev.smartdialer.feature.records.common.SystemActions
import dev.smartdialer.feature.records.common.attempt
import dev.smartdialer.feature.records.common.valueOrNull
import dev.smartdialer.feature.records.messages.STOP_AFTER_MILLIS
import dev.smartdialer.feature.records.player.Player
import dev.smartdialer.feature.records.player.PlayerFactory
import dev.smartdialer.feature.records.player.PlayerState
import dev.smartdialer.feature.records.player.playFrom
import dev.smartdialer.feature.records.player.togglePlay
import dev.smartdialer.model.CallId
import dev.smartdialer.model.FileRef
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Duration

/** Whether the features behind parts of the notes work. */
@Immutable
internal data class NotesCapability(
    /** Summaries and call notes. */
    val summaries: CapabilityState = CapabilityState.Available,
    val transcripts: CapabilityState = CapabilityState.Available,
)

internal data class CallNotesState(
    val load: Load<NotesShown> = Load.Loading,
    val capability: NotesCapability = NotesCapability(),
)

/** What became of copying the notes. */
internal sealed interface CopyStatus {
    data object Copied : CopyStatus

    /** The clipboard refused [text], which the page then shows for selecting by hand. */
    data class Blocked(val text: String) : CopyStatus
}

internal class CallNotesViewModel(
    private val id: CallId?,
    private val source: CallNotesSource,
    notes: CallNotesRepository,
    transcripts: TranscriptRepository,
    ids: IdSource,
    private val actions: SystemActions,
    capability: Flow<NotesCapability>,
    players: PlayerFactory,
) : ViewModel() {
    private val player: Player = players.create(viewModelScope)
    val playback: StateFlow<PlayerState> = player.state

    private val said = MutableStateFlow<Notice?>(null)
    val notice: StateFlow<Notice?> = said.asStateFlow()

    val editor = NotesEditor(viewModelScope, notes, transcripts, ids) { said.value = Notice.SaveFailed }

    private val copy = MutableStateFlow<CopyStatus?>(null)
    val copyStatus: StateFlow<CopyStatus?> = copy.asStateFlow()

    private val front = MutableStateFlow(false)
    private val retry = Retry()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val read = retry.load { front.flatMapLatest { source.shown(id, it) }.distinctUntilChanged() }
        .onEach { follow(it.valueOrNull as? NotesShown.Call) }

    val state: StateFlow<CallNotesState> = combine(read, capability, ::CallNotesState)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_AFTER_MILLIS), CallNotesState())

    private var following: CallId? = null
    private var current: NotesShown.Call? = null

    /** Readies the player and the editor for what is shown. */
    private fun follow(shown: NotesShown.Call?) {
        current = shown
        editor.read(shown)
        if (shown == null) return
        if (following != shown.id) {
            // Nothing said or offered about the last call applies to this one.
            if (following != null) clearMessages()
            following = shown.id
        }
        if (shown.playable) {
            // A sample call has no file, so its id stands in to tell one from another.
            player.load(shown.recording?.audio ?: FileRef(shown.id.value), shown.audioLength)
        } else {
            player.release()
        }
    }

    fun setFront(inFront: Boolean) {
        front.value = inFront
    }

    fun playPause() = player.togglePlay()

    fun seekTo(position: Duration) = player.seekTo(position)

    fun skip(by: Duration) = player.seekTo(player.state.value.position.plus(by))

    fun setSpeed(speed: Float) = player.setSpeed(speed)

    /** Plays from the time [at] in the call. */
    fun playFrom(at: Duration) {
        val shown = current?.takeIf { it.playable } ?: return
        player.playFrom(at.minus(shown.audioStart))
    }

    fun copy(label: String, text: String) {
        copy.value = if (actions.copy(label, text) == ActionOutcome.Unavailable) {
            CopyStatus.Blocked(text)
        } else {
            CopyStatus.Copied
        }
    }

    fun share(title: String, text: String) {
        said.value = if (actions.share(title, text) == ActionOutcome.Unavailable) Notice.ShareFailed else null
    }

    fun addToCalendar(title: String, description: String) {
        said.value = when (actions.addToCalendar(title, description)) {
            ActionOutcome.Done -> null
            ActionOutcome.Simulated -> Notice.CalendarPreview(title)
            ActionOutcome.Unavailable -> Notice.NoCalendarApp
        }
    }

    /** Starts notes for the call asked for, which has none yet. */
    fun startNotes() {
        val missing = state.value.load.valueOrNull as? NotesShown.Missing ?: return
        val call = missing.call?.takeIf { missing.canStart } ?: return
        said.value = null
        viewModelScope.launch {
            var started = false
            if (!attempt { started = source.start(call) } || !started) said.value = Notice.SaveFailed
        }
    }

    fun retry() = retry.again()

    private fun clearMessages() {
        said.value = null
        copy.value = null
        editor.dismissUndo()
    }

    fun hidden() {
        player.release()
        clearMessages()
    }

    override fun onCleared() = player.release()
}
