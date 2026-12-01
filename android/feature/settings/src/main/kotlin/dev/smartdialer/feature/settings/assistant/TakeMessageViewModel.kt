package dev.smartdialer.feature.settings.assistant

import androidx.lifecycle.viewModelScope
import dev.smartdialer.domain.data.SettingsStore
import dev.smartdialer.feature.settings.common.SettingsViewModel
import dev.smartdialer.feature.settings.ports.GreetingStudio
import dev.smartdialer.feature.settings.ports.GreetingTake
import dev.smartdialer.feature.settings.ports.SavedGreeting
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.Greeting
import dev.smartdialer.model.GreetingKind
import dev.smartdialer.model.TakeMessageSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Duration

/** Which of the two greetings. */
internal enum class GreetingSlot { Everyone, Contacts }

internal fun TakeMessageSettings.greeting(slot: GreetingSlot): Greeting =
    if (slot == GreetingSlot.Everyone) greeting else contactsGreeting

private fun TakeMessageSettings.with(slot: GreetingSlot, change: (Greeting) -> Greeting): TakeMessageSettings =
    if (slot == GreetingSlot.Everyone) {
        copy(greeting = change(greeting))
    } else {
        copy(contactsGreeting = change(contactsGreeting))
    }

private fun TakeMessageSettings.uses(file: FileRef) = greeting.recording == file || contactsGreeting.recording == file

/** A recording stops by itself here: a longer greeting would be cut when it is played to a caller. */
internal val LONGEST_GREETING: Duration = Duration.ofSeconds(60)

/** What could not be done with a greeting. */
internal enum class GreetingProblem { CannotRecord, NotSaved, CannotPlay }

/** What is being recorded or played now. */
internal data class GreetingAudio(
    val recording: GreetingSlot? = null,
    /** How long the recording has run. */
    val recorded: Duration = Duration.ZERO,
    val playing: GreetingSlot? = null,
    /** Whether the last thing that happened is that a recording stopped, to say so once. */
    val stopped: Boolean = false,
    val problem: GreetingProblem? = null,
)

internal data class TakeMessageState(val settings: TakeMessageSettings, val audio: GreetingAudio = GreetingAudio())

/**
 * When messages are taken and what callers hear. With a [studio], greetings are really recorded
 * and played. Without one, recording and playing are simulated, which only a sample page may do:
 * only a timer runs. [canRecord] is false where there is neither.
 */
