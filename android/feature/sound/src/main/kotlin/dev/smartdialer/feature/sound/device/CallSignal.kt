package dev.smartdialer.feature.sound.device

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import dev.smartdialer.feature.sound.tones.SAMPLE_RATE
import dev.smartdialer.feature.sound.tones.render
import dev.smartdialer.feature.sound.tones.tuneOf
import dev.smartdialer.model.ToneId

private val callAlertSamples by lazy { checkNotNull(tuneOf(ToneId("chime"))).render() }

/** An in-process alert for an allowed call whose ringing notification could not alert. */
interface CallSignal {
    fun start(sound: Boolean, vibrate: Boolean)

    fun stop()
}

/** Android leaves voice communication audio and communication-request haptics available in priority DND. */
fun inProcessCallSignal(context: Context): CallSignal = AndroidCallSignal(context.applicationContext)

private class AndroidCallSignal(context: Context) : CallSignal {
    private val levels = DoNotDisturbRinging(context)
    private val vibrator = context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    private var tone: AudioTrack? = null
    private var vibrating = false

    override fun start(sound: Boolean, vibrate: Boolean) {
        stop()
        // These fail independently. The vibration is still useful if Android refuses the audio.
        if (vibrate) {
            runCatching {
                vibrator?.vibrate(
                    VibrationEffect.createWaveform(longArrayOf(0, 1_000, 1_000), 0),
                    VibrationAttributes.createForUsage(VibrationAttributes.USAGE_COMMUNICATION_REQUEST),
                )
                vibrating = vibrator != null
            }
        }
        if (sound) runCatching { play() }.onFailure { releaseTone() }
    }

    private fun play() {
        val samples = callAlertSamples
        val gain = runCatching { levels.callShareOfRing() }.getOrDefault(0.1f)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setSampleRate(SAMPLE_RATE)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(samples.size * Short.SIZE_BYTES)
            .build()
        tone = track
        check(track.write(samples, 0, samples.size) == samples.size)
        check(track.setLoopPoints(0, samples.size, -1) == AudioTrack.SUCCESS)
        track.setVolume(gain)
        track.play()
    }

    override fun stop() {
        releaseTone()
        if (vibrating) {
            vibrating = false
            runCatching { vibrator?.cancel() }
        }
    }

    private fun releaseTone() {
        val old = tone
        tone = null
        runCatching { old?.release() }
    }
}
