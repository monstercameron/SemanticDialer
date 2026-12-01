package dev.smartdialer.feature.calls

import dev.smartdialer.domain.telecom.ActionRefusal
import dev.smartdialer.domain.telecom.ActionResult
import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.domain.telecom.KeypadState
import dev.smartdialer.domain.telecom.PlaceResult
import dev.smartdialer.domain.telecom.TelecomEvent
import dev.smartdialer.domain.telecom.TelecomGateway
import dev.smartdialer.domain.telecom.VoicemailResult
import dev.smartdialer.domain.telecom.refusalFor
import dev.smartdialer.feature.calls.preview.PretendPhone
import dev.smartdialer.model.AudioRoute
import dev.smartdialer.model.AudioRouteId
import dev.smartdialer.model.AudioRouteKind
import dev.smartdialer.model.CallAbility
import dev.smartdialer.model.CallAudio
import dev.smartdialer.model.CallDirection
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.CallerVerification
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Sim
import dev.smartdialer.model.SimId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import java.time.Instant

internal val EARPIECE = AudioRoute(AudioRouteId("earpiece"), AudioRouteKind.Earpiece)
internal val SPEAKER = AudioRoute(AudioRouteId("speaker"), AudioRouteKind.Speaker)

internal val CONNECTED_AT: Instant = Instant.parse("2026-12-01T18:00:00Z")

internal fun call(
    id: String,
    state: CallState = CallState.Active,
    number: String? = "5550134",
    abilities: Set<CallAbility> = setOf(CallAbility.Hold),
) = PhoneCall(
    id = CallId(id),
    party = number?.let { Party.Known(PhoneNumber(it)) } ?: Party.Hidden,
    state = state,
    direction = CallDirection.Incoming,
    abilities = abilities,
    connectedAt = CONNECTED_AT.takeIf { state == CallState.Active || state == CallState.Holding },
)

/** A small pretend phone. Requests take effect at once, and are kept in [sent]. */
internal class FakePhone :
    TelecomGateway,
    PretendPhone {
    override val calls = MutableStateFlow<List<PhoneCall>>(emptyList())
    override val audio = MutableStateFlow(CallAudio(route = EARPIECE, available = listOf(EARPIECE, SPEAKER)))
    override val sims: StateFlow<List<Sim>> = MutableStateFlow(listOf(Sim(SimId("a"), name = "Work")))
    override val keypad = MutableStateFlow<Map<CallId, KeypadState>>(emptyMap())
    override val events = emptyFlow<TelecomEvent>()
    val sent = mutableListOf<Pair<CallId, CallAction>>()
    private var made = 0

    override fun placeBlocker() = null

    override suspend fun place(number: PhoneNumber, sim: SimId?): PlaceResult {
        change { if (it.state == CallState.Active) it.copy(state = CallState.Holding) else it }
        calls.value += call("placed-${++made}", CallState.Dialing, number.raw)
        return PlaceResult.Placed(sim)
    }

    override suspend fun callVoicemail(sim: SimId?) = VoicemailResult.Failed

    override fun ring(number: PhoneNumber, verification: CallerVerification): CallId {
        val ringing = call("rang-${++made}", CallState.Ringing, number.raw).copy(verification = verification)
        calls.value += ringing
        return ringing.id
    }

    override fun connect(call: CallId) {
        change {
            if (it.id == call) it.copy(state = CallState.Active, connectedAt = CONNECTED_AT) else it
        }
    }

    private fun change(how: (PhoneCall) -> PhoneCall) {
        calls.value = calls.value.map(how)
    }

    override fun send(id: CallId, action: CallAction): ActionResult {
        refusalFor(action, id, calls.value)?.let { return ActionResult.Refused(it) }
        sent += id to action
        when (action) {
            CallAction.Answer -> connect(id)
            CallAction.Reject, CallAction.End -> calls.value = calls.value.filterNot { it.id == id }
            is CallAction.RejectWithMessage -> calls.value = calls.value.filterNot { it.id == id }
            CallAction.Hold -> change { if (it.id == id) it.copy(state = CallState.Holding) else it }
            CallAction.Resume -> change { if (it.id == id) it.copy(state = CallState.Active) else it }
            else -> Unit
        }
        return ActionResult.Requested
    }

    override fun setMuted(muted: Boolean): ActionResult {
        audio.value = audio.value.copy(muted = muted)
        return ActionResult.Requested
    }

    override fun setRoute(route: AudioRouteId): ActionResult {
        val wanted = audio.value.available.firstOrNull { it.id == route }
            ?: return ActionResult.Refused(ActionRefusal.UnknownRoute)
        audio.value = audio.value.copy(route = wanted)
        return ActionResult.Requested
    }

    override fun silenceRinger(): ActionResult = ActionResult.Requested
}
