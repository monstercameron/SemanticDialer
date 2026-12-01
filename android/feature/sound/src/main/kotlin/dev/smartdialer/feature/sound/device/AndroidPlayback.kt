package dev.smartdialer.feature.sound.device

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import android.provider.Settings
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.feature.sound.pattern.Waveform
import dev.smartdialer.feature.sound.tones.GeneratedTones
import dev.smartdialer.model.PhoneNumber
import kotlinx.coroutines.withContext
import java.io.File

internal val ringtoneAudio: AudioAttributes = AudioAttributes.Builder()
    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
    .build()

/**
 * For a call that rings through silent, or past a Do Not Disturb that lets the caller through: the
 * alarm volume is muted by neither silent mode nor a Do Not Disturb that allows alarms.
 */
internal val alarmAudio: AudioAttributes = AudioAttributes.Builder()
    .setUsage(AudioAttributes.USAGE_ALARM)
    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
    .build()

private fun focusFor(attributes: AudioAttributes) = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
    .setAudioAttributes(attributes)
    .build()

/** The phone's player, vibrator and sound settings. */
internal fun androidPlayback(
    context: Context,
    dispatchers: AppDispatchers,
    systemRingButtons: SystemRingButtonsFor = SystemRingButtonsFor { null },
) = PlaybackDevices(
    player = AndroidTonePlayer(context),
    vibrator = AndroidVibration(context),
    phone = AndroidPhoneSound(context, dispatchers),
    defaultTone = Settings.System.DEFAULT_RINGTONE_URI.toString(),
    builtIn = GeneratedTones(File(context.filesDir, "sounds/built-in"), dispatchers.io),
    systemRing = androidSystemRing(context, systemRingButtons),
)

/** [TonePlayer] with the platform's media player. */
internal class AndroidTonePlayer(private val context: Context) : TonePlayer {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val ringFocus = focusFor(ringtoneAudio)
    private val alarmFocus = focusFor(alarmAudio)

    /** The focus asked for by what plays now. */
    private var focus = ringFocus
    private var player: MediaPlayer? = null

    /** Where the sound being heard has got to, in milliseconds; null while none is. For tests. */
    val position: Int? get() = player?.takeIf { it.isPlaying }?.currentPosition

    // A file or provider can fail in many ways, and each of them only means "cannot be played".
    @Suppress("TooGenericExceptionCaught")
    override val isPlaying: Boolean get() = position != null

    override fun play(
        uri: String,
        looping: Boolean,
        volume: Float,
        startMillis: Long,
        asAlarm: Boolean,
        onEnd: (failed: Boolean) -> Unit,
    ): Boolean {
        stop()
        val next = MediaPlayer()
        focus = if (asAlarm) alarmFocus else ringFocus

        fun end(failed: Boolean) {
            if (player !== next) return
            stop()
            onEnd(failed)
        }

        // The player's own looping goes back to the very beginning, so a later start repeats here.
        fun begin() {
            if (player !== next) return
            try {
                val length = next.duration
                if (startMillis > 0 && (length <= 0 || startMillis < length)) {
                    next.seekTo(startMillis, MediaPlayer.SEEK_CLOSEST)
                }
                next.start()
            } catch (_: Exception) {
                end(true)
            }
        }
        return try {
            next.setAudioAttributes(if (asAlarm) alarmAudio else ringtoneAudio)
            next.setDataSource(context, Uri.parse(uri))
            next.isLooping = looping && startMillis <= 0
            next.setVolume(volume, volume)
            next.setOnPreparedListener { begin() }
            next.setOnCompletionListener { if (looping) begin() else end(false) }
            next.setOnErrorListener { _, _, _ ->
                end(true)
                true
            }
            player = next
            // Asked for so that other sounds give way. The answer is not heeded: while a call
            // rings Telecom holds the ringtone's focus locked, so a refusal is the normal case,
            // and the sound is heard all the same. Nothing listens for a loss of it.
            audio?.requestAudioFocus(focus)
            next.prepareAsync()
            true
        } catch (_: Exception) {
            if (player === next) player = null
            next.release()
            audio?.abandonAudioFocusRequest(focus)
            false
        }
    }

