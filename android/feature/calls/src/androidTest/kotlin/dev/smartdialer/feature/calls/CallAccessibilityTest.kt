package dev.smartdialer.feature.calls

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.smartdialer.designsystem.SmartDialerTheme
import dev.smartdialer.designsystem.ThemeMode
import dev.smartdialer.designsystem.ThemeSettings
import dev.smartdialer.domain.platform.SystemTimeSource
import dev.smartdialer.feature.calls.recording.RecordingUi
import dev.smartdialer.feature.calls.state.CallTitle
import dev.smartdialer.feature.calls.state.CallerView
import dev.smartdialer.feature.calls.state.CallsView
import dev.smartdialer.feature.calls.state.SimOption
import dev.smartdialer.feature.calls.ui.CallAppearance
import dev.smartdialer.feature.calls.ui.CallScreens
import dev.smartdialer.feature.calls.ui.LocalCallClock
import dev.smartdialer.feature.calls.ui.TextScreen
import dev.smartdialer.model.AnswerStyle
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RttLine
import dev.smartdialer.model.RttSession
import dev.smartdialer.model.SimId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant

/**
 * Targets, contrast, announcements and text size across the call screens, and real-time text on
 * them. Calls are invented.
 */
@RunWith(AndroidJUnit4::class)
class CallAccessibilityTest {
    @get:Rule
    val compose = createComposeRule()

    private val actions = RecordingActions()

    private val front = CallerView(CallId("a"), CallTitle.Number(PhoneNumber("5550134")), CallState.Active)
    private val held = CallerView(CallId("b"), CallTitle.Hidden, CallState.Holding)

    private var view by mutableStateOf(CallsView(front = front))
    private var keypad by mutableStateOf(false)
    private var style by mutableStateOf(AnswerStyle.Swipe)

    private fun text(id: Int) = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    @Composable
    private fun Themed(mode: ThemeMode = ThemeMode.System, content: @Composable () -> Unit) {
        SmartDialerTheme(ThemeSettings(mode = mode)) {
            CompositionLocalProvider(LocalCallClock provides SystemTimeSource(), content = content)
        }
    }

    private fun showCalls(mode: ThemeMode = ThemeMode.System) {
        compose.setContent {
            Themed(mode) { CallScreens(view, actions, CallAppearance(style), keypad, onKeypad = {}) }
        }
    }

