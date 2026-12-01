package dev.smartdialer.telecom

import dev.smartdialer.domain.telecom.ActionRefusal
import dev.smartdialer.domain.telecom.ActionResult
import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.domain.telecom.PlaceBlocker
import dev.smartdialer.domain.telecom.PlaceResult
import dev.smartdialer.domain.telecom.VoicemailResult
import dev.smartdialer.model.CallId
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Sim
import dev.smartdialer.model.SimId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * With fakes only: nothing here dials, and the "emergency" number is an invented one from the
 * range reserved for fiction.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RealTelecomGatewayTest {
    private val pretendEmergency = PhoneNumber("5550199")
    private val ordinary = PhoneNumber("5550134")

    private class FakePhone : PhoneSystem {
        var block: PlaceBlocker? = null
        var voicemailFails = false
        val log = mutableListOf<String>()

        override fun blocker() = block

        override fun sims() = setOf(SimId("a"))

        override fun request(number: PhoneNumber, sim: SimId?): Boolean {
            log += "place ${number.raw} ${sim?.value}"
            return true
        }

        override fun openSystemDialer(number: PhoneNumber): Boolean {
            log += "system ${number.raw}"
            return true
        }

        override fun voicemail(sim: SimId?): VoicemailResult {
            check(!voicemailFails)
            log += "voicemail ${sim?.value}"
            return VoicemailResult.Calling
        }
    }

    private val phone = FakePhone()
    private var simsNow = listOf(Sim(SimId("a")))

    private fun TestScope.gateway() = RealTelecomGateway(
        system = phone,
        emergency = { it == pretendEmergency },
        readSims = { simsNow },
        scope = backgroundScope,
        main = StandardTestDispatcher(testScheduler),
    )

    @Test
    fun aCallIsPlacedWithTheChosenSim() = runTest {
        assertEquals(PlaceResult.Placed(SimId("a")), gateway().place(ordinary, SimId("a")))
        assertEquals(listOf("place 5550134 a"), phone.log)
    }

    @Test
    fun anEmergencyNumberReachesThePhonesOwnAppWhenThisOneMayNotCall() = runTest {
        phone.block = PlaceBlocker.NotDefaultDialer
        val gateway = gateway()
        assertEquals(PlaceResult.HandedToSystemDialer, gateway.place(pretendEmergency))
        assertEquals(PlaceResult.NotAllowed(PlaceBlocker.NotDefaultDialer), gateway.place(ordinary))
        assertEquals(listOf("system 5550199"), phone.log)
    }

    @Test
    fun voicemailIsRefusedWhenBlockedAndNeverThrows() = runTest {
        val gateway = gateway()
        assertEquals(VoicemailResult.Calling, gateway.callVoicemail())
        phone.voicemailFails = true
        assertEquals(VoicemailResult.Failed, gateway.callVoicemail())
        phone.block = PlaceBlocker.NoPhonePermission
        assertEquals(VoicemailResult.NotAllowed(PlaceBlocker.NoPhonePermission), gateway.callVoicemail())
    }

    @Test
    fun theSimsAreReadAtStartAndAgainOnRequest() = runTest {
        val gateway = gateway()
        runCurrent()
        assertEquals(simsNow, gateway.sims.value)
        simsNow = emptyList()
        gateway.refresh()
        runCurrent()
        assertEquals(emptyList<Sim>(), gateway.sims.value)
    }

    @Test
    fun liveCallsAreNotConnectedYet() = runTest {
        val gateway = gateway()
        assertEquals(emptyList<Any>(), gateway.calls.value)
        assertEquals(ActionResult.Refused(ActionRefusal.NoSuchCall), gateway.send(CallId("x"), CallAction.End))
    }
}
