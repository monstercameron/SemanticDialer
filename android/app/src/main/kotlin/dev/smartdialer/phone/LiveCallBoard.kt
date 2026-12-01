package dev.smartdialer.phone

import dev.smartdialer.domain.telecom.ActionRefusal
import dev.smartdialer.domain.telecom.ActionResult
import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.domain.telecom.KeypadState
import dev.smartdialer.domain.telecom.TelecomEvent
import dev.smartdialer.domain.telecom.refusalFor
import dev.smartdialer.domain.telecom.swapTarget
import dev.smartdialer.model.AudioRouteId
import dev.smartdialer.model.CallAudio
import dev.smartdialer.model.CallEnd
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.RttSession
import dev.smartdialer.model.Sim
import dev.smartdialer.model.SimId
import dev.smartdialer.telecom.LiveCallControl
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/** One real call: what Android says about it and what can be asked of it. */
internal interface LiveHandle {
    fun raw(): RawCall

    val keypad: KeypadState

    fun answer()

    fun reject()

    fun rejectWithMessage(message: String)

    fun disconnect()

    fun hold()

    fun unhold()

    /** Joins this call with [other]. */
    fun conference(other: LiveHandle)

    fun mergeConference()

    fun swapConference()

    fun splitFromConference()

    /** Sends one keypad key as a tone, which is always stopped again. */
    fun sendTone(key: Char)

    fun continuePostDial(proceed: Boolean)

    /** Places a waiting call with [sim]. False when this call does not offer it. */
    fun choose(sim: SimId, remember: Boolean): Boolean

    /** The call's real-time text now. */
    val rtt: RttSession get() = RttSession()

    fun requestRtt() = Unit

    fun answerRttRequest(accept: Boolean) = Unit

    fun stopRtt() = Unit

    /** Sends [text] as real-time text. False when there is no channel to send it on. */
    fun typeRtt(text: String): Boolean = false
}

/** What can be asked about the audio of the calls. Each returns false when nothing could be asked. */
internal interface LiveAudio {
    fun mute(muted: Boolean): Boolean

    fun route(androidRoute: Int): Boolean

    fun silenceRinger(): Boolean
}

/**
 * The live-call seam over Android's calls: `RealTelecomGateway` hands these flows and requests to
 * the call screens. The registry of calls reports to it with [publish]; it holds no Android types of
 * its own, so it is tested with fakes. Use it from the main thread.
 */
internal class LiveCallBoard(private val sound: LiveAudio) : LiveCallControl {
    private var handles: Map<CallId, LiveHandle> = emptyMap()
    private val callState = MutableStateFlow<List<PhoneCall>>(emptyList())
    private val audioState = MutableStateFlow(CallAudio())
    private val keypadState = MutableStateFlow<Map<CallId, KeypadState>>(emptyMap())
    private val accountState = MutableStateFlow<List<Sim>>(emptyList())
    private val textState = MutableStateFlow<Map<CallId, RttSession>>(emptyMap())
    private val eventFlow =
        MutableSharedFlow<TelecomEvent>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    override val calls: StateFlow<List<PhoneCall>> = callState.asStateFlow()
    override val audio: StateFlow<CallAudio> = audioState.asStateFlow()
    override val keypad: StateFlow<Map<CallId, KeypadState>> = keypadState.asStateFlow()
    override val accounts: StateFlow<List<Sim>> = accountState.asStateFlow()
    override val rtt: StateFlow<Map<CallId, RttSession>> = textState.asStateFlow()
    override val events: Flow<TelecomEvent> = eventFlow.asSharedFlow()

    /** Takes the calls as they are now. [named] are the accounts the calls speak of, with labels. */
    fun publish(live: List<LiveHandle>, audio: CallAudio, named: List<Sim> = emptyList()) {
        val now = live.map { phoneCall(it.raw()) to it }
        handles = now.associate { (call, handle) -> call.id to handle }
        // The audio and the keys come first, so that a new call is never shown with old ones.
        audioState.value = audio
        keypadState.value = now.associate { (call, handle) -> call.id to handle.keypad }
        accountState.value = named
        textState.value = now.associate { (call, handle) -> call.id to handle.rtt }
        callState.value = now.map { it.first }
    }

