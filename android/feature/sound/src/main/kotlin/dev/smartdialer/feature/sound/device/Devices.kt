// What the sound pages and the ringer need from the phone, as narrow interfaces that tests fake.
// Call everything on the main thread.

package dev.smartdialer.feature.sound.device

import dev.smartdialer.feature.sound.pattern.Waveform
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.ToneId

/** Where a sound outside the app comes from. */
internal enum class ToneOrigin { Phone, File }

/** A sound the phone can play: one of its ringtones, or a file the user picked. */
internal data class DeviceTone(val uri: String, val name: String, val origin: ToneOrigin)

/** The sounds outside the app. Main-safe. */
internal interface DeviceTones {
    /** The phone's own ringtones; none when they cannot be listed. */
    suspend fun phoneTones(): List<DeviceTone>

    /** The audio files the user picked that can still be read. */
    suspend fun pickedFiles(): List<DeviceTone>

    /**
     * Copies a file the user just picked into the app, and returns the copy, or null when that is not
     * possible.
     */
    suspend fun keep(uri: String): DeviceTone?

    /**
     * Forgets the picked file at [uri]: the app's copy is deleted, never the original. False when it
     * is still there.
     */
    suspend fun remove(uri: String): Boolean
}

/** The audio of the tones that come with the app. Main-safe. */
internal fun interface BuiltInAudio {
    /**
     * The address of the sound of the app's own tone [id], made on first use. Null when [id] is none
     * of them, or its sound cannot be made.
     */
    suspend fun uri(id: ToneId): String?
}

/** How starting a sound went. */
internal enum class PlayStart {
    /** It is starting. */
    Started,

    /** It is starting, but Android refused audio focus, so it may not be heard. */
    Refused,

    /** It cannot be played at all. */
    Failed,
}

/** Plays one sound at a time as a ringtone, so that the phone's ring volume and silent mode apply. */
internal interface TonePlayer {
    /**
     * Starts [uri] at [startMillis], replacing what played before; each repeat starts there too. A
     * sound that is shorter starts at its beginning. [onEnd] runs later, once, if the sound
     * finishes or fails, but not after [stop].
     */
    fun play(
        uri: String,
        looping: Boolean,
        volume: Float,
        startMillis: Long = 0,
        onEnd: (failed: Boolean) -> Unit,
    ): PlayStart

    /** Changes the volume of what is playing, from 0 to 1 of the ring volume. */
    fun setVolume(volume: Float)

    fun stop()
}

/** The phone's vibrator, used as for a ringtone, so that the phone's settings apply. */
internal interface VibrationDevice {
    val present: Boolean

    /** Whether it can vibrate more or less strongly, rather than only on or off. */
    val strengthControl: Boolean

    /** Starts [waveform], over and over when [repeat] is true. */
    fun vibrate(waveform: Waveform, repeat: Boolean)

    /** Stops what this object started. It leaves alone a vibration started by another since. */
    fun cancel()
}

/** The ringer switch. */
internal enum class RingerSwitch { Normal, Vibrate, Silent }

/** What the phone's own sound settings are now. */
internal data class PhoneAudio(
    val ringer: RingerSwitch = RingerSwitch.Normal,
    /** Do Not Disturb is on, in any of its forms. */
    val doNotDisturb: Boolean = false,
    val ringVolumeZero: Boolean = false,
)

/** The phone's silent and Do Not Disturb settings. */
internal interface PhoneSoundState {
    fun now(): PhoneAudio

    /**
     * While Do Not Disturb is on, whether a call from [number] may still ring. False when that cannot
     * be found out. It can take seconds. Main-safe.
     */
    suspend fun doNotDisturbAllows(number: PhoneNumber?): Boolean
}

/** The ringtones set for single contacts in the phone's contacts. */
internal fun interface ContactRingtones {
    /** The address of the ringtone of the contact with [number], or null. May block and throw. */
    suspend fun of(number: PhoneNumber): String?
}

/** The phone's default ringtone played by the system itself, for when the app cannot be heard. */
internal interface BackupRingtone {
    /** Asks the system to start it. False when the system cannot be asked. */
    fun start(): Boolean

    /** Ends it. Safe to repeat. */
    fun cancel()
}

/** What playing something needs. [defaultTone] is the address of the phone's default ringtone. */
internal class PlaybackDevices(
    val player: TonePlayer,
    val vibrator: VibrationDevice,
    val phone: PhoneSoundState,
    val defaultTone: String,
    val builtIn: BuiltInAudio,
)

/** Everything a sound page needs from the phone. */
internal class SoundDevices(val tones: DeviceTones, val playback: PlaybackDevices)
