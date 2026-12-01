package dev.smartdialer.phone

import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.CallerVerification
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.platform.telecom.KeyValueStore
import dev.smartdialer.platform.telecom.screening.EMERGENCY_LOOKUP_LIMIT
import dev.smartdialer.platform.telecom.screening.EMERGENCY_PAUSE
import dev.smartdialer.platform.telecom.screening.EmergencyDecisions
import dev.smartdialer.platform.telecom.screening.EmergencyGuard
import dev.smartdialer.platform.telecom.screening.EmergencyStanding
import dev.smartdialer.platform.telecom.screening.ScreenedCall
import dev.smartdialer.platform.telecom.screening.ScreenedDirection
import dev.smartdialer.testing.platform.TestTimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

/** Not a real emergency number: the fake phone says it is one. Every number here is invented. */
private val EMERGENCY_NUMBER = PhoneNumber("5550199")
private val CALLER = PhoneNumber("5550134")

private class SavedValues : KeyValueStore {
    val values = mutableMapOf<String, String>()

    override fun read(key: String): String? = values[key]

    override fun write(key: String, value: String) {
        values[key] = value
    }
}

/** One run of the app: its own memory, and the saved values and the phone's clock that outlive it. */
@OptIn(ExperimentalCoroutinesApi::class)
private class AppProcess(private val test: TestScope, val time: TestTimeSource, val saved: SavedValues) {
    var history: suspend (Instant) -> List<CallEntry> = { emptyList() }
    val guard = EmergencyGuard(saved, { it == EMERGENCY_NUMBER }, time)
    val decisions = EmergencyDecisions(
        guard,
        { history(it) },
        time,
        CoroutineScope(test.backgroundScope.coroutineContext + SupervisorJob()),
        historyCoversEmergencyCalls = { true },
    )

    /**
     * A call that Android hands over, as the calls layer takes it: asked about once, and then read
     * by everything that shows or rings the call, before its checks are done.
     */
    fun arrives(call: ScreenedCall = incoming()): StickyEmergency {
        val sticky = StickyEmergency()
        sticky.take(call.number?.raw, decisions.of(call))
        sticky.standing
        return sticky
    }

    /** Android's description of another call, a moment later than the one before. */
    fun incoming(marked: Boolean = false): ScreenedCall {
        time.advanceBy(Duration.ofMillis(1))
        return ScreenedCall(
            number = CALLER,
            hidden = false,
            direction = ScreenedDirection.Incoming,
            verification = CallerVerification.NotChecked,
            createdAt = time.now(),
            emergencyCallbackMode = marked,
        )
    }

    fun dialedAnEmergencyNumber(ago: Duration) = CallEntry(
        id = CallId("log:1"),
        party = Party.Known(EMERGENCY_NUMBER),
        kind = CallKind.Outgoing,
        startedAt = time.now() - ago,
    )

    fun dialedAnOrdinaryNumber(ago: Duration) = CallEntry(
        id = CallId("log:2"),
        party = Party.Known(PhoneNumber("5550150")),
        kind = CallKind.Outgoing,
        startedAt = time.now() - ago,
    )

    fun settle() = test.testScheduler.runCurrent()
}

