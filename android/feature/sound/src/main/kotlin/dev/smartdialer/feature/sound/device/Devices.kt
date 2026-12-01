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

/**
 * Plays one sound at a time as a ringtone, so that the phone's ring volume and silent mode apply,
 * unless asked to play it as an alarm.
 */
internal interface TonePlayer {
    /**
     * Starts [uri] at [startMillis], replacing what played before; each repeat starts there too. A
     * sound that is shorter starts at its beginning. [onEnd] runs later, once, if the sound
     * finishes or fails, but not after [stop]. [asAlarm] plays it on the alarm volume, which
     * neither silent mode nor a Do Not Disturb that allows alarms mutes. False when it cannot be
     * played at all. True only says that it is starting: look at [isPlaying] to know that it did.
     * Audio focus is asked for, but neither a refusal nor a loss of it stops the sound.
     */
    fun play(
        uri: String,
        looping: Boolean,
        volume: Float,
        startMillis: Long = 0,
        asAlarm: Boolean = false,
        onEnd: (failed: Boolean) -> Unit,
    ): Boolean

    /** Whether the sound is running now. */
    val isPlaying: Boolean

    /** Changes the volume of what is playing, from 0 to 1 of the volume it plays on. */
    fun setVolume(volume: Float)

    fun stop()
}

/** The phone's vibrator, used as for a ringtone, so that the phone's settings apply. */
internal interface VibrationDevice {
    val present: Boolean

    /** Whether it can vibrate more or less strongly, rather than only on or off. */
    val strengthControl: Boolean

    /**
     * Starts [waveform], over and over when [repeat] is true. [asAlarm] vibrates as an alarm does,
     * which neither silent mode nor a Do Not Disturb that allows alarms stops.
     */
    fun vibrate(waveform: Waveform, repeat: Boolean, asAlarm: Boolean = false)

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
    /** What can announce a call that Do Not Disturb does not hold back. */
    val via: RingVia = RingVia.Ringtone,
)

/** The phone's silent and Do Not Disturb settings. */
internal interface PhoneSoundState {
    fun now(): PhoneAudio

    /**
     * While Do Not Disturb is on, whether a call from [number] may still ring. False when that cannot
     * be found out. It can take seconds. Main-safe.
     */
    suspend fun doNotDisturbAllows(number: PhoneNumber?): Boolean

    /** The share of full volume at which an alarm's sound is no louder than a ringtone's. */
    fun alarmShareOfRing(): Float
}

/** The ringtones set for single contacts in the phone's contacts. */
internal fun interface ContactRingtones {
    /** The address of the ringtone of the contact with [number], or null. May block and throw. */
    suspend fun of(number: PhoneNumber): String?
}

/** The phone's default ringtone on the system's own ringtone player, for when the app's fails. */
internal interface BackupRingtone {
    /**
     * Starts it, as an alarm when [asAlarm], at [volume] from 0 to 1. False when it cannot be
     * started; look at [isPlaying] to know that it did.
     */
    fun start(asAlarm: Boolean, volume: Float): Boolean

    val isPlaying: Boolean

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
    val systemRing: SystemRing = NoSystemRing,
)

/** How loud a sound is over time, found without playing it. */
internal fun interface LoudnessReader {
    /**
     * The loudness, from 0 to 1, of each of [steps] spans of [stepMillis] of the sound at [uri],
     * the first one beginning at [startMillis]. A sound that is shorter than [startMillis] is read
     * from its beginning, as it is played. Null when it cannot be read. Main-safe.
     */
    suspend fun loudness(uri: String, startMillis: Long, stepMillis: Int, steps: Int): List<Double>?
}

/** Everything a sound page needs from the phone. */
internal class SoundDevices(val tones: DeviceTones, val playback: PlaybackDevices, val loudness: LoudnessReader)
