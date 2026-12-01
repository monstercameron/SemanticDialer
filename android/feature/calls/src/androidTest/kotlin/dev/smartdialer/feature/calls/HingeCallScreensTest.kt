package dev.smartdialer.feature.calls

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.LayoutDirection
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.then
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.smartdialer.designsystem.SmartDialerTheme
import dev.smartdialer.domain.platform.SystemTimeSource
import dev.smartdialer.feature.calls.preview.LiveTranscript
import dev.smartdialer.feature.calls.preview.LiveTranscriptScreen
import dev.smartdialer.feature.calls.recording.RecordingUi
import dev.smartdialer.feature.calls.state.CallTitle
import dev.smartdialer.feature.calls.state.CallerView
import dev.smartdialer.feature.calls.state.CallsView
import dev.smartdialer.feature.calls.state.FrontControls
import dev.smartdialer.feature.calls.state.SimOption
import dev.smartdialer.feature.calls.ui.CallAppearance
import dev.smartdialer.feature.calls.ui.CallScreens
import dev.smartdialer.feature.calls.ui.LocalCallClock
import dev.smartdialer.model.AnswerStyle
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.SimId
import dev.smartdialer.ui.fold.Hinge
import dev.smartdialer.ui.fold.LocalHinge
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The call screens on a window with an invented hinge: nothing to read or press lies on it. */
@RunWith(AndroidJUnit4::class)
class HingeCallScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private val actions = RecordingActions()

    private val front = CallerView(CallId("a"), CallTitle.Number(PhoneNumber("5550134")), CallState.Active)
    private val ringing = CallsView(front = front.copy(state = CallState.Ringing))
    private val inCall = CallsView(front = front)
    private val twoCalls = CallsView(
        front = front,
        others = listOf(CallerView(CallId("b"), CallTitle.Hidden, CallState.Holding)),
        controls = FrontControls(holdEnabled = true, canSwap = true),
    )
    private val choosingSim = CallsView(
        front = front.copy(state = CallState.ChoosingSim),
        sims = listOf(SimOption(SimId("s"), "Work")),
    )

    /** The hinge that was injected, in window pixels. */
    private var injected: Hinge? = null

    private fun text(id: Int) = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    /** Draws [content] as large as an unfolded phone, with a hinge through its middle. */
    private fun show(
        vertical: Boolean,
        thickness: Dp = 0.dp,
        direction: LayoutDirection = LayoutDirection.Ltr,
        fontScale: Float = 1f,
        content: @Composable () -> Unit,
    ) {
        compose.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(800.dp, 840.dp)) then
                    DeviceConfigurationOverride.LayoutDirection(direction) then
                    DeviceConfigurationOverride.FontScale(fontScale),
            ) {
                SmartDialerTheme {
                    Folded(vertical, thickness) {
                        CompositionLocalProvider(LocalCallClock provides SystemTimeSource(), content = content)
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @Composable
    private fun Folded(vertical: Boolean, thickness: Dp, content: @Composable () -> Unit) {
        var hinge by remember { mutableStateOf<Hinge?>(null) }
        val half = with(LocalDensity.current) { thickness.roundToPx() / 2 }
        val tracking = Modifier.onGloballyPositioned {
            val area = IntRect(it.positionInWindow().round(), it.size)
            val middle = area.center
            val bounds = if (vertical) {
                IntRect(middle.x - half, area.top, middle.x + half, area.bottom)
            } else {
                IntRect(area.left, middle.y - half, area.right, middle.y + half)
            }
            hinge = Hinge(bounds, vertical)
            injected = hinge
        }
        Box(Modifier.fillMaxSize().then(tracking), propagateMinConstraints = true) {
            CompositionLocalProvider(LocalHinge provides hinge, content = content)
        }
    }

    @Composable
    private fun Screens(view: CallsView, keypad: Boolean = false, style: AnswerStyle = AnswerStyle.Swipe) {
        CallScreens(view, actions, CallAppearance(style), keypad, onKeypad = {})
    }

    private fun assertNothingOnTheHinge() {
        val hinge = checkNotNull(injected)
        val readOrPressed = SemanticsMatcher("text or control") {
            val config = it.config
            SemanticsProperties.Text in config || SemanticsProperties.ContentDescription in config ||
                SemanticsProperties.EditableText in config || SemanticsActions.OnClick in config
        }
        val nodes = compose.onAllNodes(readOrPressed, useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue(nodes.isNotEmpty())
        nodes.forEach { node ->
            val place = node.boundsInWindow
            assertTrue("${node.config} lies on the hinge at $place", !place.isOn(hinge))
        }
    }

    /** What is scrolled out of sight has no size and lies nowhere. */
    private fun Rect.isOn(hinge: Hinge): Boolean = width > 0 && height > 0 &&
        left < hinge.bounds.right && right > hinge.bounds.left &&
        top < hinge.bounds.bottom && bottom > hinge.bounds.top

    /** The middle of the node that reads [label]. */
    private fun middleOf(label: String) = compose.onNodeWithText(label).fetchSemanticsNode().boundsInWindow.center

    @Test
    fun heldLikeABookTheCallerAndEndCallAreOnOppositeSides() {
        show(vertical = true, content = { Screens(inCall) })
        assertNothingOnTheHinge()
        val x = checkNotNull(injected).bounds.left
        assertTrue(middleOf(text(R.string.calls_control_record)).x > x)
        assertTrue(middleOf(text(R.string.calls_end)).x > x)
    }

    @Test
    fun rightToLeftTheControlsAreOnTheLeft() {
        show(vertical = true, direction = LayoutDirection.Rtl, content = { Screens(inCall) })
        assertNothingOnTheHinge()
        assertTrue(middleOf(text(R.string.calls_end)).x < checkNotNull(injected).bounds.left)
    }

    @Test
    fun standingHalfOpenTheControlsAreBelowTheHinge() {
        show(vertical = false, thickness = 24.dp, content = { Screens(inCall) })
        assertNothingOnTheHinge()
        assertTrue(middleOf(text(R.string.calls_end)).y > checkNotNull(injected).bounds.bottom)
    }

    @Test
    fun aRingingCallKeepsOffAHingeThatHidesPartOfTheScreen() {
        show(vertical = true, thickness = 32.dp, content = { Screens(ringing, style = AnswerStyle.Tap) })
        assertNothingOnTheHinge()
        compose.onNodeWithText(text(R.string.calls_incoming_answer)).assertIsDisplayed()
    }

    @Test
    fun aRingingCallKeepsOffAHorizontalHinge() {
        show(vertical = false, content = { Screens(ringing) })
        assertNothingOnTheHinge()
        compose.onNodeWithText(text(R.string.calls_incoming_reply)).assertIsDisplayed()
    }

    @Test
    fun theKeypadKeepsOffAHorizontalHinge() {
        show(vertical = false, content = { Screens(inCall, keypad = true) })
        assertNothingOnTheHinge()
        compose.onNodeWithText("5").performScrollTo().assertIsDisplayed()
        assertNothingOnTheHinge()
    }

    @Test
    fun theKeypadKeepsOffAVerticalHinge() {
        show(vertical = true, direction = LayoutDirection.Rtl, content = { Screens(inCall, keypad = true) })
        assertNothingOnTheHinge()
    }

    @Test
    fun twoCallsKeepOffAVerticalHinge() {
        show(vertical = true, content = { Screens(twoCalls) })
        assertNothingOnTheHinge()
    }

    @Test
    fun choosingASimKeepsToOneSide() {
        show(vertical = true, content = { Screens(choosingSim) })
        assertNothingOnTheHinge()
        compose.onNodeWithText("Work", substring = true).assertIsDisplayed()
    }

    @Test
    fun withLargeTextEndCallIsReachedBelowTheHinge() {
        show(vertical = false, fontScale = 2f, content = { Screens(inCall) })
        assertNothingOnTheHinge()
        compose.onNodeWithText(text(R.string.calls_end)).performScrollTo().assertIsDisplayed()
        assertNothingOnTheHinge()
    }

    @Test
    fun withLargeTextRightToLeftARingingCallKeepsOffTheHinge() {
        show(vertical = true, direction = LayoutDirection.Rtl, fontScale = 2f, content = { Screens(ringing) })
        assertNothingOnTheHinge()
        compose.onNodeWithText(text(R.string.calls_incoming_reply)).performScrollTo().assertIsDisplayed()
        assertNothingOnTheHinge()
    }

    private val transcript = LiveTranscript(
        caller = front,
        recording = RecordingUi.Unavailable,
        heard = emptyList(),
        typed = emptyList(),
        draft = "",
        onDraft = {},
        onSpeak = {},
        onBack = {},
        onEnd = {},
    )

    @Test
    fun theTranscriptKeepsOffAVerticalHinge() {
        show(vertical = true) { LiveTranscriptScreen(transcript) }
        assertNothingOnTheHinge()
    }

    @Test
    fun theTranscriptKeepsOffAHorizontalHinge() {
        show(vertical = false) { LiveTranscriptScreen(transcript) }
        assertNothingOnTheHinge()
    }
}
