package dev.smartdialer.feature.sound.editor

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.smartdialer.domain.data.PersonPrefsRepository
import dev.smartdialer.domain.data.SettingsStore
import dev.smartdialer.domain.data.SoundRepository
import dev.smartdialer.domain.platform.IdSource
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.feature.sound.device.SoundDevices
import dev.smartdialer.feature.sound.model.Changes
import dev.smartdialer.feature.sound.model.PreviewController
import dev.smartdialer.feature.sound.model.PreviewRequest
import dev.smartdialer.feature.sound.model.STOP_MILLIS
import dev.smartdialer.feature.sound.model.SoundPageModel
import dev.smartdialer.feature.sound.model.choosePattern
import dev.smartdialer.feature.sound.pattern.TapTake
import dev.smartdialer.feature.sound.pattern.nextStrength
import dev.smartdialer.feature.sound.pattern.painted
import dev.smartdialer.feature.sound.pattern.resized
import dev.smartdialer.model.PatternId
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.RingSettings
import dev.smartdialer.model.VibrationPattern
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Duration

/** The key the editor's own melody plays under. */
internal const val DRAFT_KEY = "draft"

/**
 * The editor of the melody [source], or of a new one when null. Saving also chooses it for
 * [person], or for everyone when null. The draft is kept in [saved] until [discard].
 */
internal class VibrationEditorViewModel(
    private val source: PatternId?,
    private val person: PersonId?,
    private val sounds: SoundRepository,
    private val prefs: PersonPrefsRepository,
    private val ring: SettingsStore<RingSettings>,
    private val ids: IdSource,
    private val time: TimeSource,
    private val devices: SoundDevices,
    private val saved: SavedStateHandle,
) : ViewModel(),
    SoundPageModel,
    EditorActions {
    private val draft = MutableStateFlow<EditorState?>(null)
    private val changes = Changes(viewModelScope)
    private val preview = PreviewController(devices.playback, viewModelScope)
    private val follower = ToneFollower(sounds, prefs, ring, devices)
    private val take = TapTake()
    private var takeEnd: Job? = null
    private var following: Job? = null
    private var loading: Job? = null
    private var saving = false

    /** The user's own melody being edited, which saving replaces. */
    private var own: PatternId? = null

    val state: StateFlow<EditorState?> = combine(draft, preview.state, changes.failed) { now, playing, failed ->
        now?.copy(preview = playing, saveFailed = failed)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MILLIS), null)

    /** Loads the melody, unless a draft is already open. */
    fun enter() {
        if (draft.value != null || loading?.isActive == true) return
        loading = viewModelScope.launch {
            val draftStore = DraftStore(saved)
            val opened = openDraft(source, sounds)
            own = opened.own
            draft.value = draftStore.restore(opened.state).copy(canVibrate = devices.playback.vibrator.present)
        }
    }

    /** Throws the draft away, once the page has been left for good. */
    fun discard() {
        stopAll()
        loading?.cancel()
        DraftStore(saved).clear()
        draft.value = null
    }

    private fun edit(change: (EditorState) -> EditorState) {
        draft.update { now -> now?.let(change) }
        draft.value?.let { DraftStore(saved).keep(it) }
    }

    /** Speed, length, clearing and saving end whatever is playing, recording or being followed. */
    private fun interrupt(change: (EditorState) -> EditorState) {
        stopAll()
        edit { change(it).copy(followed = null) }
    }

    private fun stopAll() {
        preview.stop()
        takeEnd?.cancel()
        take.cancel()
        cancelFollowing()
        draft.update { it?.copy(recording = false) }
    }

    /** What the user draws or taps is never replaced by a ringtone still being read. */
    private fun cancelFollowing() {
        following?.cancel()
        draft.update { it?.copy(following = false) }
    }

    private fun request(now: EditorState) = PreviewRequest(DRAFT_KEY, pattern = now.pattern(PatternId(DRAFT_KEY)))

    override fun setName(name: String) = edit { it.copy(name = name) }

    override fun setBrush(strength: Int) = edit { it.copy(brush = strength) }

    override fun paint(step: Int, strength: Int) {
        cancelFollowing()
        val before = draft.value?.steps
        edit { it.copy(steps = it.steps.painted(step, strength), followed = null) }
        val now = draft.value ?: return
        // What plays is what is drawn.
        if (now.steps != before) preview.replace(request(now))
    }

    override fun cycle(step: Int) {
        val level = draft.value?.steps?.getOrNull(step) ?: return
        paint(step, nextStrength(level))
    }

    override fun setSpeed(stepMillis: Int) = interrupt { it.copy(stepMillis = stepMillis) }

    override fun setLength(steps: Int) = interrupt { it.copy(steps = it.steps.resized(steps)) }

    override fun clear() = interrupt { it.copy(steps = List(it.steps.size) { 0 }) }

    override fun press() {
        val now = draft.value ?: return
        preview.stop()
        cancelFollowing()
        val starting = !take.recording
        take.press(millis())
        if (!starting) return
        draft.update { it?.copy(recording = true, followed = null) }
        takeEnd = viewModelScope.launch {
            delay(now.steps.size.toLong() * now.stepMillis)
            edit {
                val steps = take.finish(millis(), it.steps.size, it.stepMillis, it.brush)
                it.copy(steps = steps, recording = false)
            }
        }
    }

    override fun lift() {
        take.lift(millis(), draft.value?.stepMillis ?: return)
    }

    private fun millis() = time.elapsed().toMillis()

    override fun togglePlay() {
        val now = draft.value ?: return
        takeEnd?.cancel()
        take.cancel()
        draft.update { it?.copy(recording = false) }
        preview.toggle(request(now))
    }

    // Reading the data or the sound may fail in many ways, and each only means "cannot be read".
    @Suppress("TooGenericExceptionCaught")
    override fun follow() {
        val now = draft.value ?: return
        stopAll()
        draft.update { it?.copy(following = true, followed = null) }
        following = viewModelScope.launch {
            val result = try {
                follower.follow(person, now.stepMillis)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Followed.Unreadable
            }
            // A melody that was playing or being recorded ends before its steps are replaced.
            preview.stop()
            takeEnd?.cancel()
            take.cancel()
            edit {
                it.copy(
                    steps = (result as? Followed.Made)?.steps ?: it.steps,
                    recording = false,
                    following = false,
                    followed = result,
                )
            }
        }
    }

    override fun save(name: String) {
        // A second press must not save a second copy.
        if (saving) return
        interrupt { it }
        val now = draft.value ?: return
        val id = own ?: PatternId(ids.newId())
        saving = true
        changes.make {
            try {
                sounds.save(now.pattern(id).copy(name = name))
                own = id
                choosePattern(person, id, prefs, ring)
                draft.update { it?.copy(finished = true) }
            } finally {
                saving = false
            }
        }
    }

    override fun delete() {
        val id = own ?: return
        stopAll()
        changes.make {
            sounds.deletePattern(id)
            draft.update { it?.copy(finished = true) }
        }
    }

    override fun resume() = enter()

    /** A recording is dropped when the page is hidden, but the draft stays. */
    override fun pause() = stopAll()

    override fun onCleared() = preview.stop()
}

private fun EditorState.pattern(id: PatternId) =
    VibrationPattern(id, name.orEmpty(), Duration.ofMillis(stepMillis.toLong()), steps)
