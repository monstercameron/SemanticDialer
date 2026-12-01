package dev.smartdialer.phone

import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.TelecomManager
import dev.smartdialer.domain.telecom.ActionRefusal
import dev.smartdialer.domain.telecom.ActionResult
import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.domain.telecom.KeypadState
import dev.smartdialer.model.AudioRouteId
import dev.smartdialer.model.CallAudio
import dev.smartdialer.model.CallState
import dev.smartdialer.model.RttSession
import dev.smartdialer.model.Sim
import dev.smartdialer.model.SimId
import org.junit.Assert.assertEquals
import org.junit.Test

/** The seam between Android's calls and the call screens, with fake calls only. */
@Suppress("DEPRECATION")
class LiveCallBoardTest {
    private val log = mutableListOf<String>()

    private inner class FakeCall(var data: RawCall) : LiveHandle {
        override var keypad = KeypadState()
        override var rtt = RttSession()

        private fun did(what: String) {
            log += "${data.key} $what"
        }

        override fun raw() = data

        override fun requestRtt() = did("request text")

        override fun answerRttRequest(accept: Boolean) = did("answer text $accept")

        override fun stopRtt() = did("stop text")

        override fun typeRtt(text: String): Boolean {
            did("type $text")
            return true
        }

        override fun answer() = did("answer")

        override fun reject() = did("reject")

        override fun rejectWithMessage(message: String) = did("reject with $message")

        override fun disconnect() = did("disconnect")

        override fun hold() = did("hold")

        override fun unhold() = did("unhold")

        override fun conference(other: LiveHandle) = did("conference ${other.raw().key}")

        override fun mergeConference() = did("merge conference")

        override fun swapConference() = did("swap conference")

        override fun splitFromConference() = did("split")

        override fun sendTone(key: Char) {
            keypad = keypad.copy(sent = keypad.sent + key)
            did("tone $key")
        }

        override fun continuePostDial(proceed: Boolean) = did("post dial $proceed")

        override fun choose(sim: SimId, remember: Boolean): Boolean {
            did("choose ${sim.value} $remember")
            return true
        }
    }

    private val sound = object : LiveAudio {
        override fun mute(muted: Boolean): Boolean {
            log += "mute $muted"
            return true
        }

        override fun route(androidRoute: Int): Boolean {
            log += "route $androidRoute"
            return true
        }

        override fun silenceRinger() = true
    }

    private val board = LiveCallBoard(sound)

    private fun call(key: Int, state: Int, capabilities: Int = 0, with: List<Int> = emptyList()) = FakeCall(
        RawCall(
            key = key,
            state = state,
            number = "555010$key",
            presentation = TelecomManager.PRESENTATION_ALLOWED,
            capabilities = capabilities,
            conferenceable = with,
        ),
    )

    private val refusedState = ActionResult.Refused(ActionRefusal.WrongState)

    @Test
    fun aLateDeclineNeverEndsAnAnsweredCall() {
        board.publish(listOf(call(1, Call.STATE_ACTIVE)), CallAudio())
        assertEquals(refusedState, board.send(callId(1), CallAction.Reject))
        assertEquals(refusedState, board.send(callId(1), CallAction.Answer))
        assertEquals(emptyList<String>(), log)
    }

    @Test
    fun whatAWatchOrCarDoesToACallIsPublished() {
        val one = call(1, Call.STATE_RINGING)
        board.publish(listOf(one), CallAudio())
        one.data = one.data.copy(state = Call.STATE_ACTIVE)
        val car = callAudio(true, CallAudioState.ROUTE_BLUETOOTH, CallAudioState.ROUTE_BLUETOOTH)
        board.publish(listOf(one), car)
        assertEquals(CallState.Active, board.calls.value.single().state)
        assertEquals(car, board.audio.value)
        one.data = one.data.copy(state = Call.STATE_HOLDING)
        board.publish(listOf(one), car)
        assertEquals(CallState.Holding, board.calls.value.single().state)
        // Only followed: the app asked nothing of the call or of the audio itself.
        assertEquals(emptyList<String>(), log)
    }

    @Test
    fun swapTakesTheHeldCallOffHold() {
        board.publish(listOf(call(1, Call.STATE_ACTIVE), call(2, Call.STATE_HOLDING)), CallAudio())
        assertEquals(ActionResult.Requested, board.send(callId(1), CallAction.Swap))
        assertEquals(listOf("2 unhold"), log)
    }

