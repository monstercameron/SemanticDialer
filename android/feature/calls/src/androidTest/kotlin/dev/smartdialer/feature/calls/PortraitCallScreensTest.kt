package dev.smartdialer.feature.calls

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.smartdialer.designsystem.SmartDialerTheme
import dev.smartdialer.designsystem.ThemeSettings
import dev.smartdialer.domain.platform.SystemTimeSource
import dev.smartdialer.feature.calls.state.CallTitle
import dev.smartdialer.feature.calls.state.CallerView
import dev.smartdialer.feature.calls.state.CallsView
import dev.smartdialer.feature.calls.ui.CallAppearance
import dev.smartdialer.feature.calls.ui.CallScreens
import dev.smartdialer.feature.calls.ui.LocalCallClock
import dev.smartdialer.feature.calls.ui.PortraitBackdrop
import dev.smartdialer.feature.calls.ui.PortraitPauseButton
import dev.smartdialer.feature.calls.ui.PortraitThemed
import dev.smartdialer.feature.calls.ui.portraitTheme
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.TypeLayout
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The picture layer of the real call screens, with a stand-in for what draws the portrait. */
@RunWith(AndroidJUnit4::class)
class PortraitCallScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private val ringing = CallerView(CallId("a"), CallTitle.Number(PhoneNumber("5550134")), CallState.Ringing)

    // A moving one, so that there is something to stop.
    private val portrait = Portrait(PersonId("ada"), layout = TypeLayout.Flow)
    private val playing = mutableListOf<Boolean>()
    private var released = false

    private fun picture(shown: Portrait = portrait) = CallerPicture(shown, "Ada Example") { moving, modifier, _ ->
        LaunchedEffect(moving) { playing += moving }
        DisposableEffect(Unit) { onDispose { released = true } }
        Box(modifier)
    }

    private fun text(id: Int) = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    private fun check() {
        compose.enableAccessibilityChecks()
        compose.onRoot().tryPerformAccessibilityChecks()
    }

    @Test
    fun aRingingPortraitIsDrawnWithTheNameAndCanBeStopped() {
        val extras = liveExtras(LiveCaller(picture = picture()), ringing = true, covered = false)
        val view = CallsView(front = ringing)
        compose.setContent {
            SmartDialerTheme {
                CompositionLocalProvider(LocalCallClock provides SystemTimeSource()) {
                    CallScreens(view, RecordingActions(), CallAppearance(), false, {}, extras = extras)
                }
            }
        }
        compose.onNodeWithText("Ada Example", substring = true).assertIsDisplayed()
        check()
        // With "remove animations" on there is no movement and no button.
        compose.onNodeWithContentDescription(text(R.string.calls_portrait_pause)).performClick()
        compose.onNodeWithContentDescription(text(R.string.calls_portrait_play)).assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf(true, false), playing) }
    }

    @Test
    fun theBackdropIsFreedWhenItGoes() {
        var shown by mutableStateOf(true)
        compose.setContent {
            SmartDialerTheme {
                val picture = remember { picture() }
                if (shown) PortraitBackdrop(picture, playing = true)
            }
        }
        compose.runOnIdle { assertEquals(listOf(true), playing) }
        compose.runOnIdle { shown = false }
        compose.runOnIdle { assertEquals(true, released) }
    }

    @Test
    fun nothingOnThePageStartsOverWhenAPortraitArrives() {
        var arrived by mutableStateOf(false)
        // One entry for each time the content was made rather than kept.
        val made = mutableSetOf<Any>()
        val own = portraitTheme(ThemeSettings(), portrait)
        compose.setContent {
            SmartDialerTheme {
                PortraitThemed(own.takeIf { arrived }) {
                    val kept = remember { Any() }
                    SideEffect { made += kept }
                }
            }
        }
        compose.runOnIdle { arrived = true }
        compose.runOnIdle { arrived = false }
        compose.runOnIdle { assertEquals(1, made.size) }
    }

    @Test
    fun aStillPortraitOffersNoPause() {
        compose.setContent {
            SmartDialerTheme { PortraitPauseButton(Portrait(PersonId("ada")), playing = true, onToggle = {}) }
        }
        compose.onNodeWithContentDescription(text(R.string.calls_portrait_pause)).assertDoesNotExist()
    }
}
