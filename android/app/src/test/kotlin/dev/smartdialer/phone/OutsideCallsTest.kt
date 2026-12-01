package dev.smartdialer.phone

import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.telecom.ActionResult
import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.domain.telecom.KeypadState
import dev.smartdialer.domain.telecom.PlaceBlocker
import dev.smartdialer.domain.telecom.PlaceFailure
import dev.smartdialer.domain.telecom.PlaceResult
import dev.smartdialer.domain.telecom.SIM_LOOKUP_MILLIS
import dev.smartdialer.domain.telecom.VoicemailResult
import dev.smartdialer.model.AudioRouteId
import dev.smartdialer.model.CallAudio
import dev.smartdialer.model.CallId
import dev.smartdialer.model.Contact
import dev.smartdialer.model.Person
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonNumber
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RttSession
import dev.smartdialer.model.Sim
import dev.smartdialer.model.SimId
import dev.smartdialer.telecom.LiveCallControl
import dev.smartdialer.telecom.PhoneSystem
import dev.smartdialer.telecom.RealTelecomGateway
import dev.smartdialer.testing.data.FakeRepositories
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private val WORK = SimId("work")
private val HOME = SimId("home")

/** The missed call's "Call back" and the widgets. Nothing here dials: the phone is made up. */
@OptIn(ExperimentalCoroutinesApi::class)
class OutsideCallsTest {
    private val emergency = PhoneNumber("5550199")
    private val ada = PhoneNumber("+14155550112")

    private class FakePhone : PhoneSystem {
        val asked = mutableListOf<Pair<String, SimId?>>()
        var accepts = true
        var blocked: PlaceBlocker? = null

        override fun blocker() = blocked

        override fun sims() = setOf(WORK, HOME)

        override fun videoSims() = emptySet<SimId>()

        override fun request(number: PhoneNumber, sim: SimId?): Boolean {
            if (accepts) asked += number.raw to sim
            return accepts
        }

        override fun requestVideo(number: PhoneNumber, sim: SimId?) = false

        override fun openSystemDialer(number: PhoneNumber) = false

        override fun voicemail(sim: SimId?): VoicemailResult = VoicemailResult.Failed
    }

    private object NoCalls : LiveCallControl {
        override val calls = MutableStateFlow(emptyList<PhoneCall>())
        override val audio = MutableStateFlow(CallAudio())
        override val keypad = MutableStateFlow(emptyMap<CallId, KeypadState>())
        override val events = emptyFlow<dev.smartdialer.domain.telecom.TelecomEvent>()
        override val accounts = MutableStateFlow(emptyList<Sim>())
        override val rtt = MutableStateFlow(emptyMap<CallId, RttSession>())

        override fun send(id: CallId, action: CallAction): ActionResult = ActionResult.Requested

        override fun setMuted(muted: Boolean): ActionResult = ActionResult.Requested

        override fun setRoute(route: AudioRouteId): ActionResult = ActionResult.Requested

        override fun silenceRinger(): ActionResult = ActionResult.Requested
    }

    private val phone = FakePhone()
    private val data = FakeRepositories()
    private val answers = mutableListOf<Pair<PlaceResult, Boolean>>()
    private var looked = 0

    private fun TestScope.calls(contacts: ContactRepository = data.contacts): OutsideCalls {
        val main = UnconfinedTestDispatcher(testScheduler)
        val gateway = RealTelecomGateway(
            system = phone,
            emergency = { it == emergency },
            readSims = { emptyList() },
            scope = backgroundScope,
            main = main,
            live = NoCalls,
        )
        return OutsideCalls(
            telecom = { gateway },
            contacts = {
                looked++
                contacts
            },
            prefs = { data.personPrefs },
            scope = CoroutineScope(backgroundScope.coroutineContext + main),
        )
    }

    private fun OutsideCalls.back(number: PhoneNumber) =
        call(number) { result, simUnknown -> answers += result to simUnknown }

