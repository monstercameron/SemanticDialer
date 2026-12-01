package dev.smartdialer.feature.calls.state

import androidx.compose.runtime.Stable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.smartdialer.domain.telecom.ActionResult
import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.domain.telecom.TelecomGateway
import dev.smartdialer.domain.telecom.mergeAction
import dev.smartdialer.domain.telecom.speakerToggleTarget
import dev.smartdialer.feature.calls.recording.CallRecorder
import dev.smartdialer.feature.calls.recording.UnavailableRecorder
import dev.smartdialer.model.AudioRouteId
import dev.smartdialer.model.AudioRouteKind
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.SimId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What the calls of one phone have beyond the gateway itself. Real calls have none of it yet. */
class CallSupport(
    val names: StateFlow<Map<PhoneNumber, KnownCaller?>> = MutableStateFlow(emptyMap()),
    val recorder: CallRecorder = UnavailableRecorder,
    /** The calls that screening marked as likely spam. */
    val spam: StateFlow<Set<CallId>> = MutableStateFlow(emptySet()),
)

/** What a call screen can ask for. Each request names the call the user was looking at. */
@Stable
interface CallActions {
    fun answer(call: CallId)

    fun decline(call: CallId)

    /**
     * Declines the ringing [call] and has Android send [message] to the caller. False when it could
     * not be asked, as when the call has stopped ringing.
     */
    fun replyWithText(call: CallId, message: String): Boolean

    /** Hangs up. A call that is still ringing is declined instead. */
    fun end(call: CallId)

    fun toggleMute()

    fun toggleSpeaker()

    fun toggleHold(call: CallId)

    fun swap(call: CallId)

    fun merge(call: CallId)

    /** Takes a member out of its conference. */
    fun separate(member: CallId)

    fun sendTone(call: CallId, key: Char)

    fun setRoute(route: AudioRouteId)

    /** Chooses the SIM for this call only; no setting changes. */
    fun chooseSim(call: CallId, sim: SimId)

    fun continuePostDial(call: CallId, proceed: Boolean)

    fun toggleRecording(call: CallId)

    /** Asks the other side to start real-time text. */
    fun requestText(call: CallId) = Unit

    /** Answers the other side's request to start real-time text. */
    fun answerTextRequest(call: CallId, accept: Boolean) = Unit

    /** Turns real-time text off, leaving the call on. */
    fun stopText(call: CallId) = Unit

    /** Sends [text] as real-time text: new characters, erases and line ends. False when it cannot be. */
    fun sendText(call: CallId, text: String): Boolean = false
}

/** A call that the user ended here, leaving no call behind. */
data class FinishedCall(val call: PhoneCall, val recorded: Boolean, val spam: Boolean = false)

/**
 * The state of the call screens for one [gateway], real or pretend. Requests go to the gateway; what
 * happened comes back through [view].
 */
