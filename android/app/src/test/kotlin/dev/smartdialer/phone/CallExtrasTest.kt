package dev.smartdialer.phone

import android.telecom.TelecomManager
import org.junit.Assert.assertEquals
import org.junit.Test

/** What goes to Telecom beside the number. The real Bundle is checked on a device. */
class CallExtrasTest {
    private val account = Any()

    @Test
    fun aCallWithTextAsksTelecomForItFromTheStart() {
        assertEquals(
            mapOf(
                TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE to account,
                "android.telecom.extra.START_CALL_WITH_RTT" to true,
            ),
            callExtras(account, rtt = true),
        )
        assertEquals(mapOf(TelecomManager.EXTRA_START_CALL_WITH_RTT to true), callExtras(null, rtt = true))
    }

    @Test
    fun otherCallsAreAskedForAsBefore() {
        assertEquals(emptyMap<String, Any>(), callExtras(null))
        assertEquals(mapOf(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE to account), callExtras(account))
        assertEquals(mapOf(TelecomManager.EXTRA_START_CALL_WITH_VIDEO_STATE to 3), callExtras(null, video = 3))
    }
}
