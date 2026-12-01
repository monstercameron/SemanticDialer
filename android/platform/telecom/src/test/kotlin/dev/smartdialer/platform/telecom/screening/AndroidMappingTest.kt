package dev.smartdialer.platform.telecom.screening

import android.provider.CallLog.Calls
import android.telecom.Call
import android.telecom.Connection
import android.telecom.TelecomManager
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.CallerVerification
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.platform.telecom.gestures.isNear
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

private val NOW = Instant.parse("2026-01-01T12:00:00Z")

class AndroidMappingTest {
    private fun call(
        address: String? = "+14155550112",
        scheme: String? = "tel",
        presentation: Int = TelecomManager.PRESENTATION_ALLOWED,
        direction: Int = Call.Details.DIRECTION_INCOMING,
        verification: Int = Connection.VERIFICATION_STATUS_NOT_VERIFIED,
        createdAt: Long = 1_000,
    ) = screenedCall(scheme, address, presentation, direction, verification, createdAt, false, null, NOW)

    @Test
    fun readsAnOrdinaryCall() {
        val call = call(verification = Connection.VERIFICATION_STATUS_PASSED)

        assertEquals(Party.Known(PhoneNumber("+14155550112")), call.party)
        assertEquals(ScreenedDirection.Incoming, call.direction)
        assertEquals(CallerVerification.Passed, call.verification)
        assertEquals(Instant.ofEpochMilli(1_000), call.createdAt)
    }

    @Test
    fun knowsEveryKindOfWithheldNumber() {
        for (presentation in listOf(
            TelecomManager.PRESENTATION_RESTRICTED,
            TelecomManager.PRESENTATION_UNKNOWN,
            TelecomManager.PRESENTATION_PAYPHONE,
            TelecomManager.PRESENTATION_UNAVAILABLE,
        )) {
            val call = call(presentation = presentation)
            assertEquals(Party.Hidden, call.party)
            assertNull(call.number)
        }
    }

    @Test
    fun aMissingNumberIsNotAHiddenOne() {
        assertNull(call(address = null).party)
        assertNull(call(address = " ").party)
        assertNull(call(scheme = "sip").party)
        assertNull(call(address = null, presentation = 0).party)
        // Some versions leave the presentation unset for a shown number.
        assertEquals(Party.Known(PhoneNumber("+14155550112")), call(presentation = 0).party)
    }

    @Test
    fun mapsDirectionVerificationAndTime() {
        assertEquals(ScreenedDirection.Outgoing, call(direction = Call.Details.DIRECTION_OUTGOING).direction)
        assertEquals(ScreenedDirection.Unknown, call(direction = Call.Details.DIRECTION_UNKNOWN).direction)
        assertEquals(
            CallerVerification.Failed,
            call(verification = Connection.VERIFICATION_STATUS_FAILED).verification,
        )
        assertEquals(CallerVerification.NotChecked, call().verification)
        assertEquals(NOW, call(createdAt = 0).createdAt)
    }

    @Test
    fun saysOnlyWhatAndroidAllowsForEachTreatment() {
        assertEquals(ResponseSpec(), responseSpec(ScreeningVerdict(CallTreatment.Ring)))
        assertEquals(ResponseSpec(silence = true), responseSpec(ScreeningVerdict(CallTreatment.Silence)))
        assertEquals(
            ResponseSpec(disallow = true, reject = true, skipNotification = true),
            responseSpec(ScreeningVerdict(CallTreatment.Block)),
        )
    }

    @Test
    fun readsHistoryRows() {
        val dialed = callEntry(1, "911", Calls.PRESENTATION_ALLOWED, Calls.OUTGOING_TYPE, 5)
        assertEquals(CallKind.Outgoing, dialed.kind)
        assertEquals(Party.Known(PhoneNumber("911")), dialed.party)

        val withheld = callEntry(2, "123", Calls.PRESENTATION_RESTRICTED, Calls.MISSED_TYPE, 5)
        assertEquals(Party.Hidden, withheld.party)
        assertEquals(CallKind.Missed, withheld.kind)
    }

    @Test
    fun anUnknownHistoryTypeCannotBeTreatedAsAnIncomingCall() {
        val result = runCatching { callEntry(1, "911", Calls.PRESENTATION_ALLOWED, 0, 5) }
        assertTrue(result.isFailure)
    }

    @Test
    fun tellsNearFromFar() {
        assertTrue(isNear(0f, 5f))
        assertFalse(isNear(5f, 5f))
        assertTrue(isNear(0f, 1f))
        assertFalse(isNear(1f, 1f))
        assertTrue(isNear(2f, 100f))
        assertFalse(isNear(20f, 100f))
    }
}
