package dev.smartdialer.feature.calls

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.smartdialer.designsystem.SmartDialerTheme
import dev.smartdialer.domain.platform.SystemTimeSource
import dev.smartdialer.domain.recording.ConsentReason
import dev.smartdialer.feature.calls.captions.CaptionsUi
import dev.smartdialer.feature.calls.state.CallTitle
import dev.smartdialer.feature.calls.state.CallerView
import dev.smartdialer.feature.calls.state.CallsView
import dev.smartdialer.feature.calls.ui.CallAppearance
import dev.smartdialer.feature.calls.ui.CallScreens
import dev.smartdialer.feature.calls.ui.CaptionsView
import dev.smartdialer.feature.calls.ui.LocalCallClock
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.GAP_LINE_PREFIX
import dev.smartdialer.model.LineId
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Duration

/** Live captions on the call screens: the switch, what they say and their words. */
@RunWith(AndroidJUnit4::class)
class CaptionsScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private val actions = RecordingActions()
    private val id = CallId("a")
    private val front = CallerView(id, CallTitle.Number(PhoneNumber("5550134")), CallState.Active)
    private val words = MutableStateFlow<Map<CallId, LiveCallWords>>(emptyMap())
    private val ui = mutableStateOf<CaptionsUi>(CaptionsUi.Off)
    private var toggled = 0

    private fun text(id: Int, vararg values: Any) =
        InstrumentationRegistry.getInstrumentation().targetContext.getString(id, *values)

    private fun line(id: String, words: String, speaker: Speaker = Speaker.Them) =
        TranscriptLine(LineId(id), Duration.ZERO, speaker, words)

    private fun show(view: CallsView = CallsView(front = front), keypad: Boolean = false, fontScale: Float? = null) {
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
                val captions = CaptionsView(ui.value, words) { toggled++ }
                CallScreens(view, actions, CallAppearance(), keypad, onKeypad = {}, captions = captions)
            }
        }
    }

    private fun check() {
        compose.enableAccessibilityChecks()
        compose.onRoot().tryPerformAccessibilityChecks()
    }

    private fun switch() = compose.onNodeWithText(text(R.string.calls_captions))

    private fun shown(words: String) = compose.onNodeWithText(words, substring = true).performScrollTo()

    @Test
    fun theSwitchTurnsCaptionsOn() {
        show()
        switch().performScrollTo().assertIsOff().performClick()
        assertEquals(1, toggled)
        compose.onNodeWithText(text(R.string.calls_captions_title)).assertDoesNotExist()
        check()
    }

    @Test
    fun captionsSayThatNothingIsKeptAndShowTheWords() {
        ui.value = CaptionsUi.On(recording = false, noticeGiven = true)
        words.value = mapOf(id to LiveCallWords(listOf(line("live-1", "Can you hear me"))))
        show()
        switch().performScrollTo().assertIsOn()
        shown(text(R.string.calls_captions_on_notice)).assertIsDisplayed()
        shown(text(R.string.calls_captions_keep_nothing)).assertIsDisplayed()
        shown("Can you hear me").assertIsDisplayed()
        check()

        // They stay, and follow the call.
        words.value = mapOf(
            id to LiveCallWords(listOf(line("live-1", "Can you hear me"), line("live-2", "I will be late"))),
        )
        shown("I will be late").assertIsDisplayed()
    }

    @Test
    fun aScreenReaderHearsEachFinishedLine() {
        ui.value = CaptionsUi.On(recording = false, noticeGiven = true)
        val lines = listOf(line("live-1", "First"), line("live-2", "Seco"))
        words.value = mapOf(id to LiveCallWords(lines, unfinished = setOf(LineId("live-2"))))
        show()
        val caller = text(R.string.calls_transcript_caller)
        val said = text(R.string.calls_captions_line, caller, "First")
        // The number is no name, so the line is the caller's.
        compose.onNodeWithContentDescription(said, substring = true).assert(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion),
        )
        compose.onNodeWithContentDescription("Seco", substring = true).assertDoesNotExist()
    }

    @Test
    fun missedSpeechIsSaidWhereItWas() {
        ui.value = CaptionsUi.On(recording = false, noticeGiven = false)
        val missed = text(R.string.calls_captions_no_words)
        words.value = mapOf(id to LiveCallWords(listOf(line("${GAP_LINE_PREFIX}1", "[$missed]"))))
        show()
        shown("[$missed]").assertIsDisplayed()
        check()
    }

    @Test
    fun captionsSayWhyTheyCannotBeUsed() {
        ui.value = CaptionsUi.Blocked(ConsentReason.CannotSpeakNotice)
        show()
        shown(text(R.string.calls_recording_why_cannot_speak)).assertIsDisplayed()
        shown(text(R.string.calls_captions_keep_nothing)).assertIsDisplayed()
        check()

        ui.value = CaptionsUi.Telling
        shown(text(R.string.calls_captions_telling)).assertIsDisplayed()
        ui.value = CaptionsUi.On(recording = true, noticeGiven = true)
        shown(text(R.string.calls_captions_saved)).assertIsDisplayed()
    }

    @Test
    fun captionsStayOnTheKeypad() {
        ui.value = CaptionsUi.On(recording = false, noticeGiven = true)
        words.value = mapOf(id to LiveCallWords(listOf(line("live-1", "Press one"))))
        show(keypad = true)
        shown("Press one").assertIsDisplayed()
        check()
    }

    @Test
    fun captionsStayWithASecondCall() {
        ui.value = CaptionsUi.On(recording = false, noticeGiven = true)
        words.value = mapOf(id to LiveCallWords(listOf(line("live-1", "One moment"))))
        show(CallsView(front = front, others = listOf(CallerView(CallId("b"), CallTitle.Hidden, CallState.Holding))))
        shown("One moment").assertIsDisplayed()
        switch().performScrollTo().assertIsOn().performClick()
        assertEquals(1, toggled)
        check()
    }

    @Test
    fun withLargeTextTheSwitchAndTheWordsCanBeReached() {
        ui.value = CaptionsUi.On(recording = false, noticeGiven = true)
        words.value = mapOf(id to LiveCallWords(listOf(line("live-1", "Can you hear me"))))
        show(fontScale = 2f)
        shown("Can you hear me").assertIsDisplayed()
        switch().performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(text(R.string.calls_end)).performScrollTo().assertIsDisplayed()
    }
}
