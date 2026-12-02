package dev.smartdialer.feature.calls

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.LayoutDirection
import androidx.compose.ui.test.Locales
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performKeyPress
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.then
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.smartdialer.designsystem.SmartDialerTheme
import dev.smartdialer.domain.assistant.TypedFailure
import dev.smartdialer.domain.assistant.TypedStatus
import dev.smartdialer.domain.platform.SystemTimeSource
import dev.smartdialer.feature.calls.assistant.typedStatusText
import dev.smartdialer.feature.calls.recording.RecordingUi
import dev.smartdialer.feature.calls.state.AudioView
import dev.smartdialer.feature.calls.state.CallTitle
import dev.smartdialer.feature.calls.state.CallerView
import dev.smartdialer.feature.calls.state.CallsView
import dev.smartdialer.feature.calls.state.FrontControls
import dev.smartdialer.feature.calls.state.SimOption
import dev.smartdialer.feature.calls.ui.CallAppearance
import dev.smartdialer.feature.calls.ui.CallExtras
import dev.smartdialer.feature.calls.ui.CallScreens
import dev.smartdialer.feature.calls.ui.IncomingExtras
import dev.smartdialer.feature.calls.ui.LocalCallClock
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.SimId
import dev.smartdialer.ui.format.isolate
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The call screens with invented calls: what they say, what they ask, and accessibility checks. */
@RunWith(AndroidJUnit4::class)
class CallScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private val actions = RecordingActions()

    private val front = CallerView(CallId("a"), CallTitle.Number(PhoneNumber("5550134")), CallState.Active)
    private val ringing = front.copy(state = CallState.Ringing)
    private val held = CallerView(CallId("b"), CallTitle.Hidden, CallState.Holding)

    private fun text(id: Int) = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    /** Draws [view] at the phone's own text size, or at [fontScale] times the usual size when given. */
    private fun show(view: CallsView, keypad: Boolean = false, fontScale: Float? = null) {
        compose.setContent {
            if (fontScale == null) {
                Screens(view, keypad)
            } else {
                DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(fontScale)) { Screens(view, keypad) }
            }
        }
    }

    @Composable
    private fun Screens(view: CallsView, keypad: Boolean) {
        SmartDialerTheme {
            CompositionLocalProvider(LocalCallClock provides SystemTimeSource()) {
                CallScreens(view, actions, CallAppearance(), keypad, onKeypad = {})
            }
        }
    }

    private fun check() {
        compose.enableAccessibilityChecks()
        compose.onRoot().tryPerformAccessibilityChecks()
    }

    @Test
    fun unsupportedWordsUseTheAppsLanguageInARightToLeftLayout() {
        val words = TypedFailure.UnsupportedWords(listOf("ليلى", "uno", "tres"))
        compose.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.Locales(LocaleList("es-ES")) then
                    DeviceConfigurationOverride.LayoutDirection(LayoutDirection.Rtl),
            ) {
                Text(checkNotNull(typedStatusText(TypedStatus.Failed(words))))
            }
        }

        val expected = "No se dijo: la voz no puede decir ${isolate("ليلى")}, ${isolate("uno")} y ${isolate("tres")}"
        val message = compose.onNodeWithText(expected).assertIsDisplayed()
        assertEquals(LayoutDirection.Rtl, message.fetchSemanticsNode().layoutInfo.layoutDirection)
    }

    @Test
    fun aScreenReaderCanAnswerAndDeclineWithoutSwiping() {
        show(CallsView(front = ringing))
        val handle = compose.onNodeWithContentDescription(text(R.string.calls_incoming_swipe_description))
        handle.performSemanticsAction(SemanticsActions.OnClick)
        val decline = handle.fetchSemanticsNode().config[SemanticsActions.CustomActions].single()
        compose.runOnUiThread { decline.action() }
        assertEquals(listOf("answer a", "decline a"), actions.asked)
        check()
    }

    @Test
    fun aKeyLetGoWithoutBeingPressedOnTheHandleDoesNotAnswer() {
        show(CallsView(front = ringing))
        val handle = compose.onNodeWithContentDescription(text(R.string.calls_incoming_swipe_description))
        handle.requestFocus()
        // As when the press began before the screen appeared. performKeyInput refuses to let go of
        // a key it did not press, so the event is sent on its own.
        val release = android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_ENTER)
        handle.performKeyPress(KeyEvent(release))
        compose.runOnIdle { assertEquals(emptyList<String>(), actions.asked) }
        handle.performKeyInput { pressKey(Key.Enter) }
        compose.runOnIdle { assertEquals(listOf("answer a"), actions.asked) }
    }

    @Test
    fun aSwipeTheSystemTakesAwayDoesNotAnswer() {
        show(CallsView(front = ringing))
        val handle = compose.onNodeWithContentDescription(text(R.string.calls_incoming_swipe_description))
        handle.performTouchInput {
            down(center)
            repeat(20) { moveBy(Offset(width / 4f, 0f)) }
            cancel()
        }
        compose.runOnIdle { assertEquals(emptyList<String>(), actions.asked) }
    }

    @Test
    fun aRegisteredNumberIsNamedAsSuchOnTheRingingScreen() {
        val extras = CallExtras(incoming = IncomingExtras(signals = CallerSignals(registrySource = "registry.csv")))
        compose.setContent {
            SmartDialerTheme {
                CompositionLocalProvider(LocalCallClock provides SystemTimeSource()) {
                    CallScreens(CallsView(front = ringing), actions, CallAppearance(), false, {}, extras = extras)
                }
            }
        }
        compose.onNodeWithText("registry.csv", substring = true).performScrollTo().assertIsDisplayed()
        check()
    }

    @Test
    fun aRealCallSaysWhyRecordingIsUnavailable() {
        show(CallsView(front = front))
        compose.onNodeWithText(text(R.string.calls_control_record)).assertIsNotEnabled()
        compose.onNodeWithText(text(R.string.calls_recording_unavailable_detail))
            .performScrollTo()
            .assertIsDisplayed()
        val end = compose.onNodeWithText(text(R.string.calls_end))
        // End call stays in view without scrolling, except with large text, when nothing is pinned.
        val phone = InstrumentationRegistry.getInstrumentation().targetContext.resources.configuration
        if (phone.fontScale >= 1.5f) end.performScrollTo()
        end.assertIsDisplayed().performClick()
        assertEquals(listOf("end a"), actions.asked)
        check()
    }

    @Test
    fun recordingShowsThatTheNoticeIsBeingGiven() {
        show(CallsView(front = front, recording = RecordingUi.Telling))
        compose.onNodeWithText(text(R.string.calls_recording_telling_title)).assertIsDisplayed()
        check()
    }

    @Test
    fun theKeypadSendsKeysAndCanUnmute() {
        show(CallsView(front = front, audio = AudioView(muted = true)), keypad = true)
        compose.onNodeWithText("5").performScrollTo().performClick()
        compose.onNodeWithText(text(R.string.calls_muted_unmute)).performScrollTo().performClick()
        assertEquals(listOf("tone a 5", "mute"), actions.asked)
        check()
    }

    @Test
    fun twoCallsOfferResumeWhenTheFrontCallIsHeld() {
        show(
            CallsView(
                front = front.copy(state = CallState.Holding),
                others = listOf(held),
                controls = FrontControls(held = true, holdEnabled = true, canSwap = true),
            ),
        )
        compose.onNodeWithText(text(R.string.calls_swap)).performScrollTo().performClick()
        compose.onNodeWithText(text(R.string.calls_resume)).performScrollTo().performClick()
        assertEquals(listOf("swap a", "hold a"), actions.asked)
        check()
    }

    @Test
    fun aSimIsChosenForTheWaitingCall() {
        show(
            CallsView(
                front = front.copy(state = CallState.ChoosingSim),
                sims = listOf(SimOption(SimId("s"), "Work")),
            ),
        )
        compose.onNodeWithText("Work", substring = true).performClick()
        assertEquals(listOf("sim a s"), actions.asked)
        check()
    }

    @Test
    fun withLargeTextEveryRingingControlCanBeReached() {
        show(CallsView(front = ringing), fontScale = 2f)
        listOf(
            R.string.calls_incoming_screen,
            R.string.calls_incoming_take_message,
            R.string.calls_incoming_reply,
        ).forEach { compose.onNodeWithText(text(it)).performScrollTo().assertIsDisplayed() }
        compose.onNodeWithContentDescription(text(R.string.calls_incoming_swipe_description))
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun withLargeTextEndCallCanBeReached() {
        show(CallsView(front = front), fontScale = 2f)
        compose.onNodeWithText(text(R.string.calls_end)).performScrollTo().assertIsDisplayed()
        check()
    }
}