    private fun showText(session: () -> RttSession, fontScale: Float = 1f) {
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(fontScale)) {
                Themed { TextScreen(front, session(), actions, onBack = {}) }
            }
        }
    }

    /** Every call page there is, with real-time text offered where it can be. */
    private val pages: List<() -> Unit> = listOf(
        { view = CallsView(front = front.copy(state = CallState.Ringing)) },
        { style = AnswerStyle.Tap },
        { view = CallsView(front = front, rtt = RttSession(canRequest = true)) },
        { view = CallsView(front = front, rtt = RttSession(request = 1)) },
        { view = CallsView(front = front, recording = RecordingUi.On(noticeGiven = true)) },
        { view = CallsView(front = front, others = listOf(held), rtt = RttSession(active = true)) },
        {
            val waiting = front.copy(state = CallState.ChoosingSim)
            view = CallsView(front = waiting, sims = listOf(SimOption(SimId("s"), "A")))
        },
        {
            view = CallsView(front = front)
            keypad = true
        },
    )

    private val pressable = SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)

    private fun assertTargetsAreLargeEnough() {
        val nodes = compose.onAllNodes(pressable).fetchSemanticsNodes()
        assertTrue(nodes.isNotEmpty())
        val small = nodes.filter { it.isSmallTarget() }
        assertEquals(emptyList<String>(), small.map { it.config.toString() })
    }

    // What can be touched, which Compose may make larger than what is drawn.
    private fun SemanticsNode.isSmallTarget(): Boolean = with(layoutInfo.density) {
        val touch = touchBoundsInRoot
        // Half a pixel of rounding is allowed.
        val least = 48 * density - 0.5f
        // A node scrolled partly out of view reports only what shows.
        val cut = boundsInRoot.width < size.width || boundsInRoot.height < size.height
        !cut && (touch.width < least || touch.height < least)
    }

    @Test
    fun everyCallPageHasLargeTargets() {
        showCalls()
        for (page in pages) {
            compose.runOnIdle(page)
            compose.waitForIdle()
            assertTargetsAreLargeEnough()
        }
    }

    private fun checkEveryPage(mode: ThemeMode) {
        showCalls(mode)
        compose.enableAccessibilityChecks()
        for (page in pages) {
            compose.runOnIdle(page)
            compose.waitForIdle()
            compose.onRoot().tryPerformAccessibilityChecks()
        }
    }

    @Test
    fun everyCallPagePassesTheChecksInLightColors() = checkEveryPage(ThemeMode.Light)

    @Test
    fun everyCallPagePassesTheChecksInDarkColors() = checkEveryPage(ThemeMode.Dark)

    private fun announced(): List<String> = compose
        .onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion))
        .fetchSemanticsNodes()
        .flatMap { node ->
            node.config.getOrNull(SemanticsProperties.ContentDescription)
                ?: node.config.getOrNull(SemanticsProperties.Text)?.map { it.text }
                ?: emptyList()
        }
        .filter { it.isNotEmpty() }

    @Test
    fun aRunningTimerIsNeverAnnounced() {
        view = CallsView(
            front = front.copy(connectedAt = Instant.now().minusSeconds(61)),
            recording = RecordingUi.On(noticeGiven = true),
        )
        showCalls()
        compose.waitForIdle()
        val before = announced()
        compose.mainClock.advanceTimeBy(5_000)
        compose.waitForIdle()
        assertEquals(before, announced())
    }

    @Test
    fun changesOfTheCallAndOfRecordingAreAnnounced() {
        showCalls()
        fun heard(id: Int) = announced().any { text(id) in it }
        assertTrue(heard(R.string.calls_status_active))

        view = CallsView(front = front.copy(state = CallState.Holding))
        compose.waitForIdle()
        assertTrue(heard(R.string.calls_status_on_hold))

        // Recording stops while the keypad hides its card.
        keypad = true
        view = CallsView(front = front, recording = RecordingUi.Stopped(hadRecorded = true))
        compose.waitForIdle()
        assertTrue(heard(R.string.calls_recording_stopped_title))

        // A second call arriving is said as well.
        view = CallsView(front = held.copy(state = CallState.Ringing), others = listOf(front))
        compose.waitForIdle()
        assertTrue(heard(R.string.calls_status_incoming))
    }

    @Test
    fun textCanBeAskedForAcceptedAndDeclined() {
        view = CallsView(front = front, rtt = RttSession(canRequest = true))
        showCalls()
        compose.onNodeWithText(text(R.string.calls_text_start)).performScrollTo().performClick()
        view = CallsView(front = front, rtt = RttSession(request = 2))
        compose.onNodeWithText(text(R.string.calls_text_accept)).performScrollTo().performClick()
        compose.onNodeWithText(text(R.string.calls_text_decline)).performScrollTo().performClick()
        assertEquals(listOf("text request a", "text answer a true", "text answer a false"), actions.asked)
    }

    @Test
    fun whyTextCannotBeAskedForIsSaid() {
        view = CallsView(front = front, rtt = RttSession(otherSideMissing = true))
        showCalls()
        compose.onNodeWithText(text(R.string.calls_text_other_side)).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun typingIsSentAsItIsMadeAndALineCanBeEnded() {
        showText({ RttSession(active = true) })
        val field = compose.onNodeWithText(text(R.string.calls_text_field))
        field.performTextInput("Hi")
        field.performImeAction()
        assertEquals(listOf("text type a Hi", "text type a \n"), actions.asked)
    }

    @Test
    fun theOtherSidesTextIsShownAndSaidAfterAPause() {
        var session by mutableStateOf(RttSession(active = true))
        showText({ session })
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        session = session.copy(lines = listOf(RttLine(1, mine = false, text = "Running late")))
        compose.mainClock.advanceTimeBy(100)
        assertTrue(announced().none { "Running late" in it })
        compose.mainClock.advanceTimeBy(2_000)
        assertTrue(announced().any { "Running late" in it })
        compose.onNodeWithText("Running late").assertIsDisplayed()
    }

    @Test
    fun theTextPagePassesTheChecks() {
        val lines = listOf(RttLine(1, false, "Hello", open = false), RttLine(2, true, "Hi"))
        showText({ RttSession(active = true, canStop = true, lines = lines) })
        compose.waitForIdle()
        assertTargetsAreLargeEnough()
        compose.enableAccessibilityChecks()
        compose.onRoot().tryPerformAccessibilityChecks()
        compose.onNodeWithContentDescription(text(R.string.calls_text_back_description)).assertIsDisplayed()
    }

    @Test
    fun withLargeTextEveryPartOfTheTextPageCanBeReached() {
        showText({ RttSession(active = true, canStop = true) }, fontScale = 2f)
        listOf(R.string.calls_text_field, R.string.calls_text_stop, R.string.calls_text_new_line)
            .forEach { compose.onNodeWithText(text(it)).performScrollTo().assertIsDisplayed() }
    }

    @Test
    fun theCallerAndTheControlsAreEachReadThrough() {
        showCalls()
        val groups = compose
            .onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.IsTraversalGroup, true))
            .fetchSemanticsNodes()
        assertTrue(groups.size >= 2)
    }
}
