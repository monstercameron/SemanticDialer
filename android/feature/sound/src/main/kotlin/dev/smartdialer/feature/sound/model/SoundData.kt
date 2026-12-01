// What the view models of this module share.

package dev.smartdialer.feature.sound.model

import dev.smartdialer.domain.data.PersonPrefsRepository
import dev.smartdialer.domain.data.SettingsStore
import dev.smartdialer.feature.sound.device.DeviceTone
import dev.smartdialer.feature.sound.device.DeviceTones
import dev.smartdialer.feature.sound.pattern.chosen
import dev.smartdialer.model.PatternId
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.RingMode
import dev.smartdialer.model.RingSettings
import dev.smartdialer.model.SoundCatalog
import dev.smartdialer.model.ToneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** A page's view model, told when the page comes to the front and when it leaves. */
internal interface SoundPageModel {
    /** The page is shown: look again at what may have changed outside it. */
    fun resume()

    /** The page is left or hidden: nothing keeps playing. */
    fun pause()
}

/** The sounds outside the app, as last listed. */
internal data class DeviceToneList(val phone: List<DeviceTone>, val files: List<DeviceTone>) {
    val all: List<DeviceTone> get() = phone + files
}

/** Lists the sounds outside the app now and again on [refresh]. */
internal class DeviceToneLoader(private val tones: DeviceTones, private val scope: CoroutineScope) {
    private val mutable = MutableStateFlow<DeviceToneList?>(null)

    /** Gives nothing until the first listing is done, so that no sound looks missing before it. */
    val list: Flow<DeviceToneList> = mutable.filterNotNull()

    init {
        refresh()
    }

    fun refresh() {
        scope.launch { mutable.value = DeviceToneList(tones.phoneTones(), tones.pickedFiles()) }
    }
}

/** Makes changes, and remembers when the last one could not be saved. */
internal class Changes(private val scope: CoroutineScope) {
    private val mutable = MutableStateFlow(false)
    val failed: StateFlow<Boolean> = mutable.asStateFlow()

    // Real data throws while it cannot keep something; the page says so and goes on.
    @Suppress("TooGenericExceptionCaught")
    fun make(change: suspend () -> Unit) {
        scope.launch {
            try {
                change()
                mutable.value = false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutable.value = true
            }
        }
    }
}

/** How something rings: the words for it are chosen by the screen. */
internal data class SoundSummary(val mode: RingMode, val tone: SoundName, val pattern: SoundName)

/** What [settings] sounds like with these sounds to choose from. */
internal fun summaryOf(settings: RingSettings, catalog: SoundCatalog, device: DeviceToneList) = SoundSummary(
    mode = settings.mode,
    tone = ToneBook(catalog.tones, device.all).name(settings.tone),
    pattern = catalog.patterns.chosen(settings.pattern).soundName,
)

/** Chooses a tone for [person], where null means "same as everyone", or for everyone. */
internal suspend fun chooseTone(
    person: PersonId?,
    tone: ToneId?,
    prefs: PersonPrefsRepository,
    ring: SettingsStore<RingSettings>,
) {
    if (person != null) {
        prefs.update(person) { it.copy(sound = it.sound.copy(tone = tone)) }
    } else if (tone != null) {
        ring.update { it.copy(tone = tone) }
    }
}

/**
 * Takes a removed [tone] away from whoever chose it: a person goes back to "same as everyone", and
 * everyone to the default tone.
 */
internal suspend fun forgetTone(tone: ToneId, prefs: PersonPrefsRepository, ring: SettingsStore<RingSettings>) {
    ring.update { if (it.tone.plain() == tone) it.copy(tone = RingSettings().tone) else it }
    val chose = prefs.changed().first().filterValues { it.sound.tone?.plain() == tone }
    chose.keys.forEach { chooseTone(it, null, prefs, ring) }
}

/** Chooses a melody for [person], where null means "same as everyone", or for everyone. */
internal suspend fun choosePattern(
    person: PersonId?,
    pattern: PatternId?,
    prefs: PersonPrefsRepository,
    ring: SettingsStore<RingSettings>,
) {
    if (person != null) {
        prefs.update(person) { it.copy(sound = it.sound.copy(pattern = pattern)) }
    } else if (pattern != null) {
        ring.update { it.copy(pattern = pattern) }
    }
}
