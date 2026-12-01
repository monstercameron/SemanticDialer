// What the live calls allow and which one matters. Plain functions over the model, shared by call
// screens, real gateways and simulated ones.

package dev.smartdialer.domain.telecom

import dev.smartdialer.model.AudioRouteId
import dev.smartdialer.model.AudioRouteKind
import dev.smartdialer.model.CallAbility
import dev.smartdialer.model.CallAudio
import dev.smartdialer.model.CallEnd
import dev.smartdialer.model.CallEndReason
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.RttSession
import dev.smartdialer.model.SimId

/** The keys that can be sent as tones. */
const val DTMF_KEYS = "0123456789*#"

/** The call is ending or has ended. */
val CallState.isOver: Boolean get() = this == CallState.Disconnecting || this == CallState.Disconnected

/** Calls that stand on their own. The members of a conference are reached through it. */
fun separateCalls(calls: List<PhoneCall>): List<PhoneCall> =
    calls.filter { member -> member.parent == null || calls.none { it.id == member.parent } }

/** The calls inside [conference], in its order. */
fun membersOf(conference: PhoneCall, calls: List<PhoneCall>): List<PhoneCall> =
    conference.children.mapNotNull { child -> calls.firstOrNull { it.id == child } }

/** The call that needs attention first: ringing, then being placed, then in progress, then held. */
fun frontCall(calls: List<PhoneCall>): PhoneCall? = separateCalls(calls).ifEmpty { calls }.minByOrNull {
    when (it.state) {
        CallState.Ringing -> 0
        CallState.Dialing, CallState.ChoosingSim -> 1
        CallState.Active -> 2
        CallState.Holding -> 3
        CallState.Disconnecting, CallState.Disconnected -> 4
    }
}

/** The held call that Swap would bring forward in place of [call], if there is one. */
fun swapTarget(call: PhoneCall, calls: List<PhoneCall>): PhoneCall? {
    if (call.state != CallState.Active && call.state != CallState.Holding) return null
    return separateCalls(calls).firstOrNull { it.id != call.id && it.state == CallState.Holding }
}

/** Whether Swap can do anything for [call]. */
fun canSwap(call: PhoneCall, calls: List<PhoneCall>): Boolean = swapTarget(call, calls) != null ||
    (CallAbility.SwapConference in call.abilities && !call.state.isOver)

/**
 * The Merge request to offer for [call], or null when Android allows none. Joining another call
 * comes before asking a conference to merge its own sides.
 */
fun mergeAction(call: PhoneCall, calls: List<PhoneCall>): CallAction.Merge? {
    if (call.state.isOver) return null
    val other = separateCalls(calls).firstOrNull { it.id in call.mergeableWith && !it.state.isOver }
    return when {
        other != null -> CallAction.Merge(other.id)
        CallAbility.Merge in call.abilities -> CallAction.Merge()
        else -> null
    }
}

/**
 * Why [action] may not be asked of the call [id], or null when it may.
 *
 * [calls] are all live calls, [sims] the SIMs in the phone, [waitingToSend] says that keys of
 * this call wait for the user's go-ahead, and [rtt] is the call's real-time text.
 */
