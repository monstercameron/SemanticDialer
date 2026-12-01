// How a chosen tone or melody is named and found.

package dev.smartdialer.feature.sound.model

import androidx.annotation.StringRes
import dev.smartdialer.feature.sound.R
import dev.smartdialer.feature.sound.device.DeviceTone
import dev.smartdialer.feature.sound.device.ToneOrigin
import dev.smartdialer.model.PatternId
import dev.smartdialer.model.SAMPLE_ID_PREFIX
import dev.smartdialer.model.Tone
import dev.smartdialer.model.ToneId
import dev.smartdialer.model.VibrationPattern

// A sound outside the app is chosen by an id that holds its address, so that the choice needs no
// table of its own.
private const val PHONE_PREFIX = "phone:"
private const val FILE_PREFIX = "file:"

/** The id that chooses this sound. */
internal val DeviceTone.id: ToneId
    get() = ToneId((if (origin == ToneOrigin.Phone) PHONE_PREFIX else FILE_PREFIX) + uri)

/**
 * This id as it was chosen. The sample data may hand back the id of a sound outside the app marked
 * as sample; the sound itself is the same.
 */
internal fun ToneId.plain(): ToneId {
    val bare = value.removePrefix(SAMPLE_ID_PREFIX)
    return if (bare.startsWith(PHONE_PREFIX) || bare.startsWith(FILE_PREFIX)) ToneId(bare) else this
}

/** The address of a sound outside the app, or null for one of the app's catalog. */
internal fun ToneId.deviceUri(): String? {
    val bare = plain().value
    return when {
        bare.startsWith(PHONE_PREFIX) -> bare.removePrefix(PHONE_PREFIX)
        bare.startsWith(FILE_PREFIX) -> bare.removePrefix(FILE_PREFIX)
        else -> null
    }
}

/** What a tone or melody is called, without any translated text in it. */
internal sealed interface SoundName {
    /** Something that comes with the app. */
    data class Resource(@param:StringRes val id: Int) : SoundName

    /** A name from the user or the phone. */
    data class Text(val text: String) : SoundName

    /** The chosen sound is gone. */
    data object Missing : SoundName
}

private val toneNames = mapOf(
    "chime" to R.string.sound_tone_chime,
    "marimba" to R.string.sound_tone_marimba,
    "bell" to R.string.sound_tone_bell,
    "lullaby" to R.string.sound_tone_lullaby,
    "beacon" to R.string.sound_tone_beacon,
)

private val patternNames = mapOf(
    PatternId("pulse") to R.string.sound_pattern_pulse,
    PatternId("heartbeat") to R.string.sound_pattern_heartbeat,
    PatternId("knock") to R.string.sound_pattern_knock,
    PatternId("waltz") to R.string.sound_pattern_waltz,
    PatternId("sos") to R.string.sound_pattern_sos,
    PatternId("rise") to R.string.sound_pattern_rise,
)

internal val Tone.soundName: SoundName
    // The sample catalog marks no id of a built-in tone, so the id alone finds the translation.
    get() = toneNames[id.value]?.let(SoundName::Resource) ?: SoundName.Text(name)

internal val VibrationPattern.soundName: SoundName
    get() = patternNames[id]?.takeIf { builtIn }?.let(SoundName::Resource) ?: SoundName.Text(name)

/** The tones that can be chosen: the app's [catalog] and the [device]'s own. */
internal class ToneBook(private val catalog: List<Tone>, private val device: List<DeviceTone>) {
    fun name(id: ToneId): SoundName {
        val plain = id.plain()
        return device.firstOrNull { it.id == plain }?.let { SoundName.Text(it.name) }
            ?: catalog.firstOrNull { it.id == plain }?.soundName
            ?: SoundName.Missing
    }
}
