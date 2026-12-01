package dev.smartdialer.phone

import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.Connection
import android.telecom.DisconnectCause
import android.telecom.TelecomManager
import dev.smartdialer.model.AudioRouteId
import dev.smartdialer.model.AudioRouteKind
import dev.smartdialer.model.CallAbility
import dev.smartdialer.model.CallDirection
import dev.smartdialer.model.CallEndReason
import dev.smartdialer.model.CallState
import dev.smartdialer.model.CallerVerification
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.SimId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

@Suppress("DEPRECATION")
class CallMappingTest {
    private val shown = TelecomManager.PRESENTATION_ALLOWED

    @Test
    fun everyAndroidStateHasOneMeaning() {
        assertEquals(CallState.Ringing, callState(Call.STATE_RINGING))
        assertEquals(CallState.ChoosingSim, callState(Call.STATE_SELECT_PHONE_ACCOUNT))
        assertEquals(CallState.Dialing, callState(Call.STATE_DIALING))
        assertEquals(CallState.Dialing, callState(Call.STATE_CONNECTING))
        assertEquals(CallState.Dialing, callState(Call.STATE_NEW))
        assertEquals(CallState.Active, callState(Call.STATE_ACTIVE))
        assertEquals(CallState.Holding, callState(Call.STATE_HOLDING))
        assertEquals(CallState.Disconnecting, callState(Call.STATE_DISCONNECTING))
        assertEquals(CallState.Disconnected, callState(Call.STATE_DISCONNECTED))
    }

    @Test
    fun aCallKeepsWhatAndroidSaysAboutIt() {
        val call = phoneCall(
            RawCall(
                key = 7,
                state = Call.STATE_ACTIVE,
                number = "5550134",
                presentation = shown,
                incoming = false,
                capabilities = Call.Details.CAPABILITY_HOLD or Call.Details.CAPABILITY_MERGE_CONFERENCE,
                properties = Call.Details.PROPERTY_EMERGENCY_CALLBACK_MODE,
                connectedAt = 5_000,
                sim = SimId("a"),
                verification = Connection.VERIFICATION_STATUS_PASSED,
                parent = 3,
                conferenceable = listOf(4),
            ),
        )
        assertEquals(callId(7), call.id)
        assertEquals(Party.Known(PhoneNumber("5550134")), call.party)
        assertEquals(CallDirection.Outgoing, call.direction)
        assertEquals(setOf(CallAbility.Hold, CallAbility.Merge), call.abilities)
        assertEquals(Instant.ofEpochMilli(5_000), call.connectedAt)
        assertEquals(SimId("a"), call.sim)
        assertEquals(CallerVerification.Passed, call.verification)
        assertEquals(callId(3), call.parent)
        assertEquals(listOf(callId(4)), call.mergeableWith)
        assertTrue(call.emergencyCallback)
        assertFalse(call.isConference)
    }

    @Test
    fun aNumberThatMayNotBeShownIsHidden() {
        val withheld = RawCall(1, Call.STATE_RINGING, "5550134", TelecomManager.PRESENTATION_RESTRICTED)
        assertEquals(Party.Hidden, phoneCall(withheld).party)
        assertNull(phoneCall(withheld).connectedAt)
    }

    @Test
    fun aConferenceIsKnownByItsMembersOrItsProperty() {
        assertTrue(phoneCall(RawCall(1, Call.STATE_ACTIVE, children = listOf(2))).isConference)
        val marked = RawCall(1, Call.STATE_ACTIVE, properties = Call.Details.PROPERTY_CONFERENCE)
        assertTrue(phoneCall(marked).isConference)
    }

    @Test
    fun onlyReportedAudioRoutesAreListed() {
        val mask = CallAudioState.ROUTE_EARPIECE or CallAudioState.ROUTE_SPEAKER
        val audio = callAudio(muted = true, current = CallAudioState.ROUTE_SPEAKER, supportedMask = mask)
        assertEquals(listOf(AudioRouteKind.Earpiece, AudioRouteKind.Speaker), audio.available.map { it.kind })
        assertEquals(AudioRouteKind.Speaker, audio.route?.kind)
        assertTrue(audio.muted)
        assertEquals(CallAudioState.ROUTE_SPEAKER, androidRoute(audio.route!!.id))
        assertNull(androidRoute(AudioRouteId("sample:speaker")))
    }

    @Test
    fun onlyAFailedEndingKeepsAndroidsWords() {
        assertEquals(CallEndReason.Busy, callEnd(DisconnectCause.BUSY, "Busy", "").reason)
        assertEquals("Busy", callEnd(DisconnectCause.BUSY, "Busy", "").systemMessage)
        assertNull(callEnd(DisconnectCause.REMOTE, "Ended", "Ended").systemMessage)
        assertEquals(CallEndReason.Local, callEnd(DisconnectCause.LOCAL, null, null).reason)
        assertEquals(CallEndReason.Missed, callEnd(DisconnectCause.MISSED, null, null).reason)
    }
}