class CallViewModel(private val gateway: TelecomGateway, private val support: CallSupport) :
    ViewModel(),
    CallActions {
    private val beforeSpeaker = MutableStateFlow<AudioRouteId?>(null)
    private val over = MutableStateFlow<FinishedCall?>(null)

    /** Set when the user ends or declines the last call. Take it with [takeFinished]. */
    val finished: StateFlow<FinishedCall?> = over.asStateFlow()

    private val phone =
        combine(gateway.calls, gateway.audio, gateway.keypad, gateway.sims) { calls, audio, keys, sims ->
            CallInputs(calls, audio, keys, sims)
        }.combine(support.spam) { now, spam -> now.copy(spam = spam) }
            .combine(gateway.rtt) { now, text -> now.copy(rtt = text) }

    /** What to draw. It starts with the calls as they are now. */
    val view: StateFlow<CallsView> =
        combine(phone, support.names, support.recorder.states, beforeSpeaker) { now, names, recording, before ->
            callsView(
                now.copy(
                    names = names,
                    recording = recording,
                    noRecording = support.recorder.absent,
                    routeBeforeSpeaker = before,
                ),
            )
        }.stateIn(viewModelScope, SharingStarted.Eagerly, callsView(inputsNow()))

    init {
        viewModelScope.launch { gateway.audio.collect { remember(it.route?.id, it.route?.kind) } }
    }

    private fun inputsNow() = CallInputs(
        calls = gateway.calls.value,
        audio = gateway.audio.value,
        keypad = gateway.keypad.value,
        sims = gateway.sims.value,
        names = support.names.value,
        recording = support.recorder.states.value,
        noRecording = support.recorder.absent,
        spam = support.spam.value,
        rtt = gateway.rtt.value,
    )

    private fun remember(route: AudioRouteId?, kind: AudioRouteKind?) {
        if (route != null && kind != AudioRouteKind.Speaker) beforeSpeaker.value = route
    }

    /** The finished call, once. */
    fun takeFinished(): FinishedCall? = over.getAndUpdate { null }

    private fun call(id: CallId) = gateway.calls.value.firstOrNull { it.id == id }

    private fun send(id: CallId, action: CallAction): Boolean {
        val asked = gateway.send(id, action) == ActionResult.Requested
        support.recorder.refresh()
        return asked
    }

    /** Sends [action], which may end the call, and notes when no call is left. */
    private fun leave(id: CallId, action: CallAction): Boolean {
        val leaving = call(id) ?: return false
        val ids = listOf(id) + leaving.children
        // Read before the request: the mark may go away with the call.
        val spam = isLikelySpam(leaving, support.spam.value, support.names.value)
        val asked = send(id, action)
        if (gateway.calls.value.isEmpty()) {
            over.value = FinishedCall(leaving, ids.any(support.recorder::wasRecorded), spam)
        }
        return asked
    }

    override fun answer(call: CallId) {
        send(call, CallAction.Answer)
    }

    override fun decline(call: CallId) {
        leave(call, CallAction.Reject)
    }

    override fun replyWithText(call: CallId, message: String): Boolean =
        leave(call, CallAction.RejectWithMessage(message))

    override fun end(call: CallId) {
        leave(call, if (call(call)?.state == CallState.Ringing) CallAction.Reject else CallAction.End)
    }

    override fun toggleMute() {
        gateway.setMuted(!gateway.audio.value.muted)
    }

    override fun toggleSpeaker() {
        val audio = gateway.audio.value
        remember(audio.route?.id, audio.route?.kind)
        speakerToggleTarget(audio, beforeSpeaker.value)?.let(gateway::setRoute)
    }

    override fun toggleHold(call: CallId) {
        val held = call(call)?.state == CallState.Holding
        send(call, if (held) CallAction.Resume else CallAction.Hold)
    }

    override fun swap(call: CallId) {
        send(call, CallAction.Swap)
    }

    override fun merge(call: CallId) {
        val front = call(call) ?: return
        mergeAction(front, gateway.calls.value)?.let { send(call, it) }
    }

    override fun separate(member: CallId) {
        send(member, CallAction.SeparateFromConference)
    }

    override fun sendTone(call: CallId, key: Char) {
        send(call, CallAction.Dtmf(key))
    }

    override fun setRoute(route: AudioRouteId) {
        gateway.setRoute(route)
    }

    override fun chooseSim(call: CallId, sim: SimId) {
        send(call, CallAction.ChooseSim(sim))
    }

    override fun continuePostDial(call: CallId, proceed: Boolean) {
        send(call, CallAction.ContinuePostDial(proceed))
    }

    override fun toggleRecording(call: CallId) = support.recorder.toggle(call)

    override fun requestText(call: CallId) {
        send(call, CallAction.RequestRtt)
    }

    override fun answerTextRequest(call: CallId, accept: Boolean) {
        send(call, CallAction.AnswerRttRequest(accept))
    }

    override fun stopText(call: CallId) {
        send(call, CallAction.StopRtt)
    }

    // Straight to the phone: typing changes nothing the recorder looks at.
    override fun sendText(call: CallId, text: String): Boolean =
        gateway.send(call, CallAction.TypeRtt(text)) == ActionResult.Requested
}
