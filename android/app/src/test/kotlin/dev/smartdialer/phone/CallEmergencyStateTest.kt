package dev.smartdialer.phone

import android.telecom.Call
import android.telecom.TelecomManager
import dev.smartdialer.platform.telecom.screening.CallEmergency
import dev.smartdialer.platform.telecom.screening.EmergencyFinding
import dev.smartdialer.platform.telecom.screening.EmergencyStanding
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** How a call's one decision about emergency callbacks reaches the screens and everything after. */
class CallEmergencyStateTest {
    private fun shown(standing: EmergencyStanding, properties: Int = 0) = phoneCall(
        RawCall(
            key = 1,
            state = Call.STATE_RINGING,
            number = "5550134",
            presentation = TelecomManager.PRESENTATION_ALLOWED,
            properties = properties,
            emergency = standing,
        ),
    )

    @Test
    fun aCallbackKnownOnlyFromTheDecisionIsShownAsOne() {
        // Android marks nothing; the history, say, showed an emergency call.
        val call = shown(EmergencyStanding.Possible)
        assertTrue(call.emergencyCallback)
        assertFalse(call.emergencyUndecided)
    }

    @Test
    fun whileUndecidedACallSaysSoWithoutCountingAgainstOtherCalls() {
        val call = shown(EmergencyStanding.Undecided)
        assertTrue(call.emergencyUndecided)
        // Not yet a callback: a second call arriving must not interrupt the one under way.
        assertFalse(call.emergencyCallback)
        val ruledOut = shown(EmergencyStanding.RuledOut)
        assertFalse(ruledOut.emergencyCallback)
        assertFalse(ruledOut.emergencyUndecided)
    }

    @Test
    fun androidsMarksDecideAtOnce() {
        for (mark in listOf(
            Call.Details.PROPERTY_EMERGENCY_CALLBACK_MODE,
            Call.Details.PROPERTY_NETWORK_IDENTIFIED_EMERGENCY_CALL,
        )) {
            val call = shown(EmergencyStanding.Undecided, mark)
            assertTrue(call.emergencyCallback)
            assertFalse(call.emergencyUndecided)
        }
    }

    private fun ruledOut() = CallEmergency().apply { settle(EmergencyFinding.RuledOut) }

    @Test
    fun oncePossibleACallStaysPossible() {
        val kept = StickyEmergency()
        val first = CallEmergency()
        kept.take("5550134", first)
        assertEquals(EmergencyStanding.Undecided, kept.standing)
        first.settle(EmergencyFinding.Callback)
        assertEquals(EmergencyStanding.Possible, kept.standing)

        // Asked anew for another number, and that one is ordinary.
        kept.take("5550135", ruledOut())

        assertEquals(EmergencyStanding.Possible, kept.standing)
    }

    @Test
    fun aPossibleDecisionIsKeptEvenWhenItIsReplacedBeforeAnyoneLooked() {
        val kept = StickyEmergency()
        val first = CallEmergency().apply { settle(EmergencyFinding.Number) }
        kept.take(null, first)

        // Nothing read the standing in between; replacing the decision must still remember it.
        kept.take("5550135", ruledOut())

        assertEquals(EmergencyStanding.Possible, kept.standing)
    }

    @Test
    fun withNoDecisionToBeHadACallCounts() {
        val kept = StickyEmergency()
        assertEquals(null, kept.take("5550134", null))
        assertEquals(EmergencyStanding.Possible, kept.standing)
        // And it stays so, though a decision comes later.
        kept.take("5550134", ruledOut())
        assertEquals(EmergencyStanding.Possible, kept.standing)
    }

    @Test
    fun aCallNotAskedAboutYetCountsButIsNotMarkedForLife() {
        // The bug: every call was read once before its first decision was stored, and that read made
        // it a possible callback for as long as it lasted.
        val kept = StickyEmergency()
        assertEquals(EmergencyStanding.Possible, kept.standing)

        kept.take("5550134", ruledOut())

        assertEquals(EmergencyStanding.RuledOut, kept.standing)
    }

    @Test
    fun theFirstDecisionOfACallWhoseChecksAreStillRunningIsUndecidedThenRuledOut() {
        val kept = StickyEmergency()
        val decision = CallEmergency()
        assertEquals(decision, kept.take("5550134", decision))
        // Read as everything that shows the call does, before the checks are done.
        assertEquals(EmergencyStanding.Undecided, kept.standing)

        decision.settle(EmergencyFinding.RuledOut)

        assertEquals(EmergencyStanding.RuledOut, kept.standing)
    }

    @Test
    fun theSameNumberKeepsItsDecisionAndANewOneIsWaitedFor() {
        val kept = StickyEmergency()
        val first = ruledOut()
        assertEquals(first, kept.take("5550134", first))
        assertEquals(null, kept.take("5550134", ruledOut()))
        val second = CallEmergency()
        assertEquals(second, kept.take("5550999", second))
        assertEquals(EmergencyStanding.Undecided, kept.standing)
    }

    @Test
    fun aMissingHandleWithDifferentPresentationUsesItsOwnDecision() {
        val kept = StickyEmergency()
        kept.take(null, ruledOut(), TelecomManager.PRESENTATION_RESTRICTED)
        val unreadable = CallEmergency().apply { settle(EmergencyFinding.Unknown) }

        assertEquals(unreadable, kept.take(null, unreadable, TelecomManager.PRESENTATION_ALLOWED))
        assertEquals(EmergencyStanding.Possible, kept.standing)
    }

    @Test
    fun aMarkFromAndroidAfterTheCallWasRuledOutMakesItPossibleForGood() {
        val kept = StickyEmergency()
        val decision = CallEmergency().apply { settle(EmergencyFinding.RuledOut) }
        kept.take("5550134", decision)
        assertEquals(EmergencyStanding.RuledOut, kept.standing)

        decision.mark()

        assertEquals(EmergencyStanding.Possible, kept.standing)
        kept.take("5550999", ruledOut())
        assertEquals(EmergencyStanding.Possible, kept.standing)
    }

    @Test
    fun mayBeWaitsForTheChecksAndAnswersNoOnlyForARuledOutCall() = runBlocking {
        val kept = StickyEmergency()
        assertTrue(kept.mayBe())
        kept.take("5550134", ruledOut())
        assertFalse(kept.mayBe())
        kept.take("5550999", CallEmergency().apply { settle(EmergencyFinding.Unknown) })
        assertTrue(kept.mayBe())
    }
}
