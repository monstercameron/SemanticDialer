package dev.smartdialer.ringing

import android.telecom.Call
import dev.smartdialer.feature.sound.ring.Ringer
import dev.smartdialer.feature.sound.ring.RingingCall
import dev.smartdialer.model.CallId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class NotedRinger : Ringer {
    val done = mutableListOf<String>()
    val asked = mutableListOf<RingingCall>()
    var broken = false

    override fun ring(call: RingingCall) {
        check(!broken) { "broken" }
        asked += call
        done += "ring ${call.id.value}"
    }

    override fun silence() {
        done += "silence"
    }

    override fun stop(call: CallId?) {
        done += "stop ${call?.value ?: "all"}"
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class CallRingingTest {
    private val ringer = NotedRinger()
    private val backup = NotedRinger()
    private val ready = CompletableDeferred<Unit>()

    private fun TestScope.ringing(make: () -> Ringer = { ringer }) = CallRinging(
        ringer = make,
        backup = { backup },
        ready = { ready.await() },
        scope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)),
        log = {},
    )

    private fun facts(id: String, state: Int = Call.STATE_RINGING, callback: Boolean? = false) =
        RingingFacts(CallId(id), state, emergencyCallback = { callback })

    private fun pending(id: String, decision: CompletableDeferred<Boolean?>) = RingingFacts(
        CallId(id),
        Call.STATE_RINGING,
        emergencyDecision = { decision.await() },
    )

    @Test
    fun aCallRingsOnceAndStopsWhenItStopsRinging() = runTest {
        ready.complete(Unit)
        val ringing = ringing()
        ringing.update(listOf(facts("a")))
        ringing.update(listOf(facts("a")))
        ringing.update(listOf(facts("a", Call.STATE_ACTIVE)))
        assertEquals(listOf("ring a", "stop a"), ringer.done)
    }

    @Test
    fun anotherRingingCallTakesItsTurn() = runTest {
        ready.complete(Unit)
        val ringing = ringing()
        ringing.update(listOf(facts("a"), facts("b")))
        ringing.update(listOf(facts("b")))
        assertEquals(listOf("ring a", "ring b", "stop a", "ring b"), ringer.done)
    }

    @Test
    fun aSilencedCallIsNotRungAgain() = runTest {
        ready.complete(Unit)
        val ringing = ringing()
        ringing.update(listOf(facts("a"), facts("b")))
        ringing.silence()
        ringing.update(listOf(facts("b")))
        assertEquals(listOf("ring a", "ring b", "silence", "stop a"), ringer.done)
    }

    @Test
    fun aRuleSilencesItsOwnCallAndTheOtherGoesOnRinging() = runTest {
        ready.complete(Unit)
        val ringing = ringing()
        // The first has the ringer; the second waits its turn.
        ringing.update(listOf(facts("hidden"), facts("ordinary")))
        ringer.done.clear()

        ringing.silence(CallId("hidden"))

        assertEquals(listOf("stop hidden", "ring ordinary"), ringer.done)
        ringing.update(listOf(facts("hidden"), facts("ordinary")))
        assertEquals(listOf("stop hidden", "ring ordinary"), ringer.done)
    }

    @Test
    fun silencingTheSecondCallLeavesTheFirstsRinging() = runTest {
        ready.complete(Unit)
        val ringing = ringing()
        ringing.update(listOf(facts("ordinary"), facts("hidden")))
        ringer.done.clear()

        ringing.silence(CallId("hidden"))

        // Never the ringer's own silence, which would end whatever sounds.
        assertTrue("silence" !in ringer.done)
        assertTrue("stop ordinary" !in ringer.done)
        // And the first ending does not bring the silenced one back.
        ringer.done.clear()
        ringing.update(listOf(facts("hidden")))
        assertEquals(listOf("stop ordinary"), ringer.done)
    }

    @Test
    fun aCallSilencedBeforeItIsKnownOrWhileLeftOutNeverRings() = runTest {
        ready.complete(Unit)
        val ringing = ringing()
        ringing.silence(CallId("a"))
        ringing.update(listOf(facts("a")))
        // Left out for a while, as when the assistant is deciding, and back again.
        ringing.update(emptyList())
        ringing.update(listOf(facts("a")))

        assertTrue(ringer.asked.isEmpty())
    }

    @Test
    fun aCallWaitsToHearWhetherItMayBeACallbackAndThenRingsAtOnce() = runTest {
        val decision = CompletableDeferred<Boolean?>()
        val ringing = ringing()
        ringing.update(listOf(pending("a", decision)))
        runCurrent()
        assertTrue(ringer.asked.isEmpty())

        decision.complete(true)
        runCurrent()

        // Without waiting for the saved choices.
        assertEquals(true, ringer.asked.single().emergencyCallback)
    }

    private class Marking(var callback: Boolean? = false)

    private fun marking(id: String, mark: Marking) =
        RingingFacts(CallId(id), Call.STATE_RINGING, emergencyCallback = { mark.callback })

    @Test
    fun aCallMarkedAfterItBeganToRingRingsAgainAsAPossibleCallback() = runTest {
        ready.complete(Unit)
        val ringing = ringing()
        val mark = Marking()
        ringing.update(listOf(marking("a", mark)))

        mark.callback = true
        ringing.update(listOf(marking("a", mark)))
        ringing.update(listOf(marking("a", mark)))

        assertEquals(listOf("ring a", "stop a", "ring a"), ringer.done)
        assertEquals(listOf(false, true), ringer.asked.map { it.emergencyCallback })
    }

    @Test
    fun aCallClearedAfterItsAccountAppearsUsesItsOrdinaryRingPlan() = runTest {
        ready.complete(Unit)
        val ringing = ringing()
        val mark = Marking(callback = true)
        ringing.update(listOf(marking("a", mark)))

        mark.callback = false
        ringing.update(listOf(marking("a", mark)))

        assertEquals(listOf("ring a", "stop a", "ring a"), ringer.done)
        assertEquals(listOf(true, false), ringer.asked.map { it.emergencyCallback })
    }

    @Test
    fun aRuleThatSilencedACallDoesNotKeepItQuietOnceItIsMarked() = runTest {
        ready.complete(Unit)
        val ringing = ringing()
        val mark = Marking()
        ringing.update(listOf(marking("a", mark)))
        ringing.silence(CallId("a"))
        ringer.done.clear()

        mark.callback = true
        ringing.update(listOf(marking("a", mark)))

        assertEquals(listOf("stop a", "ring a"), ringer.done)
    }

    @Test
    fun aCallTheUserSilencedStaysQuietWhenItIsMarked() = runTest {
        ready.complete(Unit)
        val ringing = ringing()
        val mark = Marking()
        ringing.update(listOf(marking("a", mark)))
        ringing.silence()
        ringer.done.clear()

        mark.callback = true
        ringing.update(listOf(marking("a", mark)))

        assertTrue("ring a" !in ringer.done)
    }

    @Test
    fun aCallRuledOutRingsAsAnyOther() = runTest {
        val decision = CompletableDeferred<Boolean?>()
        val ringing = ringing()
        ringing.update(listOf(pending("a", decision)))
        decision.complete(false)
        runCurrent()
        assertTrue(ringer.asked.isEmpty())

        ready.complete(Unit)
        runCurrent()

        assertEquals(false, ringer.asked.single().emergencyCallback)
    }

    @Test
    fun theSavedChoicesAreWaitedForAlongsideTheDecision() = runTest {
        val decision = CompletableDeferred<Boolean?>()
        val ringing = ringing()
        ringing.update(listOf(pending("a", decision)))
        // The choices never come; the decision takes most of their wait.
        advanceTimeBy(CHOICES_WAIT_MILLIS - 100)
        decision.complete(false)
        runCurrent()
        assertTrue(ringer.asked.isEmpty())

        advanceTimeBy(101)

        assertEquals(false, ringer.asked.single().emergencyCallback)
    }

    @Test
    fun aDecisionThatDoesNotComeCountsAsPossible() = runTest {
        val ringing = ringing()
        ringing.update(listOf(pending("a", CompletableDeferred())))
        advanceTimeBy(EMERGENCY_WAIT_MILLIS + 1)
        runCurrent()

        assertEquals(null, ringer.asked.single().emergencyCallback)
    }

    @Test
    fun anotherCallInProgressIsSaid() = runTest {
        ready.complete(Unit)
        ringing().update(listOf(facts("a", Call.STATE_ACTIVE), facts("b")))
        assertTrue(ringer.asked.single().otherCallInProgress)
    }

    @Test
    fun aCallThatWaitedBehindAnotherRingsAgainWhenItIsTheOnlyOne() = runTest {
        ready.complete(Unit)
        val calls = ringing()
        calls.update(listOf(facts("a", Call.STATE_ACTIVE), facts("b")))
        assertTrue(ringer.asked.last().otherCallInProgress)
        // The call in progress ends: the one that waited is told, so that it rings in full.
        calls.update(listOf(facts("b")))
        assertEquals(2, ringer.asked.size)
        assertFalse(ringer.asked.last().otherCallInProgress)
    }

    @Test
    fun aCallTheUserSilencedStaysQuietWhenTheOtherCallEnds() = runTest {
        ready.complete(Unit)
        val calls = ringing()
        calls.update(listOf(facts("a", Call.STATE_ACTIVE), facts("b")))
        calls.silence()
        calls.update(listOf(facts("b")))
        assertEquals(1, ringer.asked.size)
    }

    @Test
    fun anOrdinaryCallWaitsBrieflyForTheSavedChoices() = runTest {
        val ringing = ringing()
        ringing.update(listOf(facts("a")))
        runCurrent()
        assertTrue(ringer.done.isEmpty())
        advanceTimeBy(CHOICES_WAIT_MILLIS + 1)
        runCurrent()
        assertEquals(listOf("ring a"), ringer.done)
    }

    @Test
    fun aPossibleEmergencyCallbackWaitsForNothing() = runTest {
        val ringing = ringing()
        ringing.update(listOf(facts("a", callback = true)))
        assertEquals(true, ringer.asked.single().emergencyCallback)
        ringing.stopAll()
        ringer.asked.clear()
        ringing.update(listOf(RingingFacts(CallId("b"), Call.STATE_RINGING, emergencyCallback = { error("unread") })))
        assertEquals(null, ringer.asked.single().emergencyCallback)
    }

    @Test
    fun silencingOrAnsweringWhileWaitingKeepsItQuiet() = runTest {
        val ringing = ringing()
        ringing.update(listOf(facts("a")))
        ringing.silence()
        ringing.update(listOf(facts("a"), facts("b")))
        ringing.update(listOf(facts("a")))
        ready.complete(Unit)
        runCurrent()
        assertTrue(ringer.asked.isEmpty())
    }

    @Test
    fun aCallRingsWhenTheSavedChoicesFail() = runTest {
        ready.completeExceptionally(IllegalStateException("unread"))
        ringing().update(listOf(facts("a")))
        runCurrent()
        assertEquals(listOf("ring a"), ringer.done)
    }

    @Test
    fun theBackupRingsWhenTheRingerFails() = runTest {
        ready.complete(Unit)
        ringer.broken = true
        val ringing = ringing()
        ringing.update(listOf(facts("a")))
        ringing.update(emptyList())
        assertEquals(listOf("ring a", "stop a"), backup.done)
    }

    @Test
    fun theBackupRingsWhenTheRingerCannotBeMade() = runTest {
        ready.complete(Unit)
        val ringing = ringing { error("cannot") }
        ringing.update(listOf(facts("a")))
        ringing.silence()
        ringing.stopAll()
        assertEquals(listOf("ring a", "silence", "stop all"), backup.done)
    }

    @Test
    fun theBackupTriesWhenNothingAnnouncesACallUnlessItWasSilenced() = runTest {
        ready.complete(Unit)
        val ringing = ringing()
        ringing.update(listOf(facts("a")))
        ringing.alertFailed(CallId("a"))
        assertEquals(listOf("ring a"), backup.done)
        ringing.silence()
        ringing.alertFailed(CallId("a"))
        assertEquals(listOf("ring a", "silence"), backup.done)
    }
}
