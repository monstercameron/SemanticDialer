package dev.smartdialer.feature.calls.preview

import dev.smartdialer.domain.data.samePhone
import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.domain.telecom.TelecomGateway
import dev.smartdialer.domain.telecom.frontCall
import dev.smartdialer.domain.telecom.separateCalls
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.CallerVerification
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.PhoneNumber

/**
 * Sets up the simulated calls a sample call page shows. Calls that already fit the page are kept, so
 * moving between the pages of one call does not start it over. [onNewCall] runs before a different
 * call begins.
 */
internal class PreviewScenario(
    private val gateway: TelecomGateway,
    private val phone: PretendPhone,
    private val onNewCall: () -> Unit,
) {
    private val calls: List<PhoneCall> get() = gateway.calls.value

    private fun PhoneCall.isFrom(number: PhoneNumber): Boolean {
        val own = (party as? Party.Known)?.number ?: return false
        return samePhone(own, number)
    }

    /** A call from [number] is ringing and no other call exists. */
    fun ringing(number: PhoneNumber, verification: CallerVerification = CallerVerification.NotChecked): CallId {
        val ringing = calls.singleOrNull()?.takeIf { it.state == CallState.Ringing && it.isFrom(number) }
        if (ringing != null) return ringing.id
        clear()
        onNewCall()
        return phone.ring(number, verification)
    }

    /**
     * A call is under way with [number], or with whoever is on the line when [number] is null and
     * there is one. [fallback] is called when nobody was named.
     */
    suspend fun talking(number: PhoneNumber?, fallback: PhoneNumber) {
        val fitting = if (number == null) frontCall(calls) else calls.firstOrNull { it.isFrom(number) }
        if (fitting != null) {
            if (fitting.state == CallState.Ringing) gateway.send(fitting.id, CallAction.Answer)
            return
        }
        clear()
        onNewCall()
        dial(number ?: fallback)?.let(phone::connect)
    }

    /**
     * Two calls: [first] on hold and [second] being placed. Returns the call still to be connected,
     * or null when there were two calls or a conference already.
     */
    suspend fun twoCalls(first: PhoneNumber, second: PhoneNumber): CallId? {
        val separate = separateCalls(calls)
        if (separate.size >= 2 || separate.any { it.isConference }) return null
        val current = separate.singleOrNull()?.takeIf { it.state != CallState.Ringing }
        if (current == null) talking(first, first)
        val inProgress = frontCall(calls) ?: return null
        // The second call is to somebody else.
        return dial(if (inProgress.isFrom(second)) first else second)
    }

    /** Places a call with the first SIM, so that nothing asks which one to use. */
    private suspend fun dial(number: PhoneNumber): CallId? {
        val before = calls.map { it.id }.toSet()
        gateway.place(number, gateway.sims.value.firstOrNull()?.id)
        return calls.firstOrNull { it.id !in before }?.id
    }

    /** Ends every call. */
    fun clear() {
        separateCalls(calls).forEach {
            val action = if (it.state == CallState.Ringing) CallAction.Reject else CallAction.End
            gateway.send(it.id, action)
        }
    }
}