fun refusalFor(
    action: CallAction,
    id: CallId,
    calls: List<PhoneCall>,
    sims: Set<SimId> = emptySet(),
    waitingToSend: Boolean = false,
    rtt: RttSession = RttSession(),
): ActionRefusal? {
    val call = calls.firstOrNull { it.id == id } ?: return ActionRefusal.NoSuchCall
    val state = call.state
    if (state.isOver) return ActionRefusal.WrongState

    fun needs(fits: Boolean) = if (fits) null else ActionRefusal.WrongState

    fun allows(ability: CallAbility) = if (ability in call.abilities) null else ActionRefusal.NotSupported

    return when (action) {
        CallAction.Answer, CallAction.Reject -> needs(state == CallState.Ringing)

        is CallAction.RejectWithMessage -> needs(state == CallState.Ringing)
            ?: allows(CallAbility.RespondWithText)
            // A hidden number cannot be sent a text.
            ?: if (call.party !is Party.Known) {
                ActionRefusal.NotSupported
            } else if (action.message.isBlank()) {
                ActionRefusal.InvalidInput
            } else {
                null
            }

        // A ringing call is declined with Reject, so that a late Hang up never declines one.
        CallAction.End -> needs(state != CallState.Ringing)

        CallAction.Hold -> needs(state == CallState.Active) ?: allows(CallAbility.Hold)

        CallAction.Resume -> needs(state == CallState.Holding && call.parent == null)

        is CallAction.Merge -> {
            val other = action.with
            when {
                other == null -> allows(CallAbility.Merge)
                calls.none { it.id == other } -> ActionRefusal.NoSuchCall
                other !in call.mergeableWith -> ActionRefusal.NotSupported
                else -> needs(calls.none { it.id == other && it.state.isOver })
            }
        }

        CallAction.Swap -> if (canSwap(call, calls)) null else ActionRefusal.NotSupported

        CallAction.SeparateFromConference ->
            needs(call.parent != null) ?: allows(CallAbility.SeparateFromConference)

        is CallAction.Dtmf -> if (action.key !in DTMF_KEYS) {
            ActionRefusal.InvalidInput
        } else {
            needs(state == CallState.Active || state == CallState.Dialing)
        }

        is CallAction.ContinuePostDial -> needs(waitingToSend)

        is CallAction.ChooseSim -> needs(state == CallState.ChoosingSim)
            // Android does not always name the SIMs; then any one in the phone may be chosen.
            ?: if (action.sim in call.simChoices.ifEmpty { sims }) null else ActionRefusal.UnknownSim

        CallAction.RequestRtt -> needs(state == CallState.Active && !rtt.active && !rtt.asking)
            ?: if (rtt.canRequest) null else ActionRefusal.NotSupported

        is CallAction.AnswerRttRequest -> needs(rtt.request != null)

        CallAction.StopRtt -> needs(rtt.active) ?: if (rtt.canStop) null else ActionRefusal.NotSupported

        is CallAction.TypeRtt -> needs(rtt.active)
            ?: if (action.text.isEmpty()) ActionRefusal.InvalidInput else null
    }
}

/**
 * The output the Speaker button goes to: the speaker, or back to [before], the output used before
 * it. If that is gone, a wired headset, then the earpiece, then whatever else there is. Null when
 * there is nowhere to go.
 */
fun speakerToggleTarget(audio: CallAudio, before: AudioRouteId?): AudioRouteId? {
    if (audio.route?.kind != AudioRouteKind.Speaker) {
        return audio.available.firstOrNull { it.kind == AudioRouteKind.Speaker }?.id
    }
    val others = audio.available.filter { it.kind != AudioRouteKind.Speaker }
    val preference = listOf(
        AudioRouteKind.WiredHeadset,
        AudioRouteKind.Earpiece,
        AudioRouteKind.Bluetooth,
        AudioRouteKind.Other,
    )
    val remembered = others.firstOrNull { it.id == before }
    return (remembered ?: others.minByOrNull { preference.indexOf(it.kind) })?.id
}

/**
 * Whether the screen should go dark when something is near it: a call is under way and heard through
 * the earpiece. Never while a SIM has to be chosen, and never before the output is known.
 */
fun wantsScreenOffNearEar(calls: List<PhoneCall>, audio: CallAudio): Boolean =
    audio.route?.kind == AudioRouteKind.Earpiece &&
        calls.none { it.state == CallState.ChoosingSim } &&
        calls.any {
            it.state == CallState.Dialing || it.state == CallState.Active || it.state == CallState.Holding
        }

/** Android's own words for a call that ended because it failed; null for an ordinary ending. */
val CallEnd.failureMessage: String?
    get() = systemMessage?.takeIf {
        it.isNotBlank() &&
            (reason == CallEndReason.Error || reason == CallEndReason.Restricted || reason == CallEndReason.Busy)
    }
