package dev.smartdialer.domain.telecom

import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.SimId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** With a pretend phone only; the "emergency" number is from the range reserved for fiction. */
class RttCallRouterTest {
    private val ordinary = PhoneNumber("5550134")
    private val pretendEmergency = PhoneNumber("5550199")
    private val one = SimId("1")
    private val two = SimId("2")

    private class Phone : RttCallSystem {
        var block: PlaceBlocker? = null
        var all = setOf(SimId("1"), SimId("2"))
        var able = setOf(SimId("1"), SimId("2"))
        var usual: SimId? = null
        var refuses = false
        var fails = false
        val asked = mutableListOf<SimId?>()

        override fun blocker() = block

        override fun sims() = all

        override fun rttSims(): Set<SimId> {
            check(!fails)
            return able
        }

        override fun defaultSim() = usual

        override fun requestRtt(number: PhoneNumber, sim: SimId?): Boolean {
            asked += sim
            return !refuses
        }
    }

    private val phone = Phone()
    private val router = RttCallRouter(phone) { it == pretendEmergency }

    private fun refused(why: RttBlocker) = RttResult.Refused(why)

    @Test
    fun aCallWithTextUsesTheChosenSimWhereItOffersIt() {
        assertNull(router.blocker(ordinary, two))
        assertEquals(RttResult.Placed, router.place(ordinary, two))
        phone.usual = one
        assertEquals(RttResult.Placed, router.place(ordinary))
        assertEquals(listOf(two, one), phone.asked)
    }

    @Test
    fun itIsOfferedOnlyWhereTheAccountSupportsIt() {
        phone.able = emptySet()
        assertEquals(RttBlocker.NoRttAccount, router.blocker(ordinary))
        phone.able = setOf(one)
        phone.usual = two
        assertEquals(refused(RttBlocker.SimWithoutRtt), router.place(ordinary))
        // Another SIM is never used in place of the one asked for.
        assertEquals(refused(RttBlocker.SimWithoutRtt), router.place(ordinary, two))
        // With no usual SIM the phone would ask, and only one answer could do it.
        phone.usual = null
        assertEquals(RttResult.Placed, router.place(ordinary))
        assertEquals(listOf<SimId?>(one), phone.asked)
    }

    @Test
    fun anEmergencyNumberIsNeverDialedThisWay() {
        assertEquals(RttBlocker.EmergencyNumber, router.blocker(pretendEmergency))
        assertEquals(refused(RttBlocker.EmergencyNumber), router.place(pretendEmergency, one))
        // Nor is a number the phone cannot judge.
        val unsure = RttCallRouter(phone) { error("cannot tell") }
        assertEquals(refused(RttBlocker.EmergencyNumber), unsure.place(ordinary))
        assertTrue(phone.asked.isEmpty())
    }

    @Test
    fun withoutTheRoleOrThePermissionNothingIsDialed() {
        phone.block = PlaceBlocker.NotDefaultDialer
        assertEquals(refused(RttBlocker.NotDefaultDialer), router.place(ordinary))
        phone.block = PlaceBlocker.NoPhonePermission
        assertEquals(refused(RttBlocker.NoPhonePermission), router.place(ordinary))
        assertTrue(phone.asked.isEmpty())
    }

    @Test
    fun aRefusalOrAFailureIsReportedAndNoOrdinaryCallIsMade() {
        phone.refuses = true
        assertEquals(RttResult.Failed, router.place(ordinary, one))
        phone.fails = true
        assertEquals(RttResult.Failed, router.place(ordinary, one))
        assertEquals(RttResult.Failed, router.place(PhoneNumber(" ")))
    }
}
