package dev.smartdialer.feature.records

import android.app.Activity
import android.app.Instrumentation
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.os.PatternMatcher
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.smartdialer.feature.records.common.ActionOutcome
import dev.smartdialer.feature.records.common.AndroidActions
import dev.smartdialer.model.PhoneNumber
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The text button of the call and message pages (critic finding C-016): the real [AndroidActions]
 * hands Android a "write a text to this number" intent. Android's own app launching is the boundary:
 * a monitor takes the launch in place of the messaging app, only for exactly this number, so that no
 * other app opens on the phone. Nothing is sent.
 */
@RunWith(AndroidJUnit4::class)
class MessageIntentDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private var monitor: Instrumentation.ActivityMonitor? = null

    @After
    fun removeMonitor() {
        monitor?.let { instrumentation.removeMonitor(it) }
    }

    private fun takeTextsTo(address: String) {
        val filter = IntentFilter(Intent.ACTION_SENDTO).apply {
            addDataScheme("smsto")
            addDataSchemeSpecificPart(address, PatternMatcher.PATTERN_LITERAL)
        }
        monitor = instrumentation.addMonitor(filter, Instrumentation.ActivityResult(Activity.RESULT_OK, null), true)
    }

    @Test
    fun aTextRequestAsksTheMessagingAppToWriteToThatNumber() {
        takeTextsTo("+12025550192")

        val outcome = AndroidActions(context.applicationContext).text(PhoneNumber("+12025550192"))

        assertEquals(ActionOutcome.Done, outcome)
        assertEquals(1, monitor!!.hits)
    }

    @Test
    fun aNumberWithAHashKeepsItsEndInTheAddress() {
        takeTextsTo("5550196#2")

        val outcome = AndroidActions(context.applicationContext).text(PhoneNumber("5550196#2"))

        assertEquals(ActionOutcome.Done, outcome)
        assertEquals(1, monitor!!.hits)
    }

    @Test
    fun withNoMessagingAppTheRequestIsUnavailable() {
        val none: Context = object : ContextWrapper(context.applicationContext) {
            override fun getApplicationContext(): Context = this

            override fun startActivity(intent: Intent): Unit = throw ActivityNotFoundException("No app for $intent")
        }

        assertEquals(ActionOutcome.Unavailable, AndroidActions(none).text(PhoneNumber("+12025550192")))
    }
}
