package dev.smartdialer.feature.calls.preview

import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallerVerification
import dev.smartdialer.model.PhoneNumber

/**
 * The other end of a simulated phone. Only a telecom gateway that pretends implements this, and
 * only then do the call pages set up sample calls, act out a recording notice and show the sample
 * extras. The real gateway must never implement it.
 */
interface PretendPhone {
    /** Someone calls from [number]. */
    fun ring(number: PhoneNumber, verification: CallerVerification = CallerVerification.NotChecked): CallId

    /** The other end answers a call being placed. */
    fun connect(call: CallId)
}
