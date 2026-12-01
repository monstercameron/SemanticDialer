// A pretend phone for the assistant's tests. Nothing is dialed, rung or sent.

package dev.smartdialer.testing.assistant

import dev.smartdialer.domain.telecom.ActionRefusal
import dev.smartdialer.domain.telecom.ActionResult
import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.domain.telecom.KeypadState
import dev.smartdialer.domain.telecom.PlaceBlocker
import dev.smartdialer.domain.telecom.PlaceResult
import dev.smartdialer.domain.telecom.TelecomEvent
import dev.smartdialer.domain.telecom.TelecomGateway
import dev.smartdialer.domain.telecom.VoicemailResult
import dev.smartdialer.model.AudioRouteId
import dev.smartdialer.model.CallAudio
import dev.smartdialer.model.CallDirection
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Sim
import dev.smartdialer.model.SimId
import dev.smartdialer.testing.recording.EVERYONE_NUMBER
import dev.smartdialer.testing.recording.FakeConnectedAt
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.update

/** A [TelecomGateway] the test plays the other end of, with switches to make it misbehave. */
class AssistantFakePhone : TelecomGateway {
    /** Every action asked for, oldest first. */
    val sent = mutableListOf<Pair<CallId, CallAction>>()

    /** An accepted Answer connects the call at once. */
    var answers = true
    var refusesAnswer = false

    /** An accepted End leaves the call where it is. */
    var keepsCallsOnEnd = false
    var refusesEnd = false
    var refusesMute = false

    /** Accepts a request to mute, but the microphone stays open and the phone says so. */
    var ignoresMute = false

    /** What the microphone was doing at the instant each Answer reached the phone. */
    val mutedAtAnswer = mutableListOf<Boolean>()

    /** Runs after each request, as code listening to the phone can. */
    var onUse: () -> Unit = {}

    private val callState = MutableStateFlow<List<PhoneCall>>(emptyList())
    private val audioState = MutableStateFlow(CallAudio())

    override val calls: StateFlow<List<PhoneCall>> = callState
    override val audio: StateFlow<CallAudio> = audioState
    override val sims: StateFlow<List<Sim>> = MutableStateFlow(emptyList())
    override val keypad: StateFlow<Map<CallId, KeypadState>> = MutableStateFlow(emptyMap())
    override val events: Flow<TelecomEvent> = emptyFlow()

    val muted: Boolean get() = audioState.value.muted

    fun call(id: CallId): PhoneCall? = callState.value.firstOrNull { it.id == id }

    /** The actions asked of [id], oldest first. */
    fun actionsOn(id: CallId): List<CallAction> = sent.filter { it.first == id }.map { it.second }

    /** An incoming call starts ringing. */
    fun ring(
        id: CallId = CallId("call"),
        party: Party = Party.Known(PhoneNumber(EVERYONE_NUMBER)),
        emergencyCallback: Boolean = false,
    ): CallId {
        add(
            PhoneCall(
                id,
                party,
                CallState.Ringing,
                CallDirection.Incoming,
                emergencyCallback = emergencyCallback,
            ),
        )
        return id
    }

    fun add(call: PhoneCall) = callState.update { it + call }

    fun change(id: CallId, change: (PhoneCall) -> PhoneCall) =
        callState.update { calls -> calls.map { if (it.id == id) change(it) else it } }

    fun connect(id: CallId) = change(id) {
        it.copy(state = CallState.Active, connectedAt = it.connectedAt ?: FakeConnectedAt)
    }

    fun setState(id: CallId, state: CallState) = change(id) { it.copy(state = state) }

    /** The call is over, as when the other end hangs up. With no call left, nothing stays muted. */
    fun remove(id: CallId) {
        // First, so that whoever hears of the last call going finds the microphone as Android does.
        if (callState.value.all { it.id == id }) audioState.value = CallAudio()
        callState.update { calls -> calls.filter { it.id != id } }
    }

    /** The user, or someone else, turns the microphone off or on. */
    fun userMutes(muted: Boolean) = audioState.update { it.copy(muted = muted) }

    override fun send(id: CallId, action: CallAction): ActionResult {
        sent += id to action
        return perform(id, action).also { onUse() }
    }

    private fun perform(id: CallId, action: CallAction): ActionResult {
        val call = call(id) ?: return ActionResult.Refused(ActionRefusal.NoSuchCall)
        when (action) {
            CallAction.Answer -> {
                mutedAtAnswer += muted
                if (refusesAnswer) return ActionResult.Refused(ActionRefusal.Failed)
                if (call.state != CallState.Ringing) return ActionResult.Refused(ActionRefusal.WrongState)
                if (answers) connect(id)
            }

            CallAction.Reject -> {
                if (call.state != CallState.Ringing) return ActionResult.Refused(ActionRefusal.WrongState)
                remove(id)
            }

            CallAction.End -> {
                if (refusesEnd) return ActionResult.Refused(ActionRefusal.Failed)
                if (!keepsCallsOnEnd) remove(id)
            }

            else -> Unit
        }
        return ActionResult.Requested
    }

    override fun setMuted(muted: Boolean): ActionResult {
        if (refusesMute) return ActionResult.Refused(ActionRefusal.Failed)
        if (callState.value.isEmpty()) return ActionResult.Refused(ActionRefusal.NoSuchCall)
        if (muted && ignoresMute) return ActionResult.Requested
        userMutes(muted)
        onUse()
        return ActionResult.Requested
    }

    override fun setRoute(route: AudioRouteId): ActionResult = ActionResult.Requested

    override fun silenceRinger(): ActionResult = ActionResult.Requested

    override fun placeBlocker(): PlaceBlocker? = PlaceBlocker.NotDefaultDialer

    override suspend fun place(number: PhoneNumber, sim: SimId?): PlaceResult =
        PlaceResult.NotAllowed(PlaceBlocker.NotDefaultDialer)

    override suspend fun callVoicemail(sim: SimId?): VoicemailResult = VoicemailResult.Failed
}
