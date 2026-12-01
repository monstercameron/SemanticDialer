package dev.smartdialer.feature.calls

import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.domain.telecom.KeypadState
import dev.smartdialer.feature.calls.recording.RecordingUi
import dev.smartdialer.feature.calls.state.CallInputs
import dev.smartdialer.feature.calls.state.CallTitle
import dev.smartdialer.feature.calls.state.KnownCaller
import dev.smartdialer.feature.calls.state.RegionHint
import dev.smartdialer.feature.calls.state.audioView
import dev.smartdialer.feature.calls.state.avatarName
import dev.smartdialer.feature.calls.state.callsView
import dev.smartdialer.feature.calls.state.regionGuess
import dev.smartdialer.feature.calls.state.titleOf
import dev.smartdialer.feature.calls.ui.CallScreen
import dev.smartdialer.feature.calls.ui.screenFor
import dev.smartdialer.model.CallAbility
import dev.smartdialer.model.CallAudio
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RegionCode
import dev.smartdialer.model.Sim
import dev.smartdialer.model.SimId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallMappingTest {
    private fun view(vararg calls: PhoneCall) = callsView(CallInputs(calls.toList()))

    @Test
    fun aTextIsOfferedOnlyWhereTheRingingCallCanTakeOne() {
        val texting = setOf(CallAbility.RespondWithText)
        assertTrue(view(call("a", CallState.Ringing, abilities = texting)).controls.canReply)
        // No ability, no number to text, or no longer ringing.
        assertFalse(view(call("a", CallState.Ringing)).controls.canReply)
        assertFalse(view(call("a", CallState.Ringing, number = null, abilities = texting)).controls.canReply)
        assertFalse(view(call("a", CallState.Active, abilities = texting)).controls.canReply)
    }

    @Test
    fun noCallShowsNothing() {
        assertNull(view().front)
        assertEquals(CallScreen.None, screenFor(view(), keypad = false))
    }

    @Test
    fun aRingingCallComesFirstAndTakesTheScreenFromTheKeypad() {
        val shown = view(call("a"), call("b", CallState.Ringing, "5550155"))
        assertEquals(CallId("b"), shown.front?.id)
        assertEquals(listOf(CallId("a")), shown.others.map { it.id })
        assertEquals(CallScreen.Incoming, screenFor(shown, keypad = true))
    }

    @Test
    fun theScreenFollowsTheCalls() {
        val one = view(call("a"))
        assertEquals(CallScreen.InCall, screenFor(one, keypad = false))
        assertEquals(CallScreen.Keypad, screenFor(one, keypad = true))
        val two = view(call("a"), call("b", CallState.Holding))
        assertEquals(CallScreen.SeveralCalls, screenFor(two, keypad = false))
        assertEquals(CallScreen.SimChoice, screenFor(view(call("a", CallState.ChoosingSim)), keypad = true))
    }

    @Test
    fun onlyTheMarkedCallsAreLikelySpam() {
        val calls = listOf(call("a"), call("b", CallState.Holding, "5550155"), call("c", CallState.Holding, null))
        val shown = callsView(CallInputs(calls, spam = setOf(CallId("b"), CallId("c"))))
        assertFalse(shown.front!!.spam)
        assertEquals(mapOf(CallId("b") to true, CallId("c") to true), shown.others.associate { it.id to it.spam })
        assertFalse(view(call("a")).front!!.spam)
    }

    @Test
    fun aContactAndAConferenceAreNeverLikelySpam() {
        val number = PhoneNumber("5550134")
        fun marked(isContact: Boolean) = callsView(
            CallInputs(
                listOf(call("a")),
                names = mapOf(number to KnownCaller(PersonId("p"), "Likely spam", isContact)),
                spam = setOf(CallId("a")),
            ),
        ).front!!.spam
        assertFalse(marked(isContact = true))
        assertTrue(marked(isContact = false))

        val conference = call("c", number = null).copy(isConference = true)
        assertFalse(callsView(CallInputs(listOf(conference), spam = setOf(CallId("c")))).front!!.spam)
    }

    @Test
    fun holdIsOfferedOnlyWhereItWorks() {
        assertTrue(view(call("a")).controls.holdEnabled)
        assertFalse(view(call("a", abilities = emptySet())).controls.holdEnabled)
        assertFalse(view(call("a", CallState.Dialing)).controls.holdEnabled)
        assertTrue(view(call("a", CallState.Holding, abilities = emptySet())).controls.holdEnabled)
    }

    @Test
    fun swapAndMergeNeedAnotherCall() {
        val front = call("a").copy(mergeableWith = listOf(CallId("b")))
        val two = view(front, call("b", CallState.Holding))
        assertTrue(two.controls.canSwap)
        assertEquals(CallAction.Merge(CallId("b")), two.controls.merge)
        val dialing = view(call("a", CallState.Dialing), call("b", CallState.Holding))
        assertFalse(dialing.controls.canSwap)
        assertNull(dialing.controls.merge)
    }

    @Test
    fun aConferenceListsItsMembersAndHasNoPicture() {
        val members = listOf(
            call("a").copy(parent = CallId("c"), abilities = setOf(CallAbility.SeparateFromConference)),
            call("b", number = "5550155").copy(parent = CallId("c")),
        )
        val conference = call("c", number = null)
            .copy(isConference = true, children = listOf(CallId("a"), CallId("b")))
        val shown = view(conference, members[0], members[1])
        assertEquals(CallTitle.Conference, shown.front?.title)
        assertEquals("", shown.front?.title?.avatarName)
        assertTrue(shown.others.isEmpty())
        assertEquals(listOf(true, false), shown.members.map { it.canSeparate })
        assertEquals(RegionHint.None, shown.region)
    }

    @Test
    fun theTitleIsTheNameTheNumberOrNothing() {
        val number = PhoneNumber("5550134")
        assertEquals(CallTitle.Number(number), titleOf(call("a")))
        assertEquals(CallTitle.Hidden, titleOf(call("a", number = null)))
        assertEquals("", titleOf(call("a")).avatarName)
        val names = mapOf(number to KnownCaller(PersonId("p"), "Ada", true))
        assertEquals(CallTitle.Named("Ada", number), titleOf(call("a"), names))
    }

    @Test
    fun speakerIsOfferedOnlyWhereItLeadsSomewhere() {
        val both = listOf(EARPIECE, SPEAKER)
        assertEquals(SPEAKER.id, audioView(CallAudio(route = EARPIECE, available = both), null).speakerTarget)
        assertEquals(EARPIECE.id, audioView(CallAudio(route = SPEAKER, available = both), null).speakerTarget)
        val only = audioView(CallAudio(route = SPEAKER, available = listOf(SPEAKER)), null)
        assertNull(only.speakerTarget)
        assertTrue(only.speakerOn)
        assertNull(audioView(CallAudio(), null).speakerTarget)
    }

    @Test
    fun theSimIsNamedAndChoicesKeepTheirOrder() {
        val sims = listOf(Sim(SimId("a"), name = "Personal"), Sim(SimId("b")))
        val waiting = call("a", CallState.ChoosingSim)
            .copy(sim = SimId("a"), simChoices = listOf(SimId("b"), SimId("a")))
        val shown = callsView(CallInputs(listOf(waiting), sims = sims))
        assertEquals("Personal", shown.front?.simName)
        assertEquals(listOf(null, "Personal"), shown.sims.map { it.name })
    }

    @Test
    fun keysAndWaitingKeysBelongToTheFrontCall() {
        val keys = mapOf(CallId("a") to KeypadState("12", "34"))
        val shown = callsView(CallInputs(listOf(call("a")), keypad = keys))
        assertEquals("12", shown.typed)
        assertEquals("34", shown.waitingToSend)
    }

    @Test
    fun aCallWithoutARecorderCannotBeRecorded() {
        assertEquals(RecordingUi.Unavailable, view(call("a")).recording)
    }

    @Test
    fun regionIsGuessedOnlyForNorthAmericanNumbers() {
        val california = RegionHint.Guess(RegionCode("US-CA"))
        assertEquals(california, regionGuess(PhoneNumber("4155550112")))
        assertEquals(california, regionGuess(PhoneNumber("+14155550112")))
        assertEquals(california, regionGuess(PhoneNumber("1 (415) 555-0112")))
        // Another country's code, a short number, an unlisted area code and an address.
        val none = listOf("+3035550112", "+4155550112", "5550134", "9995550112", "4155550112@example.test")
        none.forEach { assertEquals(it, RegionHint.None, regionGuess(PhoneNumber(it))) }
        assertEquals(RegionHint.None, regionGuess(null))
    }
}
