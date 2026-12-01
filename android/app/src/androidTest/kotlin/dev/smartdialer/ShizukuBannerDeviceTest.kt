package dev.smartdialer

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.smartdialer.PhoneDevice.onMain
import dev.smartdialer.PhoneDevice.string
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.Fix
import dev.smartdialer.domain.capability.PauseReason
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val HOME_SEARCH = "Search contacts"

/**
 * The assistant banner on the installed app's real Home (critic finding C-018): shown while the
 * assistant is paused, a tap goes to Setup, closing it holds through navigating and the activity
 * being recreated, and it is back when the app starts anew.
 *
 * The phone's Shizuku cannot be started and stopped from a test, so what the assistant feature says
 * is set through the app's `assistantStateForTests` seam; everything else (the registry, Home, the
 * navigation, the saved choice) is the app's own. "Starts anew" is a new activity with a new
 * ViewModel store, which is all that the closing of the banner lives in; a new process is not
 * possible inside the test process.
 */
@RunWith(AndroidJUnit4::class)
class ShizukuBannerDeviceTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val stopped = CapabilityState.Paused(PauseReason.ShizukuNotRunning, Fix.StartShizuku)
    private var screen: ActivityScenario<MainActivity>? = null

    @Before
    fun shizukuIsNotRunning() = say(stopped)

    @After
    fun backToTheRealPhone() {
        screen?.close()
        say(null)
    }

    private fun say(state: CapabilityState?) = onMain { PhoneDevice.graph.assistantStateForTests.value = state }

    private val dismiss get() = hasContentDescription(string("everyday_home_banner_dismiss_description"))

    private val bannerText
        get() = hasText(string("everyday_home_banner_short")) or hasText(string("everyday_home_banner_shizuku"))

    private val tab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    private fun launch() {
        screen = ActivityScenario.launch(MainActivity::class.java)
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.onAllNodes(hasText(HOME_SEARCH)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun bannerShown() = compose.onAllNodes(dismiss).fetchSemanticsNodes().isNotEmpty()

    private fun waitForBanner(shown: Boolean) = compose.waitUntil(timeoutMillis = 10_000) { bannerShown() == shown }

    private fun assertBannerStays(shown: Boolean) {
        // Long enough for a wrong answer to come through the registry and the page.
        Thread.sleep(SETTLE_MILLIS)
        compose.waitForIdle()
        assertEquals("Banner shown", shown, bannerShown())
    }

    private fun goToAnotherTabAndBack() {
        compose.onAllNodes(tab and !hasText("Home")).onFirst().performClick()
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodes(hasText(HOME_SEARCH)).fetchSemanticsNodes().isEmpty()
        }
        compose.onAllNodes(tab and hasText("Home")).onFirst().performClick()
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodes(hasText(HOME_SEARCH)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun theBannerTakesTheUserToSetupAndComesBackWithHome() {
        launch()
        waitForBanner(shown = true)

        compose.onAllNodes(bannerText).onFirst().performClick()

        val setup = string("settings_setup_title")
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodes(hasText(setup)).fetchSemanticsNodes().isNotEmpty()
        }
        screen!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodes(hasText(HOME_SEARCH)).fetchSemanticsNodes().isNotEmpty()
        }
        // Going to the fix does not close the banner: the problem is still there.
        waitForBanner(shown = true)
    }

    @Test
    fun closingTheBannerHoldsThroughNavigationRecreationAndCapabilityChanges() {
        launch()
        waitForBanner(shown = true)

        compose.onAllNodes(dismiss).onFirst().performClick()
        waitForBanner(shown = false)

        goToAnotherTabAndBack()
        assertBannerStays(shown = false)

        screen!!.recreate()
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.onAllNodes(hasText(HOME_SEARCH)).fetchSemanticsNodes().isNotEmpty()
        }
        assertBannerStays(shown = false)

        // Shizuku comes up and goes down again: the banner that was closed stays closed.
        say(CapabilityState.Available)
        assertBannerStays(shown = false)
        say(stopped)
        assertBannerStays(shown = false)
    }

    @Test
    fun aClosedBannerIsBackWhenTheAppStartsAnew() {
        launch()
        waitForBanner(shown = true)
        compose.onAllNodes(dismiss).onFirst().performClick()
        waitForBanner(shown = false)
        screen!!.close()

        launch()

        waitForBanner(shown = true)
    }

    @Test
    fun theBannerFollowsTheAssistantComingUpAndGoingDown() {
        launch()
        waitForBanner(shown = true)

        say(CapabilityState.Available)
        waitForBanner(shown = false)

        say(stopped)
        waitForBanner(shown = true)
    }

    private companion object {
        const val SETTLE_MILLIS = 1_500L
    }
}
