/*
 * The only file that uses Android's hidden call-audio API. It works only inside the shell user
 * service, which is free of the hidden-API restrictions. The names and rules are those of AOSP's
 * AudioManager, AudioRecord and AudioTrack (Android 14; docs/planning/call-audio.md). Nothing here
 * is proven on a phone, and every failure becomes a typed one.
 */
package dev.smartdialer.platform.audio.service

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRouting
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import dev.smartdialer.platform.audio.AudioFailure
import dev.smartdialer.platform.audio.CallAudioException
import dev.smartdialer.platform.audio.privileged.CaptureRoute
import dev.smartdialer.platform.audio.privileged.CaptureSide
import dev.smartdialer.platform.audio.privileged.ServiceCheck
import dev.smartdialer.platform.audio.privileged.SpeechRoute

/** The hidden constants, read by name where possible and otherwise as AOSP defines them. */
private const val REDIRECT_PSTN = 1
private const val USAGE_CALL_ASSISTANT = 17

private val SHELL_PERMISSIONS = listOf(
    "android.permission.CALL_AUDIO_INTERCEPTION",
    "android.permission.CAPTURE_AUDIO_OUTPUT",
    "android.permission.MODIFY_PHONE_STATE",
    "android.permission.MODIFY_AUDIO_ROUTING",
    "android.permission.RECORD_AUDIO",
)

private fun constant(owner: Class<*>, name: String, fallback: Int): Int = try {
    owner.getDeclaredField(name).apply { isAccessible = true }.getInt(null)
} catch (_: ReflectiveOperationException) {
    fallback
}

/** Calls a hidden function that takes one int. */
private fun Any.callHidden(name: String, value: Int) {
    javaClass.getDeclaredMethod(name, Int::class.javaPrimitiveType).apply { isAccessible = true }.invoke(this, value)
}

private fun redirectToPhoneNetwork(builder: Any) = builder.callHidden(
    "setCallRedirectionMode",
    constant(AudioManager::class.java, "CALL_REDIRECT_PSTN", REDIRECT_PSTN),
)

internal class HiddenCallAudio(context: Context) : CallAudioPlatform {
    private val shell = ShellContext(context)
    private val audio = checkNotNull(context.getSystemService(AudioManager::class.java))
    private val packages: PackageManager = context.packageManager
    private val callbacks by lazy { Handler(HandlerThread("call-audio-routing").apply { start() }.looper) }

    override fun isShell(): Boolean = Process.myUid() == SHELL_UID

    override fun check(): ServiceCheck = ServiceCheck(
        shell = isShell(),
        permissions = SHELL_PERMISSIONS.associateWith {
            packages.checkPermission(it, SHELL_PACKAGE) == PackageManager.PERMISSION_GRANTED
        },
        interceptable = try {
            AudioManager::class.java.getMethod("isPstnCallAudioInterceptable").invoke(audio) as? Boolean
        } catch (_: Exception) {
            null
        },
        telephonyInput = telephony(AudioManager.GET_DEVICES_INPUTS) != null,
        telephonyOutput = telephony(AudioManager.GET_DEVICES_OUTPUTS) != null,
    )

    private fun telephony(direction: Int): AudioDeviceInfo? =
        audio.getDevices(direction).firstOrNull { it.type == AudioDeviceInfo.TYPE_TELEPHONY }

    override fun audioMode(): Int = audio.mode

