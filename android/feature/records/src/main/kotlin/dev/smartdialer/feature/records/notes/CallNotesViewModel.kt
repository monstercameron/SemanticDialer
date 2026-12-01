package dev.smartdialer.feature.records.notes

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.data.CallNotesRepository
import dev.smartdialer.domain.data.RecordingRepository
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
import dev.smartdialer.model.Recording
import dev.smartdialer.model.RecordingId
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
    private val transcripts: TranscriptRepository,
    private val recordings: RecordingRepository,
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

    /** The recording chosen for playing; one of another call counts for nothing. */
    private val chosen = MutableStateFlow<RecordingId?>(null)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val read = retry.load {
        combine(front.flatMapLatest { source.shown(id, it) }, chosen) { shown, pick ->
            if (shown is NotesShown.Call) shown.copy(selected = pick) else shown
        }.distinctUntilChanged()
    }.onEach { follow(it.valueOrNull as? NotesShown.Call) }

    val state: StateFlow<CallNotesState> = combine(read, capability, ::CallNotesState)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_AFTER_MILLIS), CallNotesState())

    private var following: CallId? = null
    private var current: NotesShown.Call? = null

    init {
        // When one recording has played to its end, the call's next one follows.
        viewModelScope.launch {
            var playing = false
            player.state.collect { now ->
                val ended = playing && !now.playing && now.problem == null &&
                    now.duration > Duration.ZERO && now.position >= now.duration
                playing = now.playing
                if (ended) playNext()
            }
        }
    }

    private fun playNext() {
        val shown = current ?: return
        val at = shown.recordings.indexOfFirst { it.id == shown.recording?.id }
        val next = shown.recordings.getOrNull(at + 1)?.takeIf { at >= 0 } ?: return
        select(shown, next)
        player.togglePlay()
    }

    /** Readies the player for [audio] of the call shown. */
    private fun select(shown: NotesShown.Call, audio: Recording) {
        chosen.value = audio.id
        current = shown.copy(selected = audio.id)
        player.load(audio.audio, audio.duration)
    }

    /** Chooses one of the call's recordings and plays it, with those after it. */
    fun play(id: RecordingId) {
        val shown = current ?: return
        val audio = shown.recordings.firstOrNull { it.id == id } ?: return
        select(shown, audio)
        if (!player.state.value.playing) player.togglePlay()
    }

    /**
     * Removes a recording for good, once the user has confirmed it. With the call's last recording
     * its transcript goes too; notes and summary stay.
     */
    fun deleteRecording(id: RecordingId) {
        val shown = current ?: return
        if (shown.recordings.none { it.id == id }) return
        val last = shown.recordings.size == 1
        player.release()
        viewModelScope.launch {
            val removed = attempt {
                recordings.delete(id)
                if (last) transcripts.delete(shown.id)
            }
            if (!removed) said.value = Notice.SaveFailed
        }
    }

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
        val audio = shown.recordingAt(at)
        if (audio != null && audio.id != shown.recording?.id) select(shown, audio)
        player.playFrom(at.minus(audio?.let(shown::startOf) ?: Duration.ZERO))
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
