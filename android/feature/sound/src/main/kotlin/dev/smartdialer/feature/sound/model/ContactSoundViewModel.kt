package dev.smartdialer.feature.sound.model

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.PersonPrefsRepository
import dev.smartdialer.domain.data.PortraitRepository
import dev.smartdialer.domain.data.SettingsStore
import dev.smartdialer.domain.data.SoundRepository
import dev.smartdialer.feature.sound.device.SoundDevices
import dev.smartdialer.feature.sound.pattern.chosen
import dev.smartdialer.feature.sound.ring.sounds
import dev.smartdialer.feature.sound.ring.vibrates
import dev.smartdialer.model.Person
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonSound
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RingMode
import dev.smartdialer.model.RingSettings
import dev.smartdialer.model.VibrationPattern
import dev.smartdialer.model.soundVideo
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn

private const val TRY_KEY = "try"

internal data class ContactSoundState(
    /** False when there is no person with this id. */
    val found: Boolean,
    val name: String?,
    val number: PhoneNumber?,
    /** The person's own choices. */
    val own: PersonSound,
    /** How everyone without their own choice rings. */
    val everyoneMode: RingMode,
    /** How this person rings. */
    val effective: SoundSummary,
    val steps: List<Int>,
    val preview: PreviewState = PreviewState(),
    val saveFailed: Boolean = false,
    /** The sound of their portrait's video rings instead of any ringtone. */
    val videoSound: Boolean = false,
) {
    val playing: Boolean get() = preview.key == TRY_KEY
}

/** One person's ringing choices, and trying them out. */
internal class ContactSoundViewModel(
    private val person: PersonId,
    contacts: ContactRepository,
    private val prefs: PersonPrefsRepository,
    sounds: SoundRepository,
    ring: SettingsStore<RingSettings>,
    private val devices: SoundDevices,
    portraits: PortraitRepository,
) : ViewModel(),
    SoundPageModel {
    private val device = DeviceToneLoader(devices.tones, viewModelScope)
    private val changes = Changes(viewModelScope)
    private val preview = PreviewController(devices.playback, viewModelScope)

    /** What "Try it" plays now. */
    private var trial: PreviewRequest? = null

    private data class Loaded(val state: ContactSoundState, val trial: PreviewRequest)

    private val loaded = combine(
        contacts.person(person),
        prefs.prefs(person),
        ring.value,
        sounds.catalog(),
        device.list,
    ) { found: Person?, personPrefs, everyone, catalog, deviceTones ->
        val own = personPrefs.sound
        val settings = everyone.withChoicesOf(own)
        val pattern: VibrationPattern = catalog.patterns.chosen(settings.pattern)
        val uri = ToneUris(deviceTones).of(settings.tone) ?: devices.playback.builtIn.uri(settings.tone.plain())
        Loaded(
            ContactSoundState(
                found = found != null,
                name = found?.name,
                number = found?.numbers?.firstOrNull()?.number,
                own = own,
                everyoneMode = everyone.mode,
                effective = summaryOf(settings, catalog, deviceTones),
                steps = pattern.steps,
            ),
            PreviewRequest(
                key = TRY_KEY,
                tone = ToneRequest(uri ?: devices.playback.defaultTone, standIn = uri == null)
                    .takeIf { settings.mode.sounds },
                pattern = pattern.takeIf { settings.mode.vibrates },
                loopTone = true,
                startQuiet = settings.startQuiet,
            ),
        )
    }

    // Portraits that cannot be read leave the page as it is without one.
    private val videoSound = portraits.saved()
        .map { it[person]?.soundVideo != null }
        .onStart { emit(false) }
        .catch { emit(false) }

    val state: StateFlow<ContactSoundState?> =
        combine(loaded, preview.state, changes.failed, videoSound) { now, playing, failed, video ->
            trial = now.trial
            now.state.copy(preview = playing, saveFailed = failed, videoSound = video)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MILLIS), null)

    fun tryIt() {
        trial?.let(preview::toggle)
    }

    /** Null goes back to everyone's choice. */
    fun setMode(mode: RingMode?) {
        preview.stop()
        changes.make { prefs.update(person) { it.copy(sound = it.sound.copy(mode = mode)) } }
    }

    fun setRingThroughSilent(allowed: Boolean) {
        changes.make { prefs.update(person) { it.copy(sound = it.sound.copy(ringThroughSilent = allowed)) } }
    }

    fun reset() {
        preview.stop()
        changes.make { prefs.update(person) { it.copy(sound = PersonSound()) } }
    }

    override fun resume() = device.refresh()

    override fun pause() = preview.stop()

    override fun onCleared() = preview.stop()
}