    /**
     * Takes the real-time text of the calls as it is now. It changes with every character, and
     * nothing else about the calls does then.
     */
    fun textChanged() {
        textState.value = handles.mapValues { it.value.rtt }
    }

    /** Reports that the call [id], which is no longer in the list, is over. */
    fun ended(id: CallId, end: CallEnd?) {
        val call = callState.value.firstOrNull { it.id == id } ?: return
        eventFlow.tryEmit(TelecomEvent.CallEnded(call.copy(state = CallState.Disconnected, end = end)))
    }

    /** Android asks for the call screen. */
    fun showCallScreen(keypad: Boolean) {
        eventFlow.tryEmit(TelecomEvent.ShowCallScreen(keypad))
    }

    override fun send(id: CallId, action: CallAction): ActionResult {
        val waiting = keypadState.value[id]?.waitingToSend != null
        val sims = accountState.value.map { it.id }.toSet()
        val text = textState.value[id] ?: RttSession()
        refusalFor(action, id, callState.value, sims, waiting, text)?.let { return ActionResult.Refused(it) }
        val handle = handles[id] ?: return ActionResult.Refused(ActionRefusal.NoSuchCall)
        return try {
            perform(id, handle, action)
        } catch (failed: RuntimeException) {
            ActionResult.Refused(ActionRefusal.Failed)
        }
    }

    private fun perform(id: CallId, handle: LiveHandle, action: CallAction): ActionResult {
        when (action) {
            CallAction.Answer -> handle.answer()

            CallAction.Reject -> handle.reject()

            is CallAction.RejectWithMessage -> handle.rejectWithMessage(action.message)

            CallAction.End -> handle.disconnect()

            CallAction.Hold -> handle.hold()

            CallAction.Resume -> handle.unhold()

            is CallAction.Merge -> {
                val other = action.with
                if (other == null) {
                    handle.mergeConference()
                } else {
                    handle.conference(handles[other] ?: return ActionResult.Refused(ActionRefusal.NoSuchCall))
                }
            }

            CallAction.Swap -> {
                val call = callState.value.first { it.id == id }
                // Taking a held call off hold makes Android hold the one in front.
                val held = swapTarget(call, callState.value)?.let { handles[it.id] }
                if (held != null) held.unhold() else handle.swapConference()
            }

            CallAction.SeparateFromConference -> handle.splitFromConference()

            is CallAction.Dtmf -> handle.sendTone(action.key)

            is CallAction.ContinuePostDial -> handle.continuePostDial(action.proceed)

            is CallAction.ChooseSim -> if (!handle.choose(action.sim, action.remember)) {
                return ActionResult.Refused(ActionRefusal.UnknownSim)
            }

            CallAction.RequestRtt -> handle.requestRtt()

            is CallAction.AnswerRttRequest -> handle.answerRttRequest(action.accept)

            CallAction.StopRtt -> handle.stopRtt()

            is CallAction.TypeRtt -> if (!handle.typeRtt(action.text)) {
                return ActionResult.Refused(ActionRefusal.Failed)
            }
        }
        // Keys and text are the app's own record; everything else comes back from Android.
        keypadState.value = keypadState.value + (id to handle.keypad)
        textChanged()
        return ActionResult.Requested
    }

    override fun setMuted(muted: Boolean): ActionResult = asked(sound.mute(muted))

    override fun setRoute(route: AudioRouteId): ActionResult {
        val android = androidRoute(route)
        if (android == null || audioState.value.available.none { it.id == route }) {
            return ActionResult.Refused(ActionRefusal.UnknownRoute)
        }
        return asked(sound.route(android))
    }

    override fun silenceRinger(): ActionResult {
        if (callState.value.none { it.state == CallState.Ringing }) {
            return ActionResult.Refused(ActionRefusal.NoSuchCall)
        }
        return asked(sound.silenceRinger())
    }

    private fun asked(done: Boolean): ActionResult =
        if (done) ActionResult.Requested else ActionResult.Refused(ActionRefusal.NoSuchCall)
}