    @Test
    fun aConferenceSwapsItsOwnSides() {
        val swaps = Call.Details.CAPABILITY_SWAP_CONFERENCE
        board.publish(listOf(call(1, Call.STATE_ACTIVE, swaps)), CallAudio())
        board.send(callId(1), CallAction.Swap)
        assertEquals(listOf("1 swap conference"), log)
    }

    @Test
    fun mergeJoinsTheNamedCallOrTheConferencesSides() {
        val merges = Call.Details.CAPABILITY_MERGE_CONFERENCE
        board.publish(
            listOf(call(1, Call.STATE_ACTIVE, merges, with = listOf(2)), call(2, Call.STATE_HOLDING)),
            CallAudio(),
        )
        board.send(callId(1), CallAction.Merge(callId(2)))
        board.send(callId(1), CallAction.Merge())
        assertEquals(listOf("1 conference 2", "1 merge conference"), log)
    }

    @Test
    fun keysArePublishedAsTheyAreSent() {
        board.publish(listOf(call(1, Call.STATE_ACTIVE)), CallAudio())
        board.send(callId(1), CallAction.Dtmf('5'))
        assertEquals("5", board.keypad.value.getValue(callId(1)).sent)
    }

    @Test
    fun aSimIsChosenOnlyFromThoseOffered() {
        val waiting = call(1, Call.STATE_SELECT_PHONE_ACCOUNT)
        waiting.data = waiting.data.copy(simChoices = listOf(SimId("a")))
        board.publish(listOf(waiting), CallAudio(), listOf(Sim(SimId("a"), name = "Work")))
        assertEquals(
            ActionResult.Refused(ActionRefusal.UnknownSim),
            board.send(callId(1), CallAction.ChooseSim(SimId("b"))),
        )
        board.send(callId(1), CallAction.ChooseSim(SimId("a")))
        // For this call only: nothing is remembered.
        assertEquals(listOf("1 choose a false"), log)
    }

    @Test
    fun textRequestsReachTheCallAndOnlyWhenTheyFit() {
        val one = call(1, Call.STATE_ACTIVE)
        board.publish(listOf(one), CallAudio())
        assertEquals(
            ActionResult.Refused(ActionRefusal.NotSupported),
            board.send(callId(1), CallAction.RequestRtt),
        )
        one.rtt = RttSession(canRequest = true)
        board.textChanged()
        assertEquals(ActionResult.Requested, board.send(callId(1), CallAction.RequestRtt))
        one.rtt = RttSession(request = 3)
        board.textChanged()
        board.send(callId(1), CallAction.AnswerRttRequest(false))
        one.rtt = RttSession(active = true, canStop = true)
        board.textChanged()
        board.send(callId(1), CallAction.TypeRtt("hi"))
        board.send(callId(1), CallAction.StopRtt)
        assertEquals(listOf("1 request text", "1 answer text false", "1 type hi", "1 stop text"), log)
    }

    @Test
    fun aChangeOfTextIsPublishedForTheCall() {
        val one = call(1, Call.STATE_ACTIVE)
        board.publish(listOf(one), CallAudio())
        one.rtt = RttSession(active = true)
        assertEquals(RttSession(), board.rtt.value.getValue(callId(1)))
        board.textChanged()
        assertEquals(one.rtt, board.rtt.value.getValue(callId(1)))
        board.publish(emptyList(), CallAudio())
        assertEquals(emptyMap<Any, Any>(), board.rtt.value)
    }

    @Test
    fun aRequestAboutAGoneCallIsRefused() {
        board.publish(emptyList(), CallAudio())
        assertEquals(ActionResult.Refused(ActionRefusal.NoSuchCall), board.send(callId(1), CallAction.End))
    }

    @Test
    fun onlyAReportedOutputCanBeChosen() {
        val audio = callAudio(false, CallAudioState.ROUTE_EARPIECE, CallAudioState.ROUTE_EARPIECE)
        board.publish(listOf(call(1, Call.STATE_ACTIVE)), audio)
        assertEquals(
            ActionResult.Refused(ActionRefusal.UnknownRoute),
            board.setRoute(AudioRouteId("live:Speaker")),
        )
        assertEquals(ActionResult.Requested, board.setRoute(audio.available.single().id))
        assertEquals(listOf("route ${CallAudioState.ROUTE_EARPIECE}"), log)
    }
}
