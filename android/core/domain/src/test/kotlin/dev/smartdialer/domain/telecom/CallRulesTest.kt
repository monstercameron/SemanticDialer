package dev.smartdialer.domain.telecom

import dev.smartdialer.model.AudioRoute
import dev.smartdialer.model.AudioRouteId
import dev.smartdialer.model.AudioRouteKind
import dev.smartdialer.model.CallAbility
import dev.smartdialer.model.CallAudio
import dev.smartdialer.model.CallDirection
import dev.smartdialer.model.CallEnd
import dev.smartdialer.model.CallEndReason
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.SimId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun call(
    id: String,
    state: CallState,
    abilities: Set<CallAbility> = emptySet(),
    parent: String? = null,
    party: Party = Party.Known(PhoneNumber("5550112")),
) = PhoneCall(
    CallId(id),
    party,
    state,
    CallDirection.Incoming,
    abilities = abilities,
    parent = parent?.let(::CallId),
)

private fun route(kind: AudioRouteKind) = AudioRoute(AudioRouteId(kind.name), kind)

class CallRulesTest {
    @Test
    fun theCallNeedingAttentionComesFirstAndMembersStayInTheirConference() {
        val held = call("held", CallState.Holding)
        val active = call("active", CallState.Active)
        val ringing = call("ringing", CallState.Ringing)
        val member = call("member", CallState.Ringing, parent = "active")
        assertEquals(ringing, frontCall(listOf(held, active, ringing)))
        assertEquals(active, frontCall(listOf(held, member, active)))
        assertNull(frontCall(emptyList()))
        // A member whose conference is unknown stands on its own.
        assertEquals(listOf(member), separateCalls(listOf(member)))
    }

    @Test
    fun eachActionFitsOnlyItsStates() {
        val allowed = mapOf(
            CallAction.Answer to setOf(CallState.Ringing),
            CallAction.Reject to setOf(CallState.Ringing),
            CallAction.End to
                setOf(CallState.ChoosingSim, CallState.Dialing, CallState.Active, CallState.Holding),
            CallAction.Hold to setOf(CallState.Active),
            CallAction.Resume to setOf(CallState.Holding),
            CallAction.Dtmf('5') to setOf(CallState.Dialing, CallState.Active),
        )
        for ((action, states) in allowed) {
            for (state in CallState.entries) {
                val calls = listOf(call("a", state, setOf(CallAbility.Hold)))
                val refusal = refusalFor(action, CallId("a"), calls)
                assertEquals("$action in $state", state in states, refusal == null)
            }
        }
    }

    @Test
    fun abilitiesAndInputAreChecked() {
        val id = CallId("a")
        val active = listOf(call("a", CallState.Active))
        assertEquals(ActionRefusal.NoSuchCall, refusalFor(CallAction.End, CallId("gone"), active))
        assertEquals(ActionRefusal.NotSupported, refusalFor(CallAction.Hold, id, active))
        assertEquals(ActionRefusal.NotSupported, refusalFor(CallAction.Merge(), id, active))
        assertEquals(ActionRefusal.InvalidInput, refusalFor(CallAction.Dtmf('a'), id, active))
        assertEquals(ActionRefusal.WrongState, refusalFor(CallAction.ContinuePostDial(true), id, active))

        val text = setOf(CallAbility.RespondWithText)
        val hidden = listOf(call("a", CallState.Ringing, text, party = Party.Hidden))
        assertEquals(ActionRefusal.NotSupported, refusalFor(CallAction.RejectWithMessage("Later"), id, hidden))
        val known = listOf(call("a", CallState.Ringing, text))
        assertEquals(ActionRefusal.InvalidInput, refusalFor(CallAction.RejectWithMessage(" "), id, known))
        assertNull(refusalFor(CallAction.RejectWithMessage("Later"), id, known))
    }

    @Test
    fun aSimMustBeOfferedOrAtLeastInThePhone() {
        val one = SimId("one")
        val two = SimId("two")
        val id = CallId("a")
        val offered = call("a", CallState.ChoosingSim).copy(simChoices = listOf(one))
        val choose = CallAction.ChooseSim(two)
        assertEquals(ActionRefusal.UnknownSim, refusalFor(choose, id, listOf(offered), setOf(one, two)))
        assertNull(refusalFor(choose, id, listOf(offered.copy(simChoices = emptyList())), setOf(one, two)))
    }

    @Test
    fun swapAndMergeFollowWhatIsThere() {
        val held = call("held", CallState.Holding)
        val active = call("active", CallState.Active).copy(mergeableWith = listOf(held.id))
        assertTrue(canSwap(active, listOf(active, held)))
        assertEquals(CallAction.Merge(held.id), mergeAction(active, listOf(active, held)))
        assertFalse(canSwap(active, listOf(active)))
        assertNull(mergeAction(active, listOf(active)))
        val conference = call("c", CallState.Active, setOf(CallAbility.Merge, CallAbility.SwapConference))
        assertTrue(canSwap(conference, listOf(conference)))
        assertEquals(CallAction.Merge(), mergeAction(conference, listOf(conference)))
        val dialing = call("d", CallState.Dialing)
        assertFalse(canSwap(dialing, listOf(dialing, held)))
    }

    @Test
    fun theSpeakerButtonGoesBackToWhereSoundWas() {
        val earpiece = route(AudioRouteKind.Earpiece)
        val speaker = route(AudioRouteKind.Speaker)
        val bluetooth = route(AudioRouteKind.Bluetooth)
        val all = listOf(earpiece, speaker, bluetooth)
        assertEquals(speaker.id, speakerToggleTarget(CallAudio(route = earpiece, available = all), null))
        val onSpeaker = CallAudio(route = speaker, available = all)
        assertEquals(bluetooth.id, speakerToggleTarget(onSpeaker, bluetooth.id))
        assertEquals(earpiece.id, speakerToggleTarget(onSpeaker, AudioRouteId("gone")))
        assertNull(speakerToggleTarget(CallAudio(route = speaker, available = listOf(speaker)), null))
    }

    @Test
    fun theScreenDarkensOnlyForACallAtTheEar() {
        val ear = CallAudio(route = route(AudioRouteKind.Earpiece))
        val active = call("a", CallState.Active)
        assertTrue(wantsScreenOffNearEar(listOf(active), ear))
        assertFalse(wantsScreenOffNearEar(listOf(active), CallAudio()))
        assertFalse(wantsScreenOffNearEar(listOf(call("r", CallState.Ringing)), ear))
        assertFalse(wantsScreenOffNearEar(listOf(active, call("s", CallState.ChoosingSim)), ear))
    }

    @Test
    fun onlyFailuresHaveAMessage() {
        assertEquals("No service", CallEnd(CallEndReason.Error, "No service").failureMessage)
        assertNull(CallEnd(CallEndReason.Remote, "Call ended").failureMessage)
        assertNull(CallEnd(CallEndReason.Busy, " ").failureMessage)
    }
}
