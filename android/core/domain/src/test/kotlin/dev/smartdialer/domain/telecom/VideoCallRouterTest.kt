package dev.smartdialer.domain.telecom

import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.SimId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** With a pretend phone only; the "emergency" number is from the range reserved for fiction. */
class VideoCallRouterTest {
    private val ordinary = PhoneNumber("5550134")
    private val pretendEmergency = PhoneNumber("5550199")
    private val one = SimId("1")
    private val two = SimId("2")

    private class Phone : VideoCallSystem {
        var block: PlaceBlocker? = null
        var all = setOf(SimId("1"), SimId("2"))
        var able = setOf(SimId("1"), SimId("2"))
        var usual: SimId? = null
        var refuses = false
        val asked = mutableListOf<SimId?>()

        override fun blocker() = block

        override fun sims() = all

        override fun videoSims() = able

        override fun defaultSim() = usual

        override fun requestVideo(number: PhoneNumber, sim: SimId?): Boolean {
            asked += sim
            return !refuses
        }
    }

    private val phone = Phone()
    private val router = VideoCallRouter(phone) { it == pretendEmergency }

    @Test
    fun aVideoCallUsesTheChosenSimWhereItCan() {
        assertNull(router.blocker(ordinary, two))
        assertEquals(VideoResult.Placed, router.place(ordinary, two))
        phone.usual = one
        assertEquals(VideoResult.Placed, router.place(ordinary))
        assertEquals(listOf(two, one), phone.asked)
    }

    @Test
    fun anotherSimIsNeverUsedInItsPlace() {
        phone.able = setOf(one)
        val no = VideoResult.Refused(VideoBlocker.SimWithoutVideo)

        assertEquals(no, router.place(ordinary, two))
        phone.usual = two
        assertEquals(no, router.place(ordinary))
        assertTrue(phone.asked.isEmpty())
    }

    @Test
    fun withNoDefaultTheOnlyVideoSimIsUsedAndTheQuestionIsLeftOnlyWhenAllCan() {
        phone.able = setOf(two)
        assertEquals(VideoResult.Placed, router.place(ordinary))
        phone.able = phone.all
        assertEquals(VideoResult.Placed, router.place(ordinary))
        assertEquals(listOf(two, null), phone.asked)
    }

    @Test
    fun everyReasonIsSaidAndNothingIsDialed() {
        assertEquals(VideoBlocker.EmergencyNumber, router.blocker(pretendEmergency))
        phone.able = emptySet()
        assertEquals(VideoBlocker.NoVideoAccount, router.blocker(ordinary))
        phone.block = PlaceBlocker.NotDefaultDialer
        assertEquals(VideoBlocker.NotDefaultDialer, router.blocker(ordinary))
        phone.block = PlaceBlocker.NoPhonePermission
        assertEquals(VideoBlocker.NoPhonePermission, router.blocker(ordinary))
        assertEquals(VideoResult.Failed, router.place(PhoneNumber(" ")))
        assertTrue(phone.asked.isEmpty())
    }

    @Test
    fun aNumberThatCannotBeJudgedIsNotCalledWithVideoAndARefusalIsAFailure() {
        val unsure = VideoCallRouter(phone) { error("unknown") }
        assertEquals(VideoResult.Refused(VideoBlocker.EmergencyNumber), unsure.place(ordinary))
        phone.refuses = true
        assertEquals(VideoResult.Failed, router.place(ordinary))
    }
}
