/*
 * What the user service needs from Android. All hidden API use is behind these interfaces, so that
 * everything deciding when audio may flow is tested on the computer.
 */
package dev.smartdialer.platform.audio.service

import dev.smartdialer.platform.audio.privileged.CaptureRoute
import dev.smartdialer.platform.audio.privileged.CaptureSide
import dev.smartdialer.platform.audio.privileged.ServiceCheck
import dev.smartdialer.platform.audio.privileged.SpeechRoute

/** `AudioDeviceInfo.TYPE_TELEPHONY`: the only device PSTN call audio may be connected to. */
internal const val TELEPHONY_DEVICE = 18

/** `AudioDeviceInfo.TYPE_REMOTE_SUBMIX`: the loopback mix device for communication-mode calls. */
internal const val REMOTE_SUBMIX_DEVICE = 25

/** `AudioManager`'s modes in which a phone call's audio can be redirected: in call, screening, redirect. */
internal val CALL_AUDIO_MODES = setOf(2, 4, 5)

/** `AudioManager.MODE_IN_COMMUNICATION`, used by Wi-Fi calling stacks such as Google Fi. */
internal const val COMMUNICATION_AUDIO_MODE = 3

internal fun CaptureRoute.allowedAudioModes(): Set<Int> = when (this) {
    CaptureRoute.Redirect, CaptureRoute.Direct -> CALL_AUDIO_MODES
    CaptureRoute.CommunicationLoopback -> setOf(COMMUNICATION_AUDIO_MODE)
}

internal fun CaptureRoute.acceptsDevice(side: CaptureSide, deviceType: Int): Boolean = when (this) {
    CaptureRoute.Redirect -> deviceType == TELEPHONY_DEVICE
    CaptureRoute.Direct -> when (side) {
        CaptureSide.Caller -> deviceType == TELEPHONY_DEVICE
        CaptureSide.Own -> deviceType != REMOTE_SUBMIX_DEVICE && deviceType != TELEPHONY_DEVICE
    }
    CaptureRoute.CommunicationLoopback -> when (side) {
        CaptureSide.Caller -> deviceType == REMOTE_SUBMIX_DEVICE
        CaptureSide.Own -> deviceType != REMOTE_SUBMIX_DEVICE && deviceType != TELEPHONY_DEVICE
    }
}

/** One open capture stream. [read] blocks; [stop] may be called from another thread to end it. */
internal interface PlatformRecorder {
    /** Throws when recording cannot start. */
    fun start()

    /** The bytes read, 0 for none yet, or a negative error. */
    fun read(into: ByteArray): Int

    /** The type of the device the audio really comes from, or null before Android knows. */
    fun routedDeviceType(): Int?

    /** Whether Android is handing out silence instead of the audio. */
    fun silenced(): Boolean

    fun stop()

    fun release()
}

/** One open playback stream. [stopNow] may be called from another thread. */
internal interface PlatformPlayer {
    /** How many bytes to hand over at a time. */
    val chunkBytes: Int

    /** Bytes in one frame: two for each channel. */
    val frameBytes: Int

    /** Throws when playback cannot start. */
    fun start()

    /** The bytes taken, 0 if none could be, or a negative error. It does not block. */
    fun write(data: ByteArray, offset: Int, length: Int): Int

    /** The type of the device the audio really goes to, or null before Android knows. */
    fun routedDeviceType(): Int?

    /** Frames that have left the phone's buffer since the start. */
    fun playedFrames(): Long

    /** Silences the stream and throws away what is waiting. */
    fun stopNow()

    fun release()
}

internal interface CallAudioPlatform {
    /** True when this process is the Android shell, the only identity the routes are made for. */
    fun isShell(): Boolean

    fun check(): ServiceCheck

    fun audioMode(): Int

    /** Throws when the route cannot be opened. */
    fun recorder(side: CaptureSide, route: CaptureRoute, sampleRate: Int): PlatformRecorder

    /** Throws when the route cannot be opened. */
    fun player(route: SpeechRoute, sampleRate: Int, channels: Int): PlatformPlayer
}

/** Time for the pumps, so that tests control it. */
internal interface PumpClock {
    fun millis(): Long

    fun sleep(millis: Long)

    object Real : PumpClock {
        override fun millis(): Long = System.nanoTime() / 1_000_000

        override fun sleep(millis: Long) = Thread.sleep(millis)
    }
}
