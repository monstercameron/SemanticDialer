package dev.smartdialer.feature.everyday

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.testing.data.FakeRepositories
import dev.smartdialer.ui.nav.Destination
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class KeypadPageTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun harness(): PageHarness = PageHarness(runBlocking<FakeRepositories> { filledRepositories() })

    private fun key(digit: String) = compose.onNode(hasText(digit) and hasClickAction())

    private fun assertEveryKeyIsLargeEnough() {
        DialKeys.forEach {
            key(it.digit.toString()).assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        }
    }

    @Test
    fun keysStayLargeEnoughOnAShortScreenWithLargeText() {
        harness().show(compose, Destination.Keypad(), fontScale = 2f, size = DpSize(640.dp, 320.dp))

        assertEveryKeyIsLargeEnough()
        compose.onNodeWithText("Call").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun keysStayLargeEnoughOnANarrowScreenWithLargeText() {
        harness().show(compose, Destination.Keypad(), fontScale = 2f, size = DpSize(320.dp, 480.dp))

        assertEveryKeyIsLargeEnough()
        key("#").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Call").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun typingShowsTheMatchAndCallDialsThroughTheGateway() {
        val harness = harness()
        harness.show(compose, Destination.Keypad())
        compose.onNodeWithText("Call").assertIsNotEnabled()

        "236".forEach { key(it.toString()).performClick() }
        compose.onNodeWithText("Ben Alvarez").assertIsDisplayed()
        compose.onNodeWithContentDescription("Delete digit").assertIsDisplayed()
        compose.onNodeWithText("Call").performClick()
        compose.waitForIdle()

        assertEquals(listOf(PhoneNumber("236")), harness.telecom.dialed.map { it.number })
    }

    @Test
    fun aDialRequestFillsTheKeypadWithoutCalling() {
        val harness = harness()

        harness.show(compose, Destination.Keypad(PhoneNumber("5550100")))

        compose.onNodeWithText("5550100").assertIsDisplayed()
        assertEquals(emptyList<FakeTelecom.Dialed>(), harness.telecom.dialed)
    }

    @Test
    fun passesAccessibilityChecks() {
        harness().show(compose, Destination.Keypad())
        key("2").performClick()
        compose.enableAccessibilityChecks()

        compose.onRoot().tryPerformAccessibilityChecks()
    }
}
