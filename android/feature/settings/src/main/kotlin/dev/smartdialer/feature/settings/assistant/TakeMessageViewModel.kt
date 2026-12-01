package dev.smartdialer.feature.settings.assistant

import androidx.lifecycle.viewModelScope
import dev.smartdialer.domain.data.SettingsStore
import dev.smartdialer.feature.settings.common.SettingsViewModel
import dev.smartdialer.model.Greeting
import dev.smartdialer.model.GreetingKind
import dev.smartdialer.model.TakeMessageSettings
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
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

/** What is being recorded or played now. */
internal data class GreetingAudio(
    val recording: GreetingSlot? = null,
    /** How long the recording has run. */
    val recorded: Duration = Duration.ZERO,
    val playing: GreetingSlot? = null,
    /** Whether the last thing that happened is that a recording stopped, to say so once. */
    val stopped: Boolean = false,
)

internal data class TakeMessageState(val settings: TakeMessageSettings, val audio: GreetingAudio = GreetingAudio())

/**
 * When messages are taken and what callers hear. Recording and playing are simulated, which only a
 * sample page may do: only a timer runs, and no sound is recorded or played. [canRecord] is false
 * for real data until there is a recorder.
 */
internal class TakeMessageViewModel(private val store: SettingsStore<TakeMessageSettings>, val canRecord: Boolean) :
    SettingsViewModel() {
    private val audio = MutableStateFlow(GreetingAudio())
    private var recorder: Job? = null
    private var player: Job? = null

    val state: StateFlow<TakeMessageState> =
        combine(store.value, audio, ::TakeMessageState).asState(TakeMessageState(store.value.value))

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

    /** Starts recording this greeting, or stops it and keeps it. */
    fun toggleRecording(slot: GreetingSlot) {
        if (!canRecord) return
        stopPlaying()
        val now = audio.value
        when (now.recording) {
            null -> {
                audio.update { it.copy(recording = slot, recorded = Duration.ZERO, stopped = false) }
                recorder = viewModelScope.launch {
                    while (true) {
                        delay(1_000)
                        audio.update { it.copy(recorded = it.recorded.plusSeconds(1)) }
                    }
                }
            }

            slot -> {
                // Even the shortest recording is a second long.
                val length = maxOf(now.recorded, Duration.ofSeconds(1))
                discardRecording()
                change { all -> all.with(slot) { it.copy(kind = GreetingKind.Recorded, recordingLength = length) } }
            }

            // One greeting at a time.
            else -> Unit
        }
    }

    fun togglePlaying(slot: GreetingSlot) {
        val wasPlaying = audio.value.playing == slot
        stopPlaying()
        if (wasPlaying || !canRecord || audio.value.recording != null) return
        val length = store.value.value.greeting(slot).recordingLength ?: return
        audio.update { it.copy(playing = slot, stopped = false) }
        player = viewModelScope.launch {
            delay(length.toMillis())
            audio.update { it.copy(playing = null) }
        }
    }

    /** Stops everything, keeping nothing: for leaving the page. */
    fun stopAll() {
        if (audio.value.recording != null) discardRecording()
        stopPlaying()
    }

    private fun discardRecording() {
        recorder?.cancel()
        audio.update { it.copy(recording = null, recorded = Duration.ZERO, stopped = true) }
    }

    private fun stopPlaying() {
        player?.cancel()
        audio.update { it.copy(playing = null) }
    }

    private fun change(change: (TakeMessageSettings) -> TakeMessageSettings) = save { store.update(change) }
}
