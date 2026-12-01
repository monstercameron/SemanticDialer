package dev.smartdialer.platform.telecom

import android.Manifest
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import dev.smartdialer.domain.rules.ContactStatus
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.platform.telecom.gestures.AndroidGestureSensors
import dev.smartdialer.platform.telecom.gestures.AndroidWakeHold
import dev.smartdialer.platform.telecom.screening.AndroidContactCheck
import dev.smartdialer.platform.telecom.screening.AndroidEmergencyNumbers
import dev.smartdialer.platform.telecom.screening.AndroidRecentCalls
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Duration
import java.time.Instant

/**
 * What the module asks of Android. Nothing is added, changed or dialed, no real emergency number is
 * used, and nothing read is printed.
 */
@RunWith(AndroidJUnit4::class)
class ModuleDeviceTest {
    @get:Rule
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.READ_CALL_LOG,
    )

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    @Suppress("DEPRECATION")
    fun androidFindsTheScreeningService() {
        val wanted = Intent("android.telecom.CallScreeningService").setPackage(context.packageName)

        val service = context.packageManager.queryIntentServices(wanted, 0).single().serviceInfo

        assertEquals(Manifest.permission.BIND_SCREENING_SERVICE, service.permission)
    }

    @Test
    fun anInventedNumberIsNeitherAContactNorAnEmergency() = runBlocking {
        val invented = PhoneNumber("+12025550143")

        assertEquals(ContactStatus.NotContact, AndroidContactCheck(context, Dispatchers.IO).check(invented))
        assertFalse(AndroidEmergencyNumbers(context).isEmergency(invented))
    }

    @Test
    fun readsTheCallHistorySinceATime() = runBlocking {
        val since = Instant.now() - Duration.ofHours(2)

        val calls = AndroidRecentCalls(context, Dispatchers.IO).since(since)

        assertTrue(calls.all { it.startedAt >= since })
    }

    @Test
    fun sensorsCanBeStartedAndStopped() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val sensors = AndroidGestureSensors(context)
            val motion = sensors.motion {}
            val proximity = sensors.proximity {}
            motion?.cancel()
            proximity?.cancel()
            val wake = AndroidWakeHold(context)
            wake.acquire(Duration.ofSeconds(1))
            wake.release()
            wake.release()
            assumeTrue("This device has no motion sensor.", motion != null)
        }
    }
}
