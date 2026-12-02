// What the calls layer remembers of a call's emergency decision.

package dev.smartdialer.phone

import dev.smartdialer.platform.telecom.screening.CallEmergency
import dev.smartdialer.platform.telecom.screening.EmergencyStanding

/**
 * One call's standing: the decision [take] was last given, and what has been seen of it. Once the
 * call has been possible it stays so, except while waiting for a missing account. A call that was
 * asked about and for which no decision could be had counts as possible. A call that has not yet
 * been asked about counts as possible too, but that is not remembered: it only means "not yet", and
 * must never make an ordinary call a possible callback for the rest of its life.
 */
internal class StickyEmergency {
    private var decision: CallEmergency? = null
    private var decidedFor: String? = null
    private var decidedPresentation: Int? = null
    private var possible = false

    val standing: EmergencyStanding
        get() {
            if (possible) return EmergencyStanding.Possible
            val current = decision ?: return EmergencyStanding.Possible
            val now = current.standing
            if (current.permanentlyPossible) {
                possible = true
                return EmergencyStanding.Possible
            }
            return now
        }

    /**
     * Takes what Android now says of the call, [now], whose other party is [handle]; null when no
     * decision could be had. A change in the handle or its presentation needs a fresh decision.
     * Returns the decision when it is a new one to wait for.
     */
    fun take(handle: String?, now: CallEmergency?, presentation: Int? = null): CallEmergency? {
        // Whatever was possible before stays so, before the decision may be replaced.
        standing
        if (now == null) {
            if (decision == null) possible = true
            return null
        }
        if (decision != null && handle == decidedFor && presentation == decidedPresentation) return null
        decision = now
        decidedFor = handle
        decidedPresentation = presentation
        return now
    }

    /** Waits for the checks of the present decision, if any, and says whether the call may be one. */
    suspend fun mayBe(): Boolean {
        decision?.possible()
        return standing != EmergencyStanding.RuledOut
    }
}
