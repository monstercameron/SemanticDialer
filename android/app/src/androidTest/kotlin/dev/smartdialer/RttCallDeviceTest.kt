package dev.smartdialer

import android.content.ComponentName
import android.net.Uri
import android.os.Bundle
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.smartdialer.phone.AndroidCallSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What the app's own code hands Telecom to start a call with real-time text. Telecom itself is
 * replaced, so nothing is dialed. The number is from the range kept for fiction.
 */
@RunWith(AndroidJUnit4::class)
class RttCallDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val asked = mutableListOf<Pair<Uri, Bundle>>()
    private val calls = AndroidCallSystem(context) { address, extras -> asked += address to extras }

    @Test
    fun theNumberTheAccountAndTheRequestForTextReachTelecom() {
        val account = PhoneAccountHandle(ComponentName(context, MainActivity::class.java), "test")

        assertTrue(calls.placeRtt("5550134", account))

        val (address, extras) = asked.single()
        assertEquals("tel:5550134", address.toString())
        assertTrue(extras.getBoolean(TelecomManager.EXTRA_START_CALL_WITH_RTT))
        assertEquals(
            account,
            extras.getParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, PhoneAccountHandle::class.java),
        )
        assertEquals(
            setOf(TelecomManager.EXTRA_START_CALL_WITH_RTT, TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE),
            extras.keySet(),
        )
    }

    @Test
    fun anOrdinaryCallAsksForNoText() {
        assertTrue(calls.placeOn("5550134", null))

        assertTrue(asked.single().second.isEmpty)
    }
}
