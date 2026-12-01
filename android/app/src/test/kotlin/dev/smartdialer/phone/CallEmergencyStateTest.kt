package dev.smartdialer.phone

import android.telecom.Call
import android.telecom.TelecomManager
import dev.smartdialer.platform.telecom.screening.CallEmergency
import dev.smartdialer.platform.telecom.screening.EmergencyFinding
import dev.smartdialer.platform.telecom.screening.EmergencyStanding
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

    @Test
    fun oncePossibleACallStaysPossible() {
        var decision: CallEmergency? = CallEmergency()
        val kept = StickyEmergency { decision }
        assertEquals(EmergencyStanding.Undecided, kept.standing)
        decision?.settle(EmergencyFinding.Callback)
        assertEquals(EmergencyStanding.Possible, kept.standing)

        decision = CallEmergency().apply { settle(EmergencyFinding.RuledOut) }

        assertEquals(EmergencyStanding.Possible, kept.standing)
    }

    @Test
    fun withNoDecisionToBeHadACallCounts() {
        assertEquals(EmergencyStanding.Possible, StickyEmergency { null }.standing)
    }
}
