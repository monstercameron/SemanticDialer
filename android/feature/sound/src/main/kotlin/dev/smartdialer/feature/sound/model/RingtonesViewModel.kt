package dev.smartdialer.feature.sound.model

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.PersonPrefsRepository
import dev.smartdialer.domain.data.SettingsStore
import dev.smartdialer.domain.data.SoundRepository
import dev.smartdialer.feature.sound.device.DeviceTone
import dev.smartdialer.feature.sound.device.SoundDevices
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.RingSettings
import dev.smartdialer.model.ToneId
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Finds the address of a tone's audio. */
internal class ToneUris(private val device: DeviceToneList) {
    /** The address of [id]'s audio, or null for a tone that has none. A lost file keeps its own. */
    fun of(id: ToneId): String? = device.all.firstOrNull { it.id == id.plain() }?.uri ?: id.deviceUri()
}

/** One tone to choose; a null [uri] has no audio of its own. */
internal data class ToneRow(val id: ToneId, val name: SoundName, val uri: String? = null)

internal data class RingtonesState(
    /** The page chooses for one person, not for everyone. */
    val forPerson: Boolean,
    val personName: String? = null,
    /** The chosen tone; null means "same as everyone". */
    val chosen: ToneId?,
    val files: List<ToneRow> = emptyList(),
    val phone: List<ToneRow> = emptyList(),
    val builtIn: List<ToneRow> = emptyList(),
    val preview: PreviewState = PreviewState(),
    val saveFailed: Boolean = false,
    /** The last picked file could not be added. */
    val addFailed: Boolean = false,
    /** The last file to be removed is still there. */
    val removeFailed: Boolean = false,
) {
    /** The chosen sound is no longer there, so calls ring with the default. */
    val chosenMissing: Boolean
        get() = chosen != null && (files + phone + builtIn).none { it.id.plain() == chosen }
}

/** The ringtone picker for [person], or for everyone when null. */
internal class RingtonesViewModel(
    private val person: PersonId?,
    contacts: ContactRepository,
    private val prefs: PersonPrefsRepository,
    sounds: SoundRepository,
    private val ring: SettingsStore<RingSettings>,
    private val devices: SoundDevices,
) : ViewModel(),
    SoundPageModel {
    private val device = DeviceToneLoader(devices.tones, viewModelScope)
    private val changes = Changes(viewModelScope)
    private val preview = PreviewController(devices.playback, viewModelScope)
    private val addFailed = MutableStateFlow(false)
    private val removeFailed = MutableStateFlow(false)

    /** A preview whose sound is still being made. */
    private var starting: Job? = null

    private val chosen = if (person == null) {
        ring.value.map { it.tone.plain() }
    } else {
        prefs.prefs(person).map { it.sound.tone?.plain() }
    }

    private val name = if (person == null) flowOf(null) else contacts.person(person).map { it?.name }

    private val lists = combine(sounds.catalog(), device.list, name) { catalog, deviceTones, personName ->
        RingtonesState(
            forPerson = person != null,
            personName = personName,
            chosen = null,
            files = deviceTones.files.map(::row),
            phone = deviceTones.phone.map(::row),
            builtIn = catalog.tones.map { ToneRow(it.id, it.soundName) },
        )
    }

    private val fileFailures = combine(addFailed, removeFailed, ::Pair)

    val state: StateFlow<RingtonesState?> =
        combine(lists, chosen, preview.state, changes.failed, fileFailures) { page, tone, playing, failed, files ->
            val (notAdded, notRemoved) = files
            page.copy(
                chosen = tone,
                preview = playing,
                saveFailed = failed,
                addFailed = notAdded,
                removeFailed = notRemoved,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MILLIS), null)

    private fun row(tone: DeviceTone) = ToneRow(tone.id, SoundName.Text(tone.name), tone.uri)

    /** Null is "same as everyone". */
    fun pick(tone: ToneId?) = changes.make { chooseTone(person, tone, prefs, ring) }

    /** Plays [row], or stops it when it is playing. */
    fun play(row: ToneRow) {
        starting?.cancel()
        starting = viewModelScope.launch {
            val uri = row.uri ?: devices.playback.builtIn.uri(row.id.plain())
            preview.toggle(PreviewRequest(row.id.value, tone = ToneRequest(uri)))
        }
    }

    /** Removes the app's copy of a picked file. Whoever chose it goes back to the usual tone. */
    fun removeFile(row: ToneRow) {
        val uri = row.uri ?: return
        stopPreview()
        viewModelScope.launch {
            val removed = devices.tones.remove(uri)
            removeFailed.value = !removed
            if (removed) {
                changes.make { forgetTone(row.id.plain(), prefs, ring) }
                device.refresh()
            }
        }
    }

    /** Keeps the file the system picker returned, and chooses it. */
    fun addFile(uri: String) {
        viewModelScope.launch {
            val tone = devices.tones.keep(uri)
            addFailed.value = tone == null
            if (tone != null) {
                device.refresh()
                pick(tone.id)
            }
        }
    }

    override fun resume() = device.refresh()

    override fun pause() = stopPreview()

    override fun onCleared() = stopPreview()

    private fun stopPreview() {
        starting?.cancel()
        preview.stop()
    }
}
