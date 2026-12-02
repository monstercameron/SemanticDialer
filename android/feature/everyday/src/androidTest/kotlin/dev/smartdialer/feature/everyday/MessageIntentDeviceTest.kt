package dev.smartdialer.feature.everyday

import android.app.Activity
import android.app.Instrumentation
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.os.PatternMatcher
import androidx.activity.ComponentActivity
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.smartdialer.model.PhoneNumber
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The outgoing message request of the contact and history pages (critic finding C-016): the real
 * [AndroidExternalApps] hands Android a "write a text to this number" intent. Android's own app
 * launching is the boundary: a monitor takes the launch in place of the messaging app, so that no
 * other app opens on the phone, and only an intent for exactly this number is taken. Nothing is sent.
 */
@RunWith(AndroidJUnit4::class)
class MessageIntentDeviceTest {
    @get:Rule
    val scenario = ActivityScenarioRule(ComponentActivity::class.java)

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private var monitor: Instrumentation.ActivityMonitor? = null

    @After
    fun removeMonitor() {
        monitor?.let { instrumentation.removeMonitor(it) }
    }

    /** Takes the launch of a text to exactly [address], and nothing else, away from the messaging app. */
    private fun takeTextsTo(address: String) {
        val filter = IntentFilter(Intent.ACTION_SENDTO).apply {
            addDataScheme("smsto")
            addDataSchemeSpecificPart(address, PatternMatcher.PATTERN_LITERAL)
        }
        monitor = instrumentation.addMonitor(filter, Instrumentation.ActivityResult(Activity.RESULT_OK, null), true)
    }

    private fun open(number: String, via: (Context) -> Context = { it }): Boolean {
        var opened = false
        scenario.scenario.onActivity { activity ->
            opened = AndroidExternalApps(via(activity)).open(ExternalRequest.SendText(PhoneNumber(number)))
        }
        return opened
    }

    @Test
    fun aTextRequestAsksTheMessagingAppToWriteToThatNumber() {
        takeTextsTo("+12025550191")

        assertTrue(open("+12025550191"))

        assertEquals(1, monitor!!.hits)
    }

    @Test
    fun anEmailRequestOnlyOpensAComposerForTheExactAddress() {
        val address = "ada+notes#today@example.com"
        val intent = intentFor(ExternalRequest.SendEmail(address))

        assertEquals(Intent.ACTION_SENDTO, intent.action)
        assertEquals("mailto", intent.data?.scheme)
        assertEquals(address, intent.data?.schemeSpecificPart)
        assertEquals(null, intent.data?.fragment)
    }

    @Test
    fun aNumberWithAHashKeepsItsEndInTheAddress() {
        takeTextsTo("5550195#2")

        assertTrue(open("5550195#2"))

        assertEquals(1, monitor!!.hits)
    }

    @Test
    fun withNoMessagingAppTheRequestSaysSo() {
        val missing: (Context) -> Context = { base ->
            object : ContextWrapper(base) {
                override fun startActivity(intent: Intent): Unit = throw ActivityNotFoundException("No app for $intent")
            }
        }

        assertFalse(open("+12025550191", missing))
    }

    @Test
    fun aMessagingAppThatRefusesTheRequestIsReportedAsNone() {
        val refusing: (Context) -> Context = { base ->
            object : ContextWrapper(base) {
                override fun startActivity(intent: Intent): Unit = throw SecurityException("Not allowed")
            }
        }

        assertFalse(open("+12025550191", refusing))
    }
}