/**
 * What the app decides about calls over the whole of their life: that an ordinary call is ordinary,
 * that a call that may be an emergency callback is never taken for ordinary, and when each stops
 * being so.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EmergencyLifecycleTest {
    private fun TestScope.start(
        saved: SavedValues = SavedValues(),
        time: TestTimeSource = TestTimeSource(testScheduler),
    ) = AppProcess(this, time, saved)

    @Test
    fun anOrdinaryCallWithAReadableHistoryIsOrdinary() = runTest {
        val app = start()
        app.history = { listOf(app.dialedAnOrdinaryNumber(Duration.ofMinutes(5))) }

        val call = app.arrives()
        // While the checks run it is not yet known.
        assertEquals(EmergencyStanding.Undecided, call.standing)
        app.settle()

        assertEquals(EmergencyStanding.RuledOut, call.standing)
        assertTrue(app.saved.values.isEmpty())
    }

    @Test
    fun aCallThatWasOrdinaryStaysSoThroughoutItsLife() = runTest {
        val app = start()
        val call = app.arrives()
        app.settle()

        // Its state changes, its details change: the same call is asked about again each time.
        repeat(5) {
            call.take(CALLER.raw, null)
            assertEquals(EmergencyStanding.RuledOut, call.standing)
        }
    }

    @Test
    fun aCallRightAfterAnEmergencyCallIsPossible() = runTest {
        val app = start()
        app.history = { listOf(app.dialedAnEmergencyNumber(Duration.ofMinutes(45))) }

        val call = app.arrives()
        app.settle()

        assertEquals(EmergencyStanding.Possible, call.standing)
    }

    @Test
    fun anEmergencyCallLongAgoDoesNotCount() = runTest {
        val app = start()
        app.history = { listOf(app.dialedAnEmergencyNumber(EMERGENCY_PAUSE + Duration.ofMinutes(1))) }

        val call = app.arrives()
        app.settle()

        assertEquals(EmergencyStanding.RuledOut, call.standing)
    }

    @Test
    fun theHistoryThatCannotBeReadMakesOnlyThatCallPossibleAndNothingIsRemembered() = runTest {
        val app = start()
        app.history = { throw SecurityException("no access") }

        val unsure = app.arrives()
        app.settle()
        assertEquals(EmergencyStanding.Possible, unsure.standing)
        // Not being able to tell is not written down as an emergency.
        assertTrue(app.saved.values.isEmpty())

        app.history = { emptyList() }
        val next = app.arrives()
        app.settle()

        assertEquals(EmergencyStanding.RuledOut, next.standing)
        // The unsure call stays what it was.
        assertEquals(EmergencyStanding.Possible, unsure.standing)
    }

    @Test
    fun aHistoryThatNeverAnswersProtectsTheCallOnceTheTimeIsUp() = runTest {
        val app = start()
        app.history = { awaitCancellation() }

        val call = app.arrives()
        app.settle()
        assertEquals(EmergencyStanding.Undecided, call.standing)

        advanceTimeBy(EMERGENCY_LOOKUP_LIMIT.toMillis() + 1)
        app.settle()

        assertEquals(EmergencyStanding.Possible, call.standing)
    }

    @Test
    fun anEmergencyCallMadeFromThisAppProtectsCallsUntilThePauseEnds() = runTest {
        val app = start()
        app.guard.noteDialed(EMERGENCY_NUMBER)

        app.time.advanceBy(EMERGENCY_PAUSE - Duration.ofSeconds(1))
        val inside = app.arrives()
        app.settle()
        assertEquals(EmergencyStanding.Possible, inside.standing)

        app.time.advanceBy(Duration.ofSeconds(2))
        val after = app.arrives()
        app.settle()
        assertEquals(EmergencyStanding.RuledOut, after.standing)
        // The call that came inside the pause is still one that may be a callback.
        assertEquals(EmergencyStanding.Possible, inside.standing)
    }

    @Test
    fun theRecordSurvivesARestartAndExpiresWithTheRestOfThePause() = runTest {
        val saved = SavedValues()
        val before = start(saved)
        before.guard.noteDialed(EMERGENCY_NUMBER)

        // A new process: nothing in memory, and the history cannot be read either.
        val restarted = start(saved, before.time)
        restarted.history = { throw SecurityException("no access") }
        restarted.time.advanceBy(Duration.ofMinutes(90))
        val inside = restarted.arrives()
        restarted.settle()
        assertEquals(EmergencyStanding.Possible, inside.standing)

        // Readable again, and the pause is over.
        restarted.history = { emptyList() }
        restarted.time.advanceBy(Duration.ofMinutes(31))
        val after = restarted.arrives()
        restarted.settle()
        assertEquals(EmergencyStanding.RuledOut, after.standing)
    }

    @Test
    fun aRestartWithNothingSavedAndAReadableHistoryIsOrdinary() = runTest {
        val saved = SavedValues()
        val first = start(saved)
        first.arrives()
        first.settle()

        val restarted = start(saved, first.time)
        val call = restarted.arrives()
        restarted.settle()

        assertEquals(EmergencyStanding.RuledOut, call.standing)
    }

    @Test
    fun anEmergencyCallInTheHistoryIsRememberedForTheCallsAfterItWhateverHappensToTheHistory() = runTest {
        val app = start()
        app.history = { listOf(app.dialedAnEmergencyNumber(Duration.ofMinutes(10))) }
        app.arrives()
        app.settle()

        app.history = { throw SecurityException("gone") }
        app.time.advanceBy(Duration.ofMinutes(20))
        val later = app.arrives()
        app.settle()

        assertEquals(EmergencyStanding.Possible, later.standing)
    }

    @Test
    fun aMarkFromAndroidIsAlwaysPossibleAndStartsAPause() = runTest {
        val app = start()
        val marked = app.arrives(app.incoming(marked = true))
        // At once, before any check has run.
        assertEquals(EmergencyStanding.Possible, marked.standing)
        app.settle()
        assertEquals(EmergencyStanding.Possible, marked.standing)

        app.time.advanceBy(Duration.ofMinutes(30))
        val next = app.arrives()
        app.settle()
        assertEquals(EmergencyStanding.Possible, next.standing)

        app.time.advanceBy(EMERGENCY_PAUSE)
        val later = app.arrives()
        app.settle()
        assertEquals(EmergencyStanding.RuledOut, later.standing)
    }

    @Test
    fun aMarkThatComesWhileTheCallRingsMakesItPossible() = runTest {
        val app = start()
        val ringing = app.incoming()
        val call = app.arrives(ringing)
        app.settle()
        assertEquals(EmergencyStanding.RuledOut, call.standing)

        // Android describes the same call again, now marked.
        call.take(CALLER.raw, app.decisions.of(ringing.copy(emergencyCallbackMode = true)))

        assertEquals(EmergencyStanding.Possible, call.standing)
    }
}
