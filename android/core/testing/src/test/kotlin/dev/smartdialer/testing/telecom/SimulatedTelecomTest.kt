package dev.smartdialer.testing.telecom

import dev.smartdialer.domain.telecom.ActionRefusal
import dev.smartdialer.domain.telecom.ActionResult
import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.domain.telecom.EmergencyNumbers
import dev.smartdialer.domain.telecom.KeypadState
import dev.smartdialer.domain.telecom.PlaceBlocker
import dev.smartdialer.domain.telecom.PlaceFailure
import dev.smartdialer.domain.telecom.PlaceResult
import dev.smartdialer.domain.telecom.TelecomEvent
import dev.smartdialer.domain.telecom.VoicemailResult
import dev.smartdialer.domain.telecom.canSwap
import dev.smartdialer.domain.telecom.mergeAction
import dev.smartdialer.model.AudioRoute
import dev.smartdialer.model.AudioRouteId
import dev.smartdialer.model.AudioRouteKind
import dev.smartdialer.model.CallEndReason
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.PhoneNumber
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

private val FIRST = PhoneNumber("555-0111")
private val SECOND = PhoneNumber("555-0112")
private val URGENT = PhoneNumber("555-0199")
private val ONE = SIMULATED_SIMS[0].id
private val TWO = SIMULATED_SIMS[1].id

@OptIn(ExperimentalCoroutinesApi::class)
class SimulatedTelecomTest {
    private var time = Instant.parse("2026-01-01T12:00:00Z")
    private val phone = SimulatedTelecom({ time }, emergency = EmergencyNumbers { it == URGENT })

    private fun call(id: CallId): PhoneCall = phone.calls.value.first { it.id == id }

    private fun accept(id: CallId, action: CallAction) =
        assertEquals("$action", ActionResult.Requested, phone.send(id, action))

    private fun answered(number: PhoneNumber): CallId =
        phone.ring(Party.Known(number)).also { accept(it, CallAction.Answer) }

    private fun newest(): PhoneCall = phone.calls.value.last()

