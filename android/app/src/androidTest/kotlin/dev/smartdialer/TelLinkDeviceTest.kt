package dev.smartdialer

import android.content.Intent
import android.net.Uri
import android.telecom.TelecomManager
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.smartdialer.phone.LiveCalls
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A `tel:` link, or another app asking to dial, fills in the installed app's keypad and never calls
 * (critic finding C-016). The link is sent to the real `MainActivity` as Android's own intent; the
 * keypad is read as the user sees it. Nothing is dialed.
 */
@RunWith(AndroidJUnit4::class)
class TelLinkDeviceTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private var screen: ActivityScenario<MainActivity>? = null

    @After
    fun close() {
        // A second link is delivered to the running activity, which can leave the scenario's own
        // activity paused; finishing the task is what closes the app's screen.
        screen?.runCatching { onActivity { it.finishAndRemoveTask() } }
        screen?.runCatching { close() }
    }

    private fun dial(action: String, address: String): Intent =
        Intent(action, Uri.parse(address), PhoneDevice.context, MainActivity::class.java)

    private fun open(intent: Intent) {
        screen = ActivityScenario.launch(intent)
    }

    /** A node that shows exactly these digits, however the number is spaced or punctuated. */
    private fun showsDigits(digits: String) = SemanticsMatcher("shows the digits $digits") { node ->
        val text = if (SemanticsProperties.Text in node.config) {
            node.config[SemanticsProperties.Text].joinToString("") { it.text }
        } else {
            ""
        }
        text.any { it.isDigit() } && text.filter { it.isDigit() } == digits
    }

    private fun waitForNumber(digits: String) {
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.onAllNodes(showsDigits(digits)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun assertNothingWasCalled() {
        compose.waitForIdle()
        assertEquals(emptyList<Any>(), LiveCalls.calls.toList())
        val telecom = checkNotNull(PhoneDevice.context.getSystemService(TelecomManager::class.java))
        assertFalse("A call was placed", telecom.isInCall)
    }

    @Test
    fun aTelLinkFillsTheKeypadAndDoesNotCall() {
        open(dial(Intent.ACTION_VIEW, "tel:2025550171"))

        waitForNumber("2025550171")
        assertNothingWasCalled()
    }

    @Test
    fun aDialRequestKeepsOnlyTheNumberItself() {
        // Pauses, extensions and other characters are not dialable here.
        open(dial(Intent.ACTION_DIAL, "tel:2025550172,,9;ext=4"))

        waitForNumber("2025550172")
        assertNothingWasCalled()
    }

    @Test
    fun aSecondLinkReplacesTheNumberInTheRunningApp() {
        open(dial(Intent.ACTION_VIEW, "tel:2025550173"))
        waitForNumber("2025550173")

        // The activity is already in front, so Android hands it the new request instead of a new one.
        screen!!.onActivity { it.startActivity(dial(Intent.ACTION_VIEW, "tel:2025550174")) }

        waitForNumber("2025550174")
        assertNothingWasCalled()
    }

    @Test
    fun aLinkWithoutANumberLeavesTheKeypadEmpty() {
        open(dial(Intent.ACTION_VIEW, "tel:"))

        compose.waitUntil(timeoutMillis = 15_000) {
            compose.onAllNodes(hasText("Call")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Call").assertIsNotEnabled()
        assertNothingWasCalled()
    }
}
