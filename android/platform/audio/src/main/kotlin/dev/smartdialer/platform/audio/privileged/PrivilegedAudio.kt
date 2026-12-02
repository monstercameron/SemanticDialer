/*
 * The app's side of the privileged user service: the only door to hidden call audio. It is internal,
 * so that no other module can open a capture without going through a recording grant.
 */
package dev.smartdialer.platform.audio.privileged

import dev.smartdialer.platform.audio.AudioFailure

/** The rate calls are captured and measured at: enough for speech and what the models expect. */
internal const val CAPTURE_RATE = 16_000

/** Which side of the call is captured. */
internal enum class CaptureSide { Caller, Own }

/** How a side is captured. */
internal enum class CaptureRoute {
    /** Android's call redirection, which exists for the caller's side only. */
    Redirect,

    /** The voice downlink or uplink source. */
    Direct,

    /** AudioPolicy loopback-render for MODE_IN_COMMUNICATION calls (such as Wi-Fi calling). */
    CommunicationLoopback,
}

/** How speech is sent into a call. */
internal enum class SpeechRoute {
    /** Android's call redirection. */
    Redirect,

    /** An ordinary track sent to the telephony output. */
    DirectTelephony,
}

/** The capture routes worth trying for [side], the preferred one first. */
internal fun captureRoutes(side: CaptureSide): List<CaptureRoute> = when (side) {
    CaptureSide.Caller -> listOf(CaptureRoute.Redirect, CaptureRoute.Direct, CaptureRoute.CommunicationLoopback)
    CaptureSide.Own -> listOf(CaptureRoute.Direct, CaptureRoute.CommunicationLoopback)
}

/** What the user service and the phone report without a call. A null answer means it is not known. */
internal data class ServiceCheck(
    val shell: Boolean,
    val permissions: Map<String, Boolean> = emptyMap(),
    val interceptable: Boolean? = null,
    val telephonyInput: Boolean = false,
    val telephonyOutput: Boolean = false,
)

/** How loud one side was over a few seconds, in decibels below full scale. */
internal data class Measurement(
    val failure: AudioFailure?,
    /** The level of the louder tenth of the time. */
    val loudDb: Double = SILENT_DB,
) {
    companion object {
        const val SILENT_DB = -120.0
    }
}

/** One side of the call arriving as 16-bit mono PCM. */
internal interface CaptureSession {
    /** Puts the next bytes at the start of [into] and returns how many, or -1 at the end. */
    suspend fun read(into: ByteArray): Int

    /** After the end: why it ended, or null when nothing was wrong. */
    suspend fun failure(): AudioFailure?

    /** Stops at once and unblocks a waiting [read]. Safe to call again. */
    fun close()
}

/** Speech on its way into the call. */
internal interface SpeechSession {
    /** Hands over the next 16-bit PCM. Throws [dev.smartdialer.platform.audio.CallAudioException]. */
    suspend fun write(pcm: ByteArray)

    /** Waits until everything written has been played. Null means that it all was. */
    suspend fun finish(): AudioFailure?

    /** Stops the sound at once and unblocks [write] and [finish]. Safe to call again. */
    fun close()
}

/** The user service. Every function throws [dev.smartdialer.platform.audio.CallAudioException]. */
internal interface PrivilegedAudio {
    suspend fun check(): ServiceCheck

    suspend fun openCapture(side: CaptureSide, route: CaptureRoute, sampleRate: Int): CaptureSession

    suspend fun openSpeech(route: SpeechRoute, sampleRate: Int, channels: Int): SpeechSession

    /** Only levels come back: this is how a test listens without keeping anything. */
    suspend fun measure(side: CaptureSide, route: CaptureRoute, millis: Int): Measurement
}

/** Starts or finds the user service. Throws [dev.smartdialer.platform.audio.CallAudioException]. */
internal fun interface PrivilegedAudioProvider {
    suspend fun connect(): PrivilegedAudio
}
