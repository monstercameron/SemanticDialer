// What the calls layer remembers of a call's emergency decision.

package dev.smartdialer.phone

import dev.smartdialer.platform.telecom.screening.CallEmergency
import dev.smartdialer.platform.telecom.screening.EmergencyStanding

/**
 * One call's standing, from the decision [current] gives. Once the call has been possible it stays
 * so, also should the decision be asked for anew. With no decision to be had the call counts as
 * possible.
 */
internal class StickyEmergency(private val current: () -> CallEmergency?) {
    private var possible = false

    val standing: EmergencyStanding
        get() {
            if (possible) return EmergencyStanding.Possible
            val now = current()?.standing ?: EmergencyStanding.Possible
            if (now == EmergencyStanding.Possible) possible = true
            return now
        }
}
