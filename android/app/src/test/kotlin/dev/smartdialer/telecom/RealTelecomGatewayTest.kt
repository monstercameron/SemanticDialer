package dev.smartdialer.telecom

import dev.smartdialer.domain.telecom.ActionResult
import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.domain.telecom.KeypadState
import dev.smartdialer.domain.telecom.PlaceBlocker
import dev.smartdialer.domain.telecom.PlaceResult
import dev.smartdialer.domain.telecom.RttBlocker
import dev.smartdialer.domain.telecom.RttResult
import dev.smartdialer.domain.telecom.TelecomEvent
import dev.smartdialer.domain.telecom.VoicemailResult
import dev.smartdialer.model.AudioRouteId
import dev.smartdialer.model.CallAudio
import dev.smartdialer.model.CallId
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RttSession
import dev.smartdialer.model.Sim
import dev.smartdialer.model.SimId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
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

        var textSims = setOf(SimId("a"))

        override fun rttSims() = textSims

        override fun requestRtt(number: PhoneNumber, sim: SimId?): Boolean {
            log += "text ${number.raw} ${sim?.value}"
            return true
        }

        override fun voicemail(sim: SimId?): VoicemailResult {
            check(!voicemailFails)
            log += "voicemail ${sim?.value}"
            return VoicemailResult.Calling
        }
    }

    private class FakeLive : LiveCallControl {
        override val calls = MutableStateFlow(emptyList<PhoneCall>())
        override val audio = MutableStateFlow(CallAudio())
        override val keypad = MutableStateFlow(emptyMap<CallId, KeypadState>())
        override val events = emptyFlow<TelecomEvent>()
        override val accounts = MutableStateFlow(emptyList<Sim>())
        override val rtt = MutableStateFlow(emptyMap<CallId, RttSession>())
        val sent = mutableListOf<Pair<CallId, CallAction>>()

        override fun send(id: CallId, action: CallAction): ActionResult {
            sent += id to action
            return ActionResult.Requested
        }

        override fun setMuted(muted: Boolean): ActionResult = ActionResult.Requested

        override fun setRoute(route: AudioRouteId): ActionResult = ActionResult.Requested

        override fun silenceRinger(): ActionResult = ActionResult.Requested
    }

    private val phone = FakePhone()
    private val live = FakeLive()
    private var simsNow = listOf(Sim(SimId("a")))

    private fun TestScope.gateway() = RealTelecomGateway(
        system = phone,
        emergency = { it == pretendEmergency },
        readSims = { simsNow },
        scope = backgroundScope,
        main = StandardTestDispatcher(testScheduler),
        live = live,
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
    fun aCallWithTextIsAskedForOnlyWhereTheAccountOffersIt() = runTest {
        val gateway = gateway()
        assertEquals(null, gateway.rttBlocker(ordinary, SimId("a")))
        assertEquals(RttResult.Placed, gateway.placeRtt(ordinary, SimId("a")))
        phone.textSims = emptySet()
        assertEquals(RttResult.Refused(RttBlocker.NoRttAccount), gateway.placeRtt(ordinary, SimId("a")))
        assertEquals(listOf("text 5550134 a"), phone.log)
    }

    @Test
    fun anEmergencyNumberKeepsItsOrdinaryRoute() = runTest {
        val gateway = gateway()
        assertEquals(RttResult.Refused(RttBlocker.EmergencyNumber), gateway.placeRtt(pretendEmergency, SimId("a")))
        assertEquals(PlaceResult.Placed(), gateway.place(pretendEmergency, SimId("a")))
        // No SIM of ours and no text: the phone is asked as always.
        assertEquals(listOf("place 5550199 null"), phone.log)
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
    fun liveCallsComeFromTheLiveControl() = runTest {
        val gateway = gateway()
        assertSame(live.calls, gateway.calls)
        gateway.send(CallId("x"), CallAction.End)
        assertEquals(listOf(CallId("x") to CallAction.End), live.sent)
    }

    @Test
    fun theSimsIncludeWhatOnlyTheCallsName() = runTest {
        val gateway = gateway()
        runCurrent()
        live.accounts.value = listOf(Sim(SimId("a"), name = "Work"), Sim(SimId("b"), name = "Net"))
        runCurrent()
        assertEquals(listOf(Sim(SimId("a"), name = "Work"), Sim(SimId("b"), name = "Net")), gateway.sims.value)
    }
}