    private suspend fun saveAda(sim: SimId) {
        data.contacts.put(Contact(PersonId("ada"), "Ada", listOf(PersonNumber(ada))))
        data.personPrefs.update(PersonId("ada")) { it.copy(sim = sim) }
    }

    @Test
    fun callsBackWithTheContactsSim() = runTest {
        saveAda(WORK)
        // As the call log may write it, without the country code.
        calls().back(PhoneNumber("4155550112"))
        runCurrent()
        assertEquals(listOf("4155550112" to WORK), phone.asked)
        assertEquals(listOf(PlaceResult.Placed(WORK) to false), answers)
    }

    @Test
    fun callsBackWithTheNumbersSimHoweverItWasWritten() = runTest {
        data.personPrefs.update(PersonId.ofNumber(ada)) { it.copy(sim = HOME) }
        calls().back(PhoneNumber("(415) 555-0112"))
        runCurrent()
        assertEquals(listOf("(415) 555-0112" to HOME), phone.asked)
    }

    @Test
    fun anEmergencyNumberIsPassedOnAtOnceWithNothingLookedUp() = runTest {
        data.personPrefs.update(PersonId.ofNumber(emergency)) { it.copy(sim = WORK) }
        calls().back(emergency)
        // Before anything else could run.
        assertEquals(listOf("5550199" to null), phone.asked)
        assertEquals(0, looked)
        assertEquals(listOf(PlaceResult.Placed(null) to false), answers)
    }

    @Test
    fun aSlowLookupLeavesTheChoiceToThePhoneAndSaysSo() = runTest {
        val stuck = object : ContactRepository by data.contacts {
            override suspend fun lookup(number: PhoneNumber): Person? = awaitCancellation()
        }
        calls(stuck).back(ada)
        advanceTimeBy(SIM_LOOKUP_MILLIS - 1)
        assertTrue(phone.asked.isEmpty())
        advanceTimeBy(2)
        runCurrent()
        assertEquals(listOf(ada.raw to null), phone.asked)
        assertEquals(listOf(PlaceResult.Placed(null) to true), answers)
    }

    @Test
    fun aFailedLookupStillCalls() = runTest {
        val broken = object : ContactRepository by data.contacts {
            override suspend fun lookup(number: PhoneNumber): Person? = error("unreadable")
        }
        calls(broken).back(ada)
        runCurrent()
        assertEquals(listOf(PlaceResult.Placed(null) to true), answers)
    }

    @Test
    fun aFailedCallCanBeTriedAgain() = runTest {
        saveAda(WORK)
        val calls = calls()
        phone.accepts = false
        calls.back(ada)
        runCurrent()
        assertEquals(PlaceResult.Failed(PlaceFailure.Refused), answers.single().first)
        assertFalse(callWentOut(answers.single().first))

        phone.accepts = true
        assertTrue(calls.back(ada))
        runCurrent()
        assertEquals(listOf(ada.raw to WORK), phone.asked)
        assertTrue(callWentOut(answers.last().first))
    }

    @Test
    fun withoutTheRoleNothingWentOut() = runTest {
        phone.blocked = PlaceBlocker.NotDefaultDialer
        calls().back(ada)
        runCurrent()
        assertEquals(PlaceResult.NotAllowed(PlaceBlocker.NotDefaultDialer), answers.single().first)
        assertFalse(callWentOut(answers.single().first))
        assertTrue(callWentOut(PlaceResult.HandedToSystemDialer))
    }

    @Test
    fun aSecondTapWhileLookingCallsOnce() = runTest {
        saveAda(WORK)
        val slow = object : ContactRepository by data.contacts {
            override suspend fun lookup(number: PhoneNumber): Person? {
                kotlinx.coroutines.delay(100)
                return data.contacts.lookup(number)
            }
        }
        val calls = calls(slow)
        assertTrue(calls.back(ada))
        assertFalse(calls.back(ada))
        advanceTimeBy(200)
        runCurrent()
        assertEquals(listOf(ada.raw to WORK), phone.asked)
    }
}