    // The permission is the shell's, which lint cannot know.
    @SuppressLint("MissingPermission")
    override fun recorder(side: CaptureSide, route: CaptureRoute, sampleRate: Int): PlatformRecorder {
        if (route == CaptureRoute.Redirect && side != CaptureSide.Caller) {
            throw CallAudioException(AudioFailure.Unsupported)
        }
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(sampleRate)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .build()
        val smallest = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        val source = when (side) {
            CaptureSide.Caller -> MediaRecorder.AudioSource.VOICE_DOWNLINK
            CaptureSide.Own -> MediaRecorder.AudioSource.VOICE_UPLINK
        }
        // With redirection this is what AudioManager.getCallDownlinkExtractionAudioRecord builds,
        // plus the shell's identity, which that function gives no way to state.
        val builder = AudioRecord.Builder()
            .setAudioSource(source)
            .setAudioFormat(format)
            // A fifth of a second at least.
            .setBufferSizeInBytes(maxOf(smallest * 2, sampleRate / 5 * 2))
            .setContext(shell)
        if (route == CaptureRoute.Redirect) redirectToPhoneNetwork(builder)
        val record = builder.build()
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            throw CallAudioException(AudioFailure.OpenFailed)
        }
        return Recorder(record)
    }

    override fun player(route: SpeechRoute, sampleRate: Int, channels: Int): PlatformPlayer {
        val mask = if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(sampleRate)
            .setChannelMask(mask)
            .build()
        val attributes = AudioAttributes.Builder().setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        var target: AudioDeviceInfo? = null
        when (route) {
            SpeechRoute.Redirect -> attributes.callHidden(
                "setSystemUsage",
                constant(AudioAttributes::class.java, "USAGE_CALL_ASSISTANT", USAGE_CALL_ASSISTANT),
            )

            SpeechRoute.DirectTelephony -> {
                attributes.setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                target = telephony(AudioManager.GET_DEVICES_OUTPUTS)
                    ?: throw CallAudioException(AudioFailure.NoTelephonyDevice)
            }
        }
        val smallest = AudioTrack.getMinBufferSize(sampleRate, mask, AudioFormat.ENCODING_PCM_16BIT)
        val frameBytes = channels * 2
        val chunk = sampleRate / 50 * frameBytes
        val builder = AudioTrack.Builder()
            .setAudioAttributes(attributes.build())
            .setAudioFormat(format)
            .setTransferMode(AudioTrack.MODE_STREAM)
            // Kept small, so that little is waiting if the route changes.
            .setBufferSizeInBytes(maxOf(smallest, chunk * 4))
        // Before Android 14 a track takes the process's own identity. Unproven there.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) builder.setContext(shell)
        if (route == SpeechRoute.Redirect) redirectToPhoneNetwork(builder)
        val track = builder.build()
        if (track.state != AudioTrack.STATE_INITIALIZED || (target != null && !track.setPreferredDevice(target))) {
            track.release()
            throw CallAudioException(AudioFailure.OpenFailed)
        }
        return Player(track, chunk, frameBytes, callbacks)
    }
}

private class Recorder(private val record: AudioRecord) : PlatformRecorder {
    private var released = false

    override fun start() {
        record.startRecording()
        check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "Recording did not start." }
    }

    override fun read(into: ByteArray): Int = record.read(into, 0, into.size)

    override fun routedDeviceType(): Int? = record.routedDevice?.type

    override fun silenced(): Boolean = record.activeRecordingConfiguration?.isClientSilenced == true

    @Synchronized
    override fun stop() {
        if (!released && record.recordingState == AudioRecord.RECORDSTATE_RECORDING) record.stop()
    }

    @Synchronized
    override fun release() {
        if (!released) {
            released = true
            record.release()
        }
    }
}

private class Player(
    private val track: AudioTrack,
    override val chunkBytes: Int,
    override val frameBytes: Int,
    handler: Handler,
) : PlatformPlayer {
    private var released = false

    /** Silences the track the moment Android reports another device, between two writes. */
    private val routing = AudioRouting.OnRoutingChangedListener { router ->
        val device = router.routedDevice
        if (device != null && device.type != AudioDeviceInfo.TYPE_TELEPHONY) stopNow()
    }

    init {
        track.addOnRoutingChangedListener(routing, handler)
    }

    override fun start() = track.play()

    // Not blocking, so that the route is looked at again while the buffer is full.
    override fun write(data: ByteArray, offset: Int, length: Int): Int =
        track.write(data, offset, length, AudioTrack.WRITE_NON_BLOCKING)

    override fun routedDeviceType(): Int? = track.routedDevice?.type

    // The position is an unsigned 32-bit count; speech never gets long enough to wrap it.
    override fun playedFrames(): Long = track.playbackHeadPosition.toLong() and 0xFFFF_FFFFL

    @Synchronized
    override fun stopNow() {
        if (released) return
        runCatching {
            track.pause()
            track.flush()
        }
    }

    @Synchronized
    override fun release() {
        if (released) return
        released = true
        runCatching { track.removeOnRoutingChangedListener(routing) }
        track.release()
    }
}
