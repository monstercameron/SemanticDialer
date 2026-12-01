package dev.smartdialer

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The app starts on Home. These tests only look; they change none of the app's saved data. */
@RunWith(AndroidJUnit4::class)
class HomeSmokeTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun launchShowsHome() {
        waitForHome()
        compose.onNodeWithText(HOME_SEARCH).assertIsDisplayed()
        // A saved place may also be called Home, so look for the navigation tab itself.
        compose.onNode(hasText("Home") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
            .assertIsSelected()
    }

    /** Google's accessibility checks (labels, contrast, touch targets) on what Home shows. */
    @Test
    fun homePassesAccessibilityChecks() {
        waitForHome()
        compose.enableAccessibilityChecks()
        compose.onRoot().tryPerformAccessibilityChecks()
    }

    /** The window stays blank until the saved data has been read. */
    private fun waitForHome() {
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.onAllNodes(hasText(HOME_SEARCH)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private companion object {
        const val HOME_SEARCH = "Search contacts"
    }
}
