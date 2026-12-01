package dev.smartdialer.feature.sound.model

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.PersonPrefsRepository
import dev.smartdialer.domain.data.SettingsStore
import dev.smartdialer.domain.data.SoundRepository
import dev.smartdialer.feature.sound.device.PlaybackDevices
import dev.smartdialer.model.PatternId
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.RingSettings
import dev.smartdialer.model.VibrationPattern
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

internal data class VibrationState(
    /** The page chooses for one person, not for everyone. */
    val forPerson: Boolean,
    val personName: String? = null,
    /** The chosen melody; null means "same as everyone". */
    val chosen: PatternId?,
    val yours: List<VibrationPattern> = emptyList(),
    val builtIn: List<VibrationPattern> = emptyList(),
    val canVibrate: Boolean = true,
    val strengthControl: Boolean = true,
    val preview: PreviewState = PreviewState(),
    val saveFailed: Boolean = false,
)

/** The vibration melodies for [person], or for everyone when null. */
internal class VibrationViewModel(
    private val person: PersonId?,
    contacts: ContactRepository,
    private val prefs: PersonPrefsRepository,
    sounds: SoundRepository,
    private val ring: SettingsStore<RingSettings>,
    devices: PlaybackDevices,
) : ViewModel(),
    SoundPageModel {
    private val changes = Changes(viewModelScope)
    private val preview = PreviewController(devices, viewModelScope)

    private val chosen = if (person == null) {
        ring.value.map { it.pattern }
    } else {
        prefs.prefs(person).map { it.sound.pattern }
    }

    private val name = if (person == null) flowOf(null) else contacts.person(person).map { it?.name }

    private val lists = combine(sounds.catalog(), name) { catalog, personName ->
        val (builtIn, yours) = catalog.patterns.partition { it.builtIn }
        VibrationState(
            forPerson = person != null,
            personName = personName,
            chosen = null,
            yours = yours,
            builtIn = builtIn,
            canVibrate = devices.vibrator.present,
            strengthControl = devices.vibrator.strengthControl,
        )
    }

    val state: StateFlow<VibrationState?> =
        combine(lists, chosen, preview.state, changes.failed) { page, pattern, playing, failed ->
            page.copy(chosen = pattern, preview = playing, saveFailed = failed)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MILLIS), null)

    /** Null is "same as everyone". */
    fun pick(pattern: PatternId?) = changes.make { choosePattern(person, pattern, prefs, ring) }

    fun play(pattern: VibrationPattern) = preview.toggle(PreviewRequest(pattern.id.value, pattern = pattern))

    override fun resume() = Unit

    override fun pause() = preview.stop()

    override fun onCleared() = preview.stop()
}