    override fun setVolume(volume: Float) {
        player?.setVolume(volume, volume)
    }

    override fun stop() {
        val old = player ?: return
        player = null
        old.release()
        audio?.abandonAudioFocusRequest(focus)
    }
}

/** [VibrationDevice] with the phone's default vibrator. */
internal class AndroidVibration(context: Context) : VibrationDevice {
    private val vibrator = context.getSystemService(VibratorManager::class.java)?.defaultVibrator

    override val present: Boolean get() = vibrator?.hasVibrator() == true

    override val strengthControl: Boolean get() = vibrator?.hasAmplitudeControl() == true

    override fun vibrate(waveform: Waveform, repeat: Boolean, asAlarm: Boolean) {
        val effect = VibrationEffect.createWaveform(
            waveform.timings.toLongArray(),
            waveform.amplitudes.toIntArray(),
            if (repeat) 0 else -1,
        )
        owner = this
        // Android drops ringtone vibration on a silent phone, and under priority Do Not Disturb,
        // where it can keep an alarm's.
        val usage = if (asAlarm) VibrationAttributes.USAGE_ALARM else VibrationAttributes.USAGE_RINGTONE
        vibrator?.vibrate(effect, VibrationAttributes.createForUsage(usage))
    }

    override fun cancel() {
        // Android cancels everything the app started, so a preview must not end a ringing call.
        if (owner !== this) return
        owner = null
        vibrator?.cancel()
    }

    private companion object {
        /** Who vibrated last. */
        @Volatile
        var owner: AndroidVibration? = null
    }
}

/** [PhoneSoundState] from the audio and notification services. */
internal class AndroidPhoneSound(context: Context, private val dispatchers: AppDispatchers) : PhoneSoundState {
    private val resolver = context.contentResolver
    private val audio = context.getSystemService(AudioManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val ringing = DoNotDisturbRinging(context)

    override fun alarmShareOfRing(): Float = ringing.alarmShareOfRing()

    override fun now(): PhoneAudio {
        val doNotDisturb = when (notifications?.currentInterruptionFilter) {
            NotificationManager.INTERRUPTION_FILTER_PRIORITY,
            NotificationManager.INTERRUPTION_FILTER_ALARMS,
            NotificationManager.INTERRUPTION_FILTER_NONE,
            -> true

            else -> false
        }
        val volumeZero = audio?.getStreamVolume(AudioManager.STREAM_RING) == 0
        return PhoneAudio(
            ringer = ringerSwitch(audio?.ringerMode, savedRingerMode(), doNotDisturb, volumeZero),
            doNotDisturb = doNotDisturb,
            ringVolumeZero = volumeZero,
            via = ringing.via(),
        )
    }

    // A phone that keeps this from apps leaves the ring volume to tell.
    @Suppress("TooGenericExceptionCaught")
    private fun savedRingerMode(): Int? = try {
        Settings.Global.getInt(resolver, Settings.Global.MODE_RINGER, -1)
    } catch (_: Exception) {
        null
    }

    @Suppress("TooGenericExceptionCaught")
    override suspend fun doNotDisturbAllows(number: PhoneNumber?): Boolean = withContext(dispatchers.io) {
        val manager = notifications
        // Only "priority only" lets some callers through; the other forms let nobody ring.
        if (manager == null ||
            manager.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_PRIORITY
        ) {
            false
        } else {
            try {
                // A hidden caller is asked about with no address, as Telecom does.
                val caller = number?.let { Uri.fromParts("tel", it.raw, null) } ?: Uri.EMPTY
                manager.matchesCallFilter(caller)
            } catch (_: Exception) {
                // Not knowing means not ringing: Do Not Disturb comes first.
                false
            }
        }
    }
}
