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
    fun anotherCallInProgressIsSaid() = runTest {
        ready.complete(Unit)
        ringing().update(listOf(facts("a", Call.STATE_ACTIVE), facts("b")))
        assertTrue(ringer.asked.single().otherCallInProgress)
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
