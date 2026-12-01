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

/** The phone's player, vibrator and sound settings. */
internal fun androidPlayback(context: Context, dispatchers: AppDispatchers) = PlaybackDevices(
    player = AndroidTonePlayer(context),
    vibrator = AndroidVibration(context),
    phone = AndroidPhoneSound(context, dispatchers),
    defaultTone = Settings.System.DEFAULT_RINGTONE_URI.toString(),
    builtIn = GeneratedTones(File(context.filesDir, "sounds/built-in"), dispatchers.io),
)

/** [TonePlayer] with the platform's media player. */
internal class AndroidTonePlayer(private val context: Context) : TonePlayer {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(ringtoneAudio)
        .build()
    private var player: MediaPlayer? = null

    // A file or provider can fail in many ways, and each of them only means "cannot be played".
    @Suppress("TooGenericExceptionCaught")
    override fun play(
        uri: String,
        looping: Boolean,
        volume: Float,
        startMillis: Long,
        onEnd: (failed: Boolean) -> Unit,
    ): PlayStart {
        stop()
        val next = MediaPlayer()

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
            next.setAudioAttributes(ringtoneAudio)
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
            // Android 17 refuses focus, and drops the sound, for an app it counts as in the
            // background. The sound still starts, as another refusal may leave it audible.
            val answer = audio?.requestAudioFocus(focus)
            next.prepareAsync()
            if (answer == AudioManager.AUDIOFOCUS_REQUEST_FAILED) PlayStart.Refused else PlayStart.Started
        } catch (_: Exception) {
            if (player === next) player = null
            next.release()
            audio?.abandonAudioFocusRequest(focus)
            PlayStart.Failed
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

    override fun vibrate(waveform: Waveform, repeat: Boolean) {
        val effect = VibrationEffect.createWaveform(
            waveform.timings.toLongArray(),
            waveform.amplitudes.toIntArray(),
            if (repeat) 0 else -1,
        )
        owner = this
        vibrator?.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_RINGTONE))
    }

    override fun cancel() {
        // Android cancels everything the app started, so a preview must not end a ringing call.
        if (owner !== this) return
        owner = null
        vibrator?.cancel()
    }

    private companion object {
        /** Who vibrated last. */
        var owner: AndroidVibration? = null
    }
}

/** [PhoneSoundState] from the audio and notification services. */
internal class AndroidPhoneSound(context: Context, private val dispatchers: AppDispatchers) : PhoneSoundState {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)

    override fun now() = PhoneAudio(
        ringer = when (audio?.ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> RingerSwitch.Silent
            AudioManager.RINGER_MODE_VIBRATE -> RingerSwitch.Vibrate
            else -> RingerSwitch.Normal
        },
        doNotDisturb = when (notifications?.currentInterruptionFilter) {
            NotificationManager.INTERRUPTION_FILTER_PRIORITY,
            NotificationManager.INTERRUPTION_FILTER_ALARMS,
            NotificationManager.INTERRUPTION_FILTER_NONE,
            -> true

            else -> false
        },
        ringVolumeZero = audio?.getStreamVolume(AudioManager.STREAM_RING) == 0,
    )

    @Suppress("TooGenericExceptionCaught")
    override suspend fun doNotDisturbAllows(number: PhoneNumber?): Boolean = withContext(dispatchers.io) {
        val manager = notifications
        // Only "priority only" lets some callers through; the other forms let nobody ring.
        if (manager == null || number == null ||
            manager.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_PRIORITY
        ) {
            false
        } else {
            try {
                manager.matchesCallFilter(Uri.fromParts("tel", number.raw, null))
            } catch (_: Exception) {
                // Not knowing means not ringing: Do Not Disturb comes first.
                false
            }
        }
    }
}