    @Test
    fun anIncomingCallRingsConnectsHoldsAndEnds() = runTest {
        val events = mutableListOf<TelecomEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler), CoroutineStart.UNDISPATCHED) {
            phone.events.toList(events)
        }
        val id = phone.ring(Party.Known(FIRST))
        assertEquals(CallState.Ringing, call(id).state)
        assertNull(call(id).connectedAt)
        assertEquals(AudioRouteKind.Earpiece, phone.audio.value.route?.kind)
        assertEquals(ActionResult.Requested, phone.silenceRinger())

        time = time.plusSeconds(5)
        accept(id, CallAction.Answer)
        assertEquals(time, call(id).connectedAt)
        assertEquals(
            ActionResult.Refused(ActionRefusal.WrongState),
            phone.send(id, CallAction.Reject),
        )
        accept(id, CallAction.Hold)
        assertEquals(CallState.Holding, call(id).state)
        accept(id, CallAction.Resume)
        phone.setMuted(true)
        accept(id, CallAction.End)

        assertEquals(emptyList<PhoneCall>(), phone.calls.value)
        assertEquals(false, phone.audio.value.muted)
        assertNull(phone.audio.value.route)
        val ended = events.single() as TelecomEvent.CallEnded
        assertEquals(CallState.Disconnected, ended.call.state)
        assertEquals(CallEndReason.Local, ended.call.end?.reason)
        assertEquals(ActionResult.Refused(ActionRefusal.NoSuchCall), phone.send(id, CallAction.End))
    }

    @Test
    fun anUnansweredCallIsMissedAndADeclinedOneCanSendAText() = runTest {
        val events = mutableListOf<TelecomEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler), CoroutineStart.UNDISPATCHED) {
            phone.events.toList(events)
        }
        phone.remoteEnd(phone.ring(Party.Known(FIRST)))
        accept(phone.ring(Party.Known(SECOND)), CallAction.RejectWithMessage("Later"))
        assertEquals(
            listOf(CallEndReason.Missed, CallEndReason.Rejected),
            events.map { (it as TelecomEvent.CallEnded).call.end?.reason },
        )
        assertEquals(listOf(SentText(Party.Known(SECOND), "Later")), phone.sentTexts)
    }

    @Test
    fun aWaitingCallHoldsTheFirstAndTheyCanBeSwapped() {
        val first = answered(FIRST)
        val second = answered(SECOND)
        assertEquals(CallState.Holding, call(first).state)
        assertTrue(canSwap(call(second), phone.calls.value))
        accept(second, CallAction.Swap)
        assertEquals(CallState.Active, call(first).state)
        assertEquals(CallState.Holding, call(second).state)
        // Ending one keeps the other.
        accept(first, CallAction.End)
        assertEquals(CallState.Holding, call(second).state)
        accept(second, CallAction.Resume)
    }

    @Test
    fun withoutHoldAnsweringEndsTheFirstCall() {
        phone.canHold = false
        val first = answered(FIRST)
        val second = answered(SECOND)
        assertEquals(listOf(second), phone.calls.value.map { it.id })
        assertEquals(ActionResult.Refused(ActionRefusal.NotSupported), phone.send(second, CallAction.Hold))
        assertTrue(phone.calls.value.none { it.id == first })
    }

    @Test
    fun callsMergeIntoAConferenceThatCanBeSplitAndEnded() {
        val first = answered(FIRST)
        val second = answered(SECOND)
        accept(second, mergeAction(call(second), phone.calls.value)!!)
        val conference = phone.calls.value.single { it.isConference }
        assertEquals(setOf(first, second), conference.children.toSet())
        assertEquals(conference.id, call(first).parent)

        // A third person joins it.
        val third = answered(PhoneNumber("555-0113"))
        assertEquals(CallState.Holding, call(conference.id).state)
        accept(third, CallAction.Merge(conference.id))
        assertEquals(3, call(conference.id).children.size)

        accept(first, CallAction.SeparateFromConference)
        assertNull(call(first).parent)
        assertEquals(CallState.Active, call(first).state)
        assertEquals(CallState.Holding, call(second).state)

        // With one member left there is no conference.
        accept(third, CallAction.End)
        assertTrue(phone.calls.value.none { it.isConference })
        assertNull(call(second).parent)

        accept(first, CallAction.Merge(second))
        accept(phone.calls.value.single { it.isConference }.id, CallAction.End)
        assertEquals(emptyList<PhoneCall>(), phone.calls.value)
    }

    @Test
    fun anOutgoingCallAsksForASimThenDialsAndConnects() = runTest {
        assertEquals(PlaceResult.Placed(null), phone.place(FIRST))
        val id = newest().id
        assertEquals(CallState.ChoosingSim, newest().state)
        assertEquals(listOf(ONE, TWO), newest().simChoices)
        accept(id, CallAction.ChooseSim(TWO, remember = true))
        assertEquals(CallState.Dialing, call(id).state)
        assertEquals(TWO, call(id).sim)
        assertTrue(phone.connect(id))
        assertEquals(CallState.Active, call(id).state)

        // The default is used next time, and the call in progress is held.
        phone.place(SECOND)
        assertEquals(TWO, newest().sim)
        assertEquals(CallState.Dialing, newest().state)
        assertEquals(CallState.Holding, call(id).state)
        // One call at a time can be on its way.
        assertEquals(PlaceResult.Failed(PlaceFailure.Refused), phone.place(FIRST))
    }

    @Test
    fun anEmergencyNumberAlwaysGoesThrough() = runTest {
        phone.ring(Party.Known(FIRST))
        assertEquals(PlaceResult.Placed(null), phone.place(URGENT, TWO))
        assertEquals(DialRequest(URGENT, null), phone.dialRequests.single())
        assertEquals(CallState.Dialing, phone.calls.value.single().state)

        phone.blocker = PlaceBlocker.NoPhonePermission
        assertEquals(PlaceResult.HandedToSystemDialer, phone.place(URGENT))
        assertEquals(PlaceResult.NotAllowed(PlaceBlocker.NoPhonePermission), phone.place(FIRST))
        assertEquals(listOf(URGENT), phone.systemDialerNumbers)
    }

    @Test
    fun keysAreSentAndPausedOnesWaitForTheUser() {
        val id = answered(FIRST)
        accept(id, CallAction.Dtmf('1'))
        phone.pausePostDial(id, "23#")
        assertEquals(KeypadState("1", "23#"), phone.keypad.value[id])
        accept(id, CallAction.ContinuePostDial(true))
        assertEquals(KeypadState("123#"), phone.keypad.value[id])
        accept(id, CallAction.End)
        assertNull(phone.keypad.value[id])
    }

    @Test
    fun soundFollowsTheAvailableOutputs() {
        val headset = AudioRoute(AudioRouteId("headset"), AudioRouteKind.Bluetooth, "Buds")
        assertEquals(ActionResult.Refused(ActionRefusal.NoSuchCall), phone.setRoute(headset.id))
        answered(FIRST)
        assertEquals(ActionResult.Refused(ActionRefusal.UnknownRoute), phone.setRoute(headset.id))
        phone.addRoute(headset)
        assertEquals(headset, phone.audio.value.route)
        phone.removeRoute(headset.id)
        assertEquals(AudioRouteKind.Earpiece, phone.audio.value.route?.kind)
        assertEquals(SIMULATED_ROUTES, phone.audio.value.available)
    }

    @Test
    fun voicemailIsCalledOrSetUp() = runTest {
        assertEquals(VoicemailResult.Calling, phone.callVoicemail(ONE))
        phone.voicemailNumber = null
        assertEquals(VoicemailResult.NotSetUp(true), phone.callVoicemail())
        phone.blocker = PlaceBlocker.NotDefaultDialer
        assertEquals(VoicemailResult.NotAllowed(PlaceBlocker.NotDefaultDialer), phone.callVoicemail())
    }
}
