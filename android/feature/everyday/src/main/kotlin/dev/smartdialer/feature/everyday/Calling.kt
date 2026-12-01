package dev.smartdialer.feature.everyday

import androidx.annotation.StringRes
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.domain.telecom.PlaceBlocker
import dev.smartdialer.domain.telecom.PlaceFailure
import dev.smartdialer.domain.telecom.PlaceResult
import dev.smartdialer.domain.telecom.RttBlocker
import dev.smartdialer.domain.telecom.RttResult
import dev.smartdialer.domain.telecom.TelecomGateway
import dev.smartdialer.domain.telecom.boundedSimLookup
import dev.smartdialer.domain.telecom.savedSim
import dev.smartdialer.model.CallState
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.SimId
import kotlinx.coroutines.CancellationException

/**
 * Places the calls a page asks for, only through the telecom gateway of the page's origin. The
 * gateway keeps the emergency call rules, so nothing here checks, changes or delays a number, and
 * nothing is awaited before the gateway is asked.
 */
internal class Caller(private val origin: DataOrigin, private val telecom: TelecomGateway) {
    /**
     * Calls [number] with [sim], or the phone's own choice when null. A real call has Android's
     * call screen; a sample call opens the preview about [person].
     */
    suspend fun call(number: PhoneNumber, sim: SimId?, person: PersonId): CallOutcome = try {
        if (origin == DataOrigin.Sample) endPreviews()
        val before = telecom.calls.value.map { it.id }.toSet()
        // The pretend phone would otherwise stop to ask which SIM.
        val chosen = sim ?: if (origin == DataOrigin.Sample) telecom.sims.value.firstOrNull()?.id else null
        when (val result = telecom.place(number, chosen)) {
            is PlaceResult.Placed -> CallOutcome(
                placed = true,
                event = if (origin == DataOrigin.Sample) {
                    PageEvent.ShowCall(person, telecom.calls.value.lastOrNull { it.id !in before }?.id)
                } else {
                    null
                },
            )

            PlaceResult.HandedToSystemDialer -> CallOutcome(placed = false)

            is PlaceResult.NotAllowed -> refused(
                when (result.blocker) {
                    PlaceBlocker.NotDefaultDialer -> R.string.everyday_call_not_default
                    PlaceBlocker.NoPhonePermission -> R.string.everyday_call_no_permission
                },
            )

            is PlaceResult.Failed -> refused(
                if (result.reason == PlaceFailure.NoNumber) {
                    R.string.everyday_call_no_number
                } else {
                    R.string.everyday_call_failed
                },
            )
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failed: RuntimeException) {
        refused(R.string.everyday_call_failed)
    }

    /**
     * The SIM to ask [call] for: [chosen], the one the page shows. Where that is none and [person]
     * is only a number, a choice saved under another way of writing it is looked for, as the keypad
     * does, and [unknown] is told if it cannot be learned in time. A possible emergency number is
     * never held up.
     */
    suspend fun simFor(
        number: PhoneNumber,
        person: PersonId,
        chosen: SimId?,
        data: Repositories,
        unknown: () -> Unit,
    ): SimId? {
        if (chosen != null || person != PersonId.ofNumber(number) || telecom.mayBeEmergency(number)) return chosen
        val learned = boundedSimLookup { Learned(savedSim(number, null, data.contacts, data.personPrefs)) }
        if (learned == null) unknown()
        return learned?.sim
    }

    /** What was learned: [sim] is null where nothing is saved. */
    private class Learned(val sim: SimId?)

    // A new preview takes the place of the one before it, which the pretend phone would otherwise
    // keep dialing and so refuse the next. Only ever for the sample: real calls are never touched.
    private fun endPreviews() = telecom.calls.value.forEach { live ->
        telecom.send(live.id, if (live.state == CallState.Ringing) CallAction.Reject else CallAction.End)
    }

    private fun refused(@StringRes why: Int) = CallOutcome(placed = false, event = PageEvent.Say(why))
}

/** Why a call cannot be started with real-time text, in words. */
@get:StringRes
internal val RttBlocker.words: Int
    get() = when (this) {
        RttBlocker.NotDefaultDialer -> R.string.everyday_call_not_default
        RttBlocker.NoPhonePermission -> R.string.everyday_call_no_permission
        RttBlocker.EmergencyNumber -> R.string.everyday_rtt_emergency
        RttBlocker.NoRttAccount -> R.string.everyday_rtt_no_account
        RttBlocker.SimWithoutRtt -> R.string.everyday_rtt_sim
        RttBlocker.NotSupported -> R.string.everyday_rtt_unsupported
    }

/** Whether [number] can be called with real-time text now. In doubt it is not offered. */
internal suspend fun TelecomGateway.offersRtt(number: PhoneNumber, sim: SimId?): Boolean = try {
    rttBlocker(number, sim) == null
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failed: RuntimeException) {
    false
}

/** Starts a call with real-time text, where the phone allows it; otherwise says why not. */
internal suspend fun TelecomGateway.callWithRtt(number: PhoneNumber, sim: SimId?): CallOutcome = try {
    when (val result = placeRtt(number, sim)) {
        RttResult.Placed -> CallOutcome(placed = true)
        is RttResult.Refused -> CallOutcome(placed = false, event = PageEvent.Say(result.blocker.words))
        RttResult.Failed -> CallOutcome(placed = false, event = PageEvent.Say(R.string.everyday_rtt_failed))
    }
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failed: RuntimeException) {
    CallOutcome(placed = false, event = PageEvent.Say(R.string.everyday_rtt_failed))
}

/** What came of asking for a call. [placed] means the phone has it; [event] is left for the page. */
internal data class CallOutcome(val placed: Boolean, val event: PageEvent? = null)
