package dev.smartdialer.phone

import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.Connection
import dev.smartdialer.feature.calls.RouteKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@Suppress("DEPRECATION")
class CallTextTest {
    @Test
    fun theCallThatNeedsAttentionComesFirst() {
        assertNull(frontIndex(emptyList()))
        assertEquals(1, frontIndex(listOf(Call.STATE_ACTIVE, Call.STATE_RINGING)))
        assertEquals(1, frontIndex(listOf(Call.STATE_HOLDING, Call.STATE_DIALING)))
        assertEquals(1, frontIndex(listOf(Call.STATE_HOLDING, Call.STATE_ACTIVE)))
        assertEquals(1, frontIndex(listOf(Call.STATE_DISCONNECTING, Call.STATE_HOLDING)))
        assertEquals(0, frontIndex(listOf(Call.STATE_DISCONNECTED)))
    }

    @Test
    fun statusFollowsTheCallState() {
        assertEquals("Incoming call", callStatus(Call.STATE_RINGING, null))
        assertEquals("02:41", callStatus(Call.STATE_ACTIVE, 161))
        assertEquals("On call", callStatus(Call.STATE_ACTIVE, null))
        assertEquals("On hold · 03:41", callStatus(Call.STATE_HOLDING, 221))
        assertEquals("Connected", listedStatus(Call.STATE_ACTIVE, 12))
        assertEquals("02:41 · SIM 1", withDetail("02:41", "SIM 1"))
        assertEquals("02:41", withDetail("02:41", null))
    }

    @Test
    fun verificationSaysOnlyWhatTheCarrierReported() {
        assertEquals("Caller verified by carrier", verificationText(Connection.VERIFICATION_STATUS_PASSED))
        assertTrue(verificationText(Connection.VERIFICATION_STATUS_FAILED)!!.startsWith("Carrier check failed"))
        assertNull(verificationText(Connection.VERIFICATION_STATUS_NOT_VERIFIED))
    }

    @Test
    fun regionIsGuessedOnlyForNorthAmericanNumbers() {
        val california = "Number suggests California"
        assertEquals(california, regionGuess("4155550112"))
        assertEquals(california, regionGuess("+14155550112"))
        assertEquals(california, regionGuess("1 (415) 555-0112"))
        // Another country's code, a short number, an unlisted area code and an address.
        assertNull(regionGuess("+3035550112"))
        assertNull(regionGuess("+4155550112"))
        assertNull(regionGuess("5550134"))
        assertNull(regionGuess("9995550112"))
        assertNull(regionGuess("4155550112@example.test"))
        assertNull(regionGuess(null))
    }

    @Test
    fun aHiddenNumberGetsNoInitials() {
        assertEquals("", avatarName(HIDDEN_NUMBER))
        assertEquals("4155550112", avatarName("4155550112"))
    }

    @Test
    fun aConferenceGetsTheNeutralPictureNotInitials() {
        // An empty name draws the unnamed person.
        assertEquals("", avatarName(CONFERENCE_CALL))
    }

    @Test
    fun swapNeedsACallToBringForward() {
        assertTrue(canSwap(Call.STATE_ACTIVE, otherHeld = true, swapsConference = false))
        assertTrue(canSwap(Call.STATE_ACTIVE, otherHeld = false, swapsConference = true))
        assertFalse(canSwap(Call.STATE_ACTIVE, otherHeld = false, swapsConference = false))
        assertFalse(canSwap(Call.STATE_DIALING, otherHeld = true, swapsConference = false))
    }

    @Test
    fun onlyReportedAudioRoutesAreListed() {
        val mask = CallAudioState.ROUTE_EARPIECE or CallAudioState.ROUTE_SPEAKER
        val routes = audioRoutes(mask, CallAudioState.ROUTE_SPEAKER)
        assertEquals(listOf(RouteKind.Phone, RouteKind.Speaker), routes.map { it.kind })
        assertEquals(listOf(false, true), routes.map { it.selected })
        assertEquals(CallAudioState.ROUTE_BLUETOOTH, routeOf(RouteKind.Bluetooth))
    }

    @Test
    fun speakerGoesBackToTheOutputUsedBefore() {
        val earpiece = CallAudioState.ROUTE_EARPIECE
        val speaker = CallAudioState.ROUTE_SPEAKER
        val bluetooth = CallAudioState.ROUTE_BLUETOOTH
        val all = earpiece or speaker or bluetooth
        assertEquals(speaker, speakerToggle(bluetooth, bluetooth, all))
        assertEquals(bluetooth, speakerToggle(speaker, bluetooth, all))
        // Bluetooth has gone, or nothing came before the speaker.
        assertEquals(CallAudioState.ROUTE_WIRED_OR_EARPIECE, speakerToggle(speaker, bluetooth, earpiece or speaker))
        assertEquals(CallAudioState.ROUTE_WIRED_OR_EARPIECE, speakerToggle(speaker, null, all))
    }
}
