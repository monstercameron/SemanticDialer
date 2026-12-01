/*
 * The phone as the app sees it (ARCHITECTURE.md section 3): live calls, their audio, the SIMs and
 * placing calls. Only an implementation sees Android's telecom types. Capturing call audio and
 * speaking into calls are not here.
 */
package dev.smartdialer.domain.telecom

import dev.smartdialer.model.AudioRouteId
import dev.smartdialer.model.CallAudio
import dev.smartdialer.model.CallId
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RttSession
import dev.smartdialer.model.Sim
import dev.smartdialer.model.SimId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private val NO_RTT: StateFlow<Map<CallId, RttSession>> =
    MutableStateFlow(emptyMap<CallId, RttSession>()).asStateFlow()

/**
 * The calls Android has handed to the app, and what can be asked of them.
 *
 * Requests are only requests: what happened shows in [calls] and [audio], and may never happen.
 * Call this from the main thread.
 */
interface TelecomGateway {
    /**
     * Every call that exists now, conference members included (see [separateCalls]). A call leaves
     * the list when it is over, and is then reported in [events].
     */
    val calls: StateFlow<List<PhoneCall>>

    /** The microphone and sound outputs. Empty while Android has said nothing about them. */
    val audio: StateFlow<CallAudio>

    /** The SIMs and other accounts that can place calls now. Empty if they may not be read. */
    val sims: StateFlow<List<Sim>>

    /** The keys sent during each live call. A call with nothing to tell may be missing. */
    val keypad: StateFlow<Map<CallId, KeypadState>>

    /**
     * The real-time text of each live call. A call with nothing to tell may be missing, and a phone
     * without real-time text tells nothing.
     */
    val rtt: StateFlow<Map<CallId, RttSession>> get() = NO_RTT

    /** Things that happen once. Nothing is replayed to a later collector. */
    val events: Flow<TelecomEvent>

    /** Why the app may not place calls itself now, or null when it may. */
    fun placeBlocker(): PlaceBlocker?

    /**
     * Calls [number], exactly as given, with [sim] if it is still there. Without a usable SIM
     * Android uses its default or the new call waits in `ChoosingSim`.
     *
     * An emergency number is never changed, refused, delayed by a question or tied to a SIM. See
     * [OutgoingCallRouter], which implementations use to keep these rules.
     */
    suspend fun place(number: PhoneNumber, sim: SimId? = null): PlaceResult

    /**
     * Whether [number] is, or may be, an emergency number, so that nothing is looked up or waited
     * for before calling it. A phone that cannot tell says yes.
     */
    fun mayBeEmergency(number: PhoneNumber): Boolean = true

    /** Why a video call to [number] with [sim] cannot be made, or null when it can be asked for. */
    suspend fun videoBlocker(number: PhoneNumber, sim: SimId? = null): VideoBlocker? = VideoBlocker.NotSupported

    /** Starts a video call to [number], only where the account supports it. See [VideoCallRouter]. */
    suspend fun placeVideo(number: PhoneNumber, sim: SimId? = null): VideoResult =
        VideoResult.Refused(VideoBlocker.NotSupported)

    /** Why [number] cannot be called with real-time text with [sim], or null when it can. */
    suspend fun rttBlocker(number: PhoneNumber, sim: SimId? = null): RttBlocker? = RttBlocker.NotSupported

    /** Calls [number] with real-time text from the start, only where supported. See [RttCallRouter]. */
    suspend fun placeRtt(number: PhoneNumber, sim: SimId? = null): RttResult =
        RttResult.Refused(RttBlocker.NotSupported)

    /** Calls voicemail, of [sim] if one is named, or opens its setting when it has no number. */
    suspend fun callVoicemail(sim: SimId? = null): VoicemailResult

    /** Asks for [action] on the call [id]. A request that no longer fits the call is refused. */
    fun send(id: CallId, action: CallAction): ActionResult

    /** Turns the microphone off or on for the current calls. */
    fun setMuted(muted: Boolean): ActionResult

    /** Sends the calls' sound to one of the available outputs. */
    fun setRoute(route: AudioRouteId): ActionResult

    /** Stops the ringing sound and vibration. The call goes on ringing. */
    fun silenceRinger(): ActionResult
}

/** The keypad of one call. */
data class KeypadState(
    /** The keys sent so far, oldest first. */
    val sent: String = "",
    /** Keys of a dialed string that wait for the user's go-ahead after a `;`, or null. */
    val waitingToSend: String? = null,
)

/** Something that happened to the calls and is not part of their state. */
sealed interface TelecomEvent {
    /** [call] is over. Its [PhoneCall.end] says how, and it is no longer in the list. */
    data class CallEnded(val call: PhoneCall) : TelecomEvent

    /** Android asks for the call screen to be brought forward, with its [keypad] open or not. */
    data class ShowCallScreen(val keypad: Boolean) : TelecomEvent
}
