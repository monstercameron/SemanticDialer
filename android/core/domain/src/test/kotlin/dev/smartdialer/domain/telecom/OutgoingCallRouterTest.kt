package dev.smartdialer.domain.telecom

import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.SimId
import org.junit.Assert.assertEquals
import org.junit.Test

private val EMERGENCY = PhoneNumber("555-0199")
private val ORDINARY = PhoneNumber(" +1 (415) 555-0112 ")
private val SIM = SimId("sim")

class OutgoingCallRouterTest {
    private class Phone(
        var blocker: PlaceBlocker? = null,
        var accepts: Boolean = true,
        var broken: Boolean = false,
        var dialerOpens: Boolean = true,
    ) : OutgoingCallSystem {
        val requests = mutableListOf<Pair<PhoneNumber, SimId?>>()
        val handed = mutableListOf<PhoneNumber>()

        override fun blocker(): PlaceBlocker? {
            if (broken) throw SecurityException()
            return blocker
        }

        override fun sims(): Set<SimId> = setOf(SIM)

        override fun request(number: PhoneNumber, sim: SimId?): Boolean {
            if (broken) throw SecurityException()
            if (accepts) requests += number to sim
            return accepts
        }

        override fun openSystemDialer(number: PhoneNumber): Boolean {
            handed += number
            return dialerOpens
        }
    }

    private fun router(phone: Phone, emergency: EmergencyNumbers = EmergencyNumbers { it == EMERGENCY }) =
        OutgoingCallRouter(phone, emergency)

    @Test
    fun theNumberIsPassedOnExactlyWithItsSim() {
        val phone = Phone()
        assertEquals(PlaceResult.Placed(SIM), router(phone).place(ORDINARY, SIM))
        assertEquals(listOf(ORDINARY to SIM), phone.requests)
    }

    @Test
    fun aSimThatIsGoneIsLeftToAndroid() {
        val phone = Phone()
        assertEquals(PlaceResult.Placed(null), router(phone).place(ORDINARY, SimId("old")))
        assertEquals(listOf(ORDINARY to null), phone.requests)
    }

    @Test
    fun anEmergencyNumberIsNeverTiedToASim() {
        val phone = Phone()
        assertEquals(PlaceResult.Placed(null), router(phone).place(EMERGENCY, SIM))
        assertEquals(listOf(EMERGENCY to null), phone.requests)
    }

    @Test
    fun aBlockedAppHandsOnlyEmergencyNumbersToTheSystemDialer() {
        val phone = Phone(blocker = PlaceBlocker.NotDefaultDialer)
        assertEquals(PlaceResult.NotAllowed(PlaceBlocker.NotDefaultDialer), router(phone).place(ORDINARY))
        assertEquals(PlaceResult.HandedToSystemDialer, router(phone).place(EMERGENCY))
        assertEquals(listOf(EMERGENCY), phone.handed)
        assertEquals(emptyList<Any>(), phone.requests)
    }

    @Test
    fun aRefusedCallFallsBackOnlyForEmergencyNumbers() {
        val phone = Phone(accepts = false)
        assertEquals(PlaceResult.Failed(PlaceFailure.Refused), router(phone).place(ORDINARY))
        assertEquals(PlaceResult.HandedToSystemDialer, router(phone).place(EMERGENCY))
        phone.dialerOpens = false
        assertEquals(PlaceResult.Failed(PlaceFailure.NoDialer), router(phone).place(EMERGENCY))
    }

    @Test
    fun anUnjudgeableNumberOnABrokenPhoneStillReachesTheSystemDialer() {
        val phone = Phone(broken = true)
        val result = router(phone) { throw IllegalStateException() }.place(ORDINARY, SIM)
        assertEquals(PlaceResult.HandedToSystemDialer, result)
        assertEquals(listOf(ORDINARY), phone.handed)
    }

    @Test
    fun blankTextIsNotDialed() {
        val phone = Phone()
        assertEquals(PlaceResult.Failed(PlaceFailure.NoNumber), router(phone).place(PhoneNumber("  ")))
        assertEquals(emptyList<Any>(), phone.requests)
    }
}
