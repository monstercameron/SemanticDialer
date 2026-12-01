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
import kotlinx.coroutines.Dispatchers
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
import kotlinx.coroutines.withContext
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

/** How discarding a call's records is going. */
internal sealed interface DiscardStatus {
    data object Working : DiscardStatus

    data class Done(val report: DiscardReport) : DiscardStatus
}

/** What became of copying the notes. */
internal sealed interface CopyStatus {
    data object Copied : CopyStatus

    /** The clipboard refused [text], which the page then shows for selecting by hand. */
    data class Blocked(val text: String) : CopyStatus
}

/** How much of a recording's end is played for a moment at or just past it. */
private val END_MARGIN: Duration = Duration.ofSeconds(1)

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

    private val discarding = MutableStateFlow<DiscardStatus?>(null)
    val discardStatus: StateFlow<DiscardStatus?> = discarding.asStateFlow()
    private val discarder = DiscardCall(notes, transcripts, recordings)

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

    /**
     * Deletes everything saved about the call shown, once the user has confirmed it: see
     * [DiscardCall]. Nothing happens for another call, or while one of its recordings is being made.
     */
    fun discard(id: CallId) {
        val shown = current?.takeIf { it.id == id && !it.recordingInProgress } ?: return
        if (discarding.value == DiscardStatus.Working) return
        discarding.value = DiscardStatus.Working
        player.release()
        clearMessages()
        // After the changes already asked for, so that none of them arrives to find its notes gone.
        editor.afterEdits { discarding.value = DiscardStatus.Done(discarder(shown.id)) }
    }

    /** Stops saying how a discard went. */
    fun dismissDiscard() {
        if (discarding.value is DiscardStatus.Done) discarding.value = null
    }

    /** Readies the player and the editor for what is shown. */
    private fun follow(shown: NotesShown.Call?) {
        current = shown
        editor.read(shown)
        if (shown == null) {
            player.release()
            return
        }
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

    /** Moves [by] this much, on into the next or the previous recording of the call past an end. */
    fun skip(by: Duration) {
        val now = player.state.value
        val target = now.position + by
        val shown = current
        val at = shown?.recordings?.indexOfFirst { it.id == shown.recording?.id } ?: -1
        val step = when {
            at < 0 -> 0
            target.isNegative -> -1
            !by.isNegative && now.duration > Duration.ZERO && target >= now.duration -> 1
            else -> 0
        }
        val other = shown?.recordings?.getOrNull(at + step)?.takeIf { step != 0 }
        if (shown == null || other == null) {
            player.seekTo(target)
            return
        }
        select(shown, other)
        player.seekTo(if (step < 0) other.duration + target else target - now.duration)
        if (now.playing) player.play()
    }

    fun setSpeed(speed: Float) = player.setSpeed(speed)

    /** Plays from the time [at] in the call, if saved sound holds that moment. */
    fun playFrom(at: Duration) {
        val shown = current?.takeIf { it.canPlay(at) } ?: return
        val audio = shown.recordingAt(at)
        if (audio == null) {
            // A sample call, whose pretend sound is the whole call.
            player.playFrom(at)
            return
        }
        if (audio.id != shown.recording?.id) select(shown, audio)
        var position = at - shown.startOf(audio)
        // A moment just past the end plays the end; from the end itself, playing would start over.
        if (!audio.duration.isZero && position >= audio.duration) position = audio.duration - END_MARGIN
        player.playFrom(position.coerceAtLeast(Duration.ZERO))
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

    /** [copy], with the text made by [make] off the main thread: a long transcript takes a while. */
    fun copyMade(label: String, make: () -> String) {
        viewModelScope.launch { copy(label, withContext(Dispatchers.Default) { make() }) }
    }

    /** [share], with the text made by [make] off the main thread. */
    fun shareMade(title: String, make: () -> String) {
        viewModelScope.launch { share(title, withContext(Dispatchers.Default) { make() }) }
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
        // A report of what could not be deleted waits to be read.
        if ((discarding.value as? DiscardStatus.Done)?.report?.complete == true) dismissDiscard()
    }

    override fun onCleared() = player.release()
}
