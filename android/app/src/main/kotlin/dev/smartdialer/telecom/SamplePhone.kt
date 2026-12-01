package dev.smartdialer.telecom

import dev.smartdialer.domain.telecom.TelecomGateway
import dev.smartdialer.feature.calls.preview.PretendPhone
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallerVerification
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.sample.telecom.SimulatedTelecom

/**
 * The simulated phone of the sample pages, which can also play the other end of a call. Only this
 * gateway is a [PretendPhone]: the real one never is.
 */
internal class SamplePhone(private val phone: SimulatedTelecom) :
    TelecomGateway by phone,
    PretendPhone {
    override fun ring(number: PhoneNumber, verification: CallerVerification): CallId =
        phone.ring(Party.Known(number), verification = verification)

    override fun connect(call: CallId) {
        phone.connect(call)
    }
}