internal class TakeMessageViewModel(
    private val store: SettingsStore<TakeMessageSettings>,
    val canRecord: Boolean,
    private val studio: GreetingStudio? = null,
) : SettingsViewModel() {
    private val audio = MutableStateFlow(GreetingAudio())
    private var recorder: Job? = null
    private var player: Job? = null
    private var take: GreetingTake? = null

    val state: StateFlow<TakeMessageState> =
        combine(store.value, audio, ::TakeMessageState).asState(TakeMessageState(store.value.value))

    val records: Boolean get() = studio != null

    fun setOnMissed(on: Boolean) = change { it.copy(onMissed = on) }

    fun setOnDeclined(on: Boolean) = change { it.copy(onDeclined = on) }

    fun setContactsGreetingOn(on: Boolean) {
        if (!on) {
            if (audio.value.recording == GreetingSlot.Contacts) discardRecording()
            if (audio.value.playing == GreetingSlot.Contacts) stopPlaying()
        }
        change { it.copy(contactsGreetingOn = on) }
    }

    fun setKind(slot: GreetingSlot, kind: GreetingKind) = change { all -> all.with(slot) { it.copy(kind = kind) } }

    fun setText(slot: GreetingSlot, text: String) = change { all -> all.with(slot) { it.copy(text = text) } }

    /** The permission to ask for before [toggleRecording] can record, or null. */
    fun permissionNeeded(): String? = if (audio.value.recording == null) studio?.missingPermission() else null

    /** Starts recording this greeting, or stops it and keeps it. */
    fun toggleRecording(slot: GreetingSlot) {
        if (!canRecord) return
        stopPlaying()
        when (audio.value.recording) {
            null -> startRecording(slot)

            slot -> keepRecording(slot)

            // One greeting at a time.
            else -> Unit
        }
    }

    private fun startRecording(slot: GreetingSlot) {
        if (studio != null) {
            take = studio.record()
            if (take == null) {
                audio.update { it.copy(problem = GreetingProblem.CannotRecord, stopped = false) }
                return
            }
        }
        audio.update { it.copy(recording = slot, recorded = Duration.ZERO, stopped = false, problem = null) }
        recorder = viewModelScope.launch {
            while (true) {
                delay(1_000)
                audio.update { it.copy(recorded = it.recorded.plusSeconds(1)) }
                if (studio != null && audio.value.recorded >= LONGEST_GREETING) keepRecording(slot)
            }
        }
    }

    private fun keepRecording(slot: GreetingSlot) {
        // Even the shortest recording is a second long.
        val length = maxOf(audio.value.recorded, Duration.ofSeconds(1))
        val taken = take
        take = null
        endRecording()
        if (studio == null) {
            change { all -> all.with(slot) { it.copy(kind = GreetingKind.Recorded, recordingLength = length) } }
            return
        }
        if (taken == null) return
        viewModelScope.launch {
            // To the end, even if the page is left while the file is written.
            withContext(NonCancellable) {
                val saved = try {
                    taken.keep()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
                if (saved == null) {
                    audio.update { it.copy(problem = GreetingProblem.NotSaved) }
                } else {
                    use(slot, saved, studio)
                }
            }
        }
    }

    /** Puts the new recording in the settings, and removes whichever file nothing uses then. */
    private suspend fun use(slot: GreetingSlot, saved: SavedGreeting, studio: GreetingStudio) {
        var replaced: FileRef? = null
        try {
            store.update { all ->
                replaced = all.greeting(slot).recording
                all.with(slot) {
                    it.copy(kind = GreetingKind.Recorded, recording = saved.file, recordingLength = saved.length)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            audio.update { it.copy(problem = GreetingProblem.NotSaved) }
            forget(saved.file, studio)
            return
        }
        replaced?.let { old -> if (!store.value.value.uses(old)) forget(old, studio) }
    }

    private suspend fun forget(file: FileRef, studio: GreetingStudio) {
        try {
            studio.delete(file)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // A file left behind does no harm.
        }
    }

    fun togglePlaying(slot: GreetingSlot) {
        val wasPlaying = audio.value.playing == slot
        stopPlaying()
        if (wasPlaying || !canRecord || audio.value.recording != null) return
        val greeting = store.value.value.greeting(slot)
        val length = greeting.recordingLength ?: return
        val file = greeting.recording
        if (studio != null && file == null) return
        audio.update { it.copy(playing = slot, stopped = false, problem = null) }
        player = viewModelScope.launch {
            val played = if (studio != null && file != null) {
                try {
                    studio.play(file)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    false
                }
            } else {
                delay(length.toMillis())
                true
            }
            audio.update { it.copy(playing = null, problem = GreetingProblem.CannotPlay.takeUnless { played }) }
        }
    }

    /** Stops everything, keeping nothing: for leaving the page. */
    fun stopAll() {
        if (audio.value.recording != null) discardRecording()
        stopPlaying()
    }

    override fun onCleared() {
        take?.discard()
        take = null
    }

    private fun discardRecording() {
        take?.discard()
        take = null
        endRecording()
    }

    private fun endRecording() {
        recorder?.cancel()
        audio.update { it.copy(recording = null, recorded = Duration.ZERO, stopped = true) }
    }

    private fun stopPlaying() {
        player?.cancel()
        audio.update { it.copy(playing = null) }
    }

    private fun change(change: (TakeMessageSettings) -> TakeMessageSettings) = save { store.update(change) }
}
