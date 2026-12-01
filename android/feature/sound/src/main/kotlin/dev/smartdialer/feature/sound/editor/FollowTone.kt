// "Follow ringtone": the strengths that follow the sound someone's calls ring with.

package dev.smartdialer.feature.sound.editor

import dev.smartdialer.domain.data.PersonPrefsRepository
import dev.smartdialer.domain.data.SettingsStore
import dev.smartdialer.domain.data.SoundRepository
import dev.smartdialer.feature.sound.device.SoundDevices
import dev.smartdialer.feature.sound.model.SoundName
import dev.smartdialer.feature.sound.model.ToneBook
import dev.smartdialer.feature.sound.model.deviceUri
import dev.smartdialer.feature.sound.model.id
import dev.smartdialer.feature.sound.model.plain
import dev.smartdialer.feature.sound.pattern.stepsFollowing
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.RingSettings
import kotlinx.coroutines.flow.first

/** The length of a melody made from a ringtone: the long one. */
internal const val FOLLOW_LENGTH = 32

/** What following a ringtone came to. */
internal sealed interface Followed {
    /** [steps] follow the sound called [tone]. */
    data class Made(val tone: SoundName, val steps: List<Int>) : Followed

    /** The part of the sound that would be followed is silent. */
    data object Silent : Followed

    /** The sound cannot be found, opened or decoded. */
    data object Unreadable : Followed
}

/** Reads the ringtone chosen for someone and turns its loudness into strengths. */
internal class ToneFollower(
    private val sounds: SoundRepository,
    private val prefs: PersonPrefsRepository,
    private val ring: SettingsStore<RingSettings>,
    private val devices: SoundDevices,
) {
    /**
     * [FOLLOW_LENGTH] steps of [stepMillis] after the sound that [person], or everyone when null,
     * rings with, from where that sound starts.
     */
    suspend fun follow(person: PersonId?, stepMillis: Int): Followed {
        val everyone = ring.value.value
        val settings = if (person == null) everyone else everyone.withChoicesOf(prefs.prefs(person).first().sound)
        val catalog = sounds.catalog().first().tones
        val outside = devices.tones.phoneTones() + devices.tones.pickedFiles()
        val chosen = settings.tone.plain()
        val tone = catalog.firstOrNull { it.id.plain() == chosen }
        // A catalog tone with a file of its own has no address this page can open.
        val uri = outside.firstOrNull { it.id == chosen }?.uri
            ?: chosen.deviceUri()
            ?: if (tone?.file == null) devices.playback.builtIn.uri(chosen) else null
        val loudness = uri?.let {
            devices.loudness.loudness(it, tone?.startAt?.toMillis() ?: 0, stepMillis, FOLLOW_LENGTH)
        } ?: return Followed.Unreadable
        val steps = stepsFollowing(loudness)
        return if (steps.all { it == 0 }) {
            Followed.Silent
        } else {
            Followed.Made(ToneBook(catalog, outside).name(settings.tone), steps)
        }
    }
}
