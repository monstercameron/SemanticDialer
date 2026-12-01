/*
 * What call audio needs to know about calls, and what it asks of the phone while it speaks. The app
 * implements these from its telecom gateway.
 */
package dev.smartdialer.platform.audio

import dev.smartdialer.model.CallBearer
import dev.smartdialer.model.CallId
import kotlinx.coroutines.flow.StateFlow

/** Where the user hears the call. */
enum class CallOutput { Earpiece, Speaker, WiredHeadset, Bluetooth, Other }

/** One live call, as far as audio cares. */
data class AudioCall(
    val id: CallId,
    /** Both sides can hear, including while the assistant has the call. */
    val connected: Boolean,
    val held: Boolean = false,
    /** An emergency call, or a callback after one. When in doubt, true. */
    val emergency: Boolean = false,
    val output: CallOutput = CallOutput.Earpiece,
    /** A name for the SIM or phone account that carries the call, or null when not known. */
    val account: String? = null,
    /** The network that carries the call. */
    val bearer: CallBearer = CallBearer.Unknown,
    /** A name for the Bluetooth device in use, or null when not known or not on Bluetooth. */
    val device: String? = null,
)

/** The calls that exist now. A call that is over leaves the list. A conference is listed once. */
interface LiveAudioCalls {
    val calls: StateFlow<List<AudioCall>>
}

/** Why audio may not be used on [id] now, or null when it may. */
fun List<AudioCall>.audioBlocker(id: CallId): AudioFailure? {
    // One emergency call stops everything, whichever call is asked about.
    if (any { it.emergency }) return AudioFailure.EmergencyCall
    val call = firstOrNull { it.id == id } ?: return AudioFailure.CallEnded
    return when {
        !call.connected || call.held -> AudioFailure.CallNotConnected
        any { it.id != id && it.connected && !it.held } -> AudioFailure.SeveralCalls
        else -> null
    }
}

/** The microphone switch of the current calls, so that speech is not mixed with the room. */
interface MicrophoneMute {
    val muted: Boolean

    fun setMuted(muted: Boolean)
}

/** Asks for audio focus while speaking. */
fun interface CallAudioFocus {
    /**
     * The focus, to be closed when speaking ends, or null when Android refused. During a call the
     * phone itself holds the focus, so a refusal does not stop speech. [onLost] runs if focus that
     * was given is taken away.
     */
    fun request(onLost: () -> Unit): AutoCloseable?
}
