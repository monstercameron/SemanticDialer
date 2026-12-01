package dev.smartdialer

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import dev.smartdialer.PhoneDevice.callOf
import dev.smartdialer.PhoneDevice.onMain
import dev.smartdialer.PhoneDevice.send
import dev.smartdialer.PhoneDevice.waitForState
import dev.smartdialer.PhoneDevice.waitUntil
import dev.smartdialer.androiddata.sims.simIdOf
import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.model.CallState
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.phone.AndroidCallSystem
import dev.smartdialer.phone.DialerInCallService
import dev.smartdialer.phone.LiveCalls
import dev.smartdialer.testing.TestCallService
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger

/**
 * C-009. The installed keypad and Add call use the saved choices, router and real Telecom.
 * Revoking CALL_PHONE kills instrumentation, so the refusal test throws SecurityException at
 * the platform boundary while keeping the permission. The guard permits only the two fixture
 * destinations on explicitly selected fixture accounts.
 */
@RunWith(AndroidJUnit4::class)
class OutgoingKeypadDeviceTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context = PhoneDevice.context
    private var network: TestNetwork? = null
    private var screen: ActivityScenario<MainActivity>? = null
    private var addedKeypad: MainActivity? = null
    private val restore = mutableListOf<suspend () -> Unit>()
    private val requests = AtomicInteger()
    private lateinit var second: PhoneAccountHandle

    @Volatile
    private var refuse = false

    @Before
    fun connect() {
        PhoneDevice.requireTestCalls(
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.READ_PHONE_STATE,
        )
        val telephony = checkNotNull(context.getSystemService(TelephonyManager::class.java))
        assumeTrue(
            "Android could not rule out its emergency route for both fixture numbers.",
            runCatching { listOf(FIRST, SECOND).none(telephony::isEmergencyNumber) }.getOrDefault(false),
        )
        val fixture = TestNetwork(isolated = true).also { network = it }
        second = fixture.anotherAccount()
        val telecom = checkNotNull(context.getSystemService(TelecomManager::class.java))
        assumeTrue(
            "Telecom did not enable both fixture accounts.",
            telecom.callCapablePhoneAccounts.containsAll(listOf(fixture.account, second)),
        )
        AndroidCallSystem.beforePlaceForTest = { uri, extras ->
            val number = uri.schemeSpecificPart
            check(uri.scheme == "tel" && (number == FIRST || number == SECOND))
            val handle = extras.getParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, PhoneAccountHandle::class.java)
            check(handle == fixture.account || handle == second)
            requests.incrementAndGet()
            if (refuse) throw SecurityException("Fixture placement refused")
        }
    }

    @After
    fun cleanUp() {
        try {
            onMain { addedKeypad?.finishAndRemoveTask() }
            screen?.close()
        } finally {
            try {
                network?.close()
            } finally {
                AndroidCallSystem.beforePlaceForTest = null
                runBlocking { restore.asReversed().forEach { it() } }
            }
        }
    }

    @Test
    fun typedNumberCallsTheSavedAccountAndNotTheOtherAccount() {
        saveSim(FIRST, second)
        openKeypad()
        dial(FIRST)

        assertOutgoing(FIRST, second)
        assertEquals(1, requests.get())
    }

    @Test
    fun addCallOpensTheKeypadAndPlacesASecondCall() {
        val fixture = checkNotNull(network)
        saveSim(SECOND, second)
        fixture.ring(FIRST)
        waitForState(FIRST, CallState.Ringing)
        send(callOf(FIRST).id, CallAction.Answer)
        waitForState(FIRST, CallState.Active)
        assumeTrue("Telecom disallows adding a call here.", onMain { LiveCalls.service?.mayAddCall() == true })
        onMain { DialerInCallService.showCall(context) }
        val add = PhoneDevice.string("calls_control_add_call")
        clickWhenShown(add)
        waitUntil("the Add call keypad to open") {
            addedKeypad = onMain {
                ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                    .filterIsInstance<MainActivity>().singleOrNull()
            }
            addedKeypad != null
        }
        dial(SECOND)

        assertOutgoing(SECOND, second)
        waitForState(FIRST, CallState.Holding)
        assertEquals(1, requests.get())
    }

    @Test
    fun aRefusedPlacementKeepsTheTypedNumberForRetry() {
        saveSim(FIRST, second)
        refuse = true
        openKeypad()
        dial(FIRST)
        waitUntil("the attempted platform placement") { requests.get() == 1 }
        compose.waitForIdle()

        val number = SemanticsMatcher("typed digits") { node ->
            SemanticsProperties.Text in node.config &&
                node.config[SemanticsProperties.Text].any { PhoneDevice.digits(it.text) == FIRST }
        }
        compose.onNode(number).assertIsDisplayed()
        assertTrue(TestCallService.made.isEmpty())

        refuse = false
        clickWhenShown(PhoneDevice.string("everyday_call"))
        assertOutgoing(FIRST, second)
        assertEquals(2, requests.get())
    }

    private fun openKeypad() {
        screen = ActivityScenario.launch(
            Intent(Intent.ACTION_DIAL, Uri.parse("tel:"), context, MainActivity::class.java),
        )
    }

    private fun dial(number: String) {
        number.forEach { clickWhenShown(it.toString()) }
        clickWhenShown(PhoneDevice.string("everyday_call"))
    }

    private fun clickWhenShown(text: String) {
        val button = hasText(text) and hasClickAction()
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.onAllNodes(button).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNode(button).performClick()
    }

    private fun assertOutgoing(number: String, expectedAccount: PhoneAccountHandle) {
        val connection = checkNotNull(network).connection(number)
        assertTrue("Expected an outgoing Telecom connection.", connection.outgoing)
        assertEquals(number, PhoneDevice.digits(connection.number))
        assertEquals(expectedAccount, connection.account)
        waitForState(number, CallState.Active)
    }

    private fun saveSim(number: String, handle: PhoneAccountHandle) = runBlocking {
        val data = PhoneDevice.graph.realData.await()
        val contact = data.repositories.contacts.lookup(PhoneNumber(number))
        assumeTrue("The fixture number is already a saved contact.", contact == null)
        val id = PersonId.ofNumber(PhoneNumber(number))
        val prefs = data.repositories.personPrefs
        val before = prefs.prefs(id).first()
        val sim = checkNotNull(simIdOf(handle.componentName.flattenToString(), handle.id))
        restore += { prefs.update(id) { before } }
        prefs.update(id) { it.copy(sim = sim) }
    }

    private companion object {
        const val FIRST = "12025550165"
        const val SECOND = "12025550166"
    }
}
