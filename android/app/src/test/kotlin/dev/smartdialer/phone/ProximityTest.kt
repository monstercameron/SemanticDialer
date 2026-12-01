package dev.smartdialer.phone

import android.telecom.Call
import android.telecom.CallAudioState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@Suppress("DEPRECATION")
class ProximityTest {
    private class FakeLock : ScreenOffLock {
        override var held = false
        val log = mutableListOf<String>()

        override fun hold() {
            held = true
            log += "hold"
        }

        override fun release(waitUntilAway: Boolean) {
            held = false
            log += if (waitUntilAway) "release when away" else "release now"
        }
    }

    private val earpiece = CallAudioState.ROUTE_EARPIECE
    private val lock = FakeLock()
    private val guard = ProximityGuard(lock)

    @Test
    fun onlyACallAtTheEarDarkensTheScreen() {
        val atEar = listOf(
            Call.STATE_DIALING,
            Call.STATE_CONNECTING,
            Call.STATE_ACTIVE,
            Call.STATE_HOLDING,
        )
        atEar.forEach { assertTrue(wantsScreenOffNearEar(listOf(it), earpiece)) }
        val notAtEar = listOf(Call.STATE_RINGING, Call.STATE_DISCONNECTING, Call.STATE_DISCONNECTED)
        notAtEar.forEach { assertFalse(wantsScreenOffNearEar(listOf(it), earpiece)) }
        assertFalse(wantsScreenOffNearEar(emptyList(), earpiece))
        // A second call ringing leaves the first one at the ear.
        assertTrue(wantsScreenOffNearEar(listOf(Call.STATE_ACTIVE, Call.STATE_RINGING), earpiece))
        // A SIM has to be chosen on the screen.
        val choosing = listOf(Call.STATE_HOLDING, Call.STATE_SELECT_PHONE_ACCOUNT)
        assertFalse(wantsScreenOffNearEar(choosing, earpiece))
    }

    @Test
    fun otherAudioRoutesLeaveTheScreenOn() {
        val others = listOf(
            null,
            CallAudioState.ROUTE_SPEAKER,
            CallAudioState.ROUTE_BLUETOOTH,
            CallAudioState.ROUTE_WIRED_HEADSET,
        )
        others.forEach { assertFalse(wantsScreenOffNearEar(listOf(Call.STATE_ACTIVE), it)) }
    }

    @Test
    fun theLockIsTakenOnceAndGivenBackWhenTheSpeakerComesOn() {
        guard.update(listOf(Call.STATE_ACTIVE), earpiece)
        guard.update(listOf(Call.STATE_ACTIVE), earpiece)
        guard.update(listOf(Call.STATE_ACTIVE), CallAudioState.ROUTE_SPEAKER)
        assertEquals(listOf("hold", "release now"), lock.log)
    }

    @Test
    fun everyEndOfACallGivesTheLockBack() {
        val endings = listOf(
            emptyList(),
            listOf(Call.STATE_DISCONNECTING),
            listOf(Call.STATE_DISCONNECTED),
        )
        for (ending in endings) {
            guard.update(listOf(Call.STATE_ACTIVE), earpiece)
            guard.update(ending, earpiece)
            assertFalse(lock.held)
            assertEquals("release when away", lock.log.last())
        }
    }

    @Test
    fun losingTheServiceGivesTheLockBackOnce() {
        guard.update(listOf(Call.STATE_ACTIVE), earpiece)
        guard.stop()
        guard.stop()
        assertEquals(listOf("hold", "release when away"), lock.log)
    }
}
