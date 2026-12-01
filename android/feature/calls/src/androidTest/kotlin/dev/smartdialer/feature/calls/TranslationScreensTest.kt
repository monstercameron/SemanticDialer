package dev.smartdialer.feature.calls

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.smartdialer.designsystem.SmartDialerTheme
import dev.smartdialer.domain.platform.SystemTimeSource
import dev.smartdialer.domain.translation.CallTranslation
import dev.smartdialer.domain.translation.Language
import dev.smartdialer.domain.translation.LanguagePair
import dev.smartdialer.domain.translation.ReplyTranslation
import dev.smartdialer.domain.translation.Translation
import dev.smartdialer.domain.translation.TranslationStatus
import dev.smartdialer.feature.calls.captions.CaptionsUi
import dev.smartdialer.feature.calls.state.CallTitle
import dev.smartdialer.feature.calls.state.CallerView
import dev.smartdialer.feature.calls.state.CallsView
import dev.smartdialer.feature.calls.ui.CallAppearance
import dev.smartdialer.feature.calls.ui.CallScreens
import dev.smartdialer.feature.calls.ui.CaptionsView
import dev.smartdialer.feature.calls.ui.LocalCallClock
import dev.smartdialer.feature.calls.ui.ReplySpeech
import dev.smartdialer.feature.calls.ui.TranslationReplyScreen
import dev.smartdialer.feature.calls.ui.TranslationView
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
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

/** Live translation: under the captions, and the page for a typed reply. */
@RunWith(AndroidJUnit4::class)
class TranslationScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private val id = CallId("a")
    private val front = CallerView(id, CallTitle.Number(PhoneNumber("5550134")), CallState.Active)
    private val toSpanish = LanguagePair(Language.English, Language.Spanish)
    private val toEnglish = LanguagePair(Language.Spanish, Language.English)

    private fun text(id: Int, vararg values: Any) =
        InstrumentationRegistry.getInstrumentation().targetContext.getString(id, *values)

    private fun shown(words: String) = compose.onNodeWithText(words, substring = true).performScrollTo()

    private fun check() {
        compose.enableAccessibilityChecks()
        compose.onRoot().tryPerformAccessibilityChecks()
    }

    @Test
    fun theOriginalAndItsTranslationStandTogether() {
        val line = TranscriptLine(LineId("1"), Duration.ZERO, Speaker.Them, "Can you hear me")
        val words = MutableStateFlow(mapOf(id to LiveCallWords(listOf(line))))
        val state = mutableStateOf(
            CallTranslation(toSpanish, TranslationStatus.Ready, mapOf(line.id to Translation.Pending)),
        )
        var chosen: LanguagePair? = toSpanish
        compose.setContent {
            SmartDialerTheme {
                CompositionLocalProvider(LocalCallClock provides SystemTimeSource()) {
                    val view = TranslationView(listOf(toSpanish, toEnglish), state.value, { chosen = it }, {})
                    val captions = CaptionsView(
                        CaptionsUi.On(recording = false, noticeGiven = true),
                        words,
                        onToggle = {},
                        translation = view,
                    )
                    CallScreens(
                        CallsView(front = front),
                        RecordingActions(),
                        CallAppearance(),
                        keypad = false,
                        onKeypad = {},
                        captions = captions,
                    )
                }
            }
        }
        shown("Can you hear me").assertIsDisplayed()
        shown(text(R.string.calls_translation_pending)).assertIsDisplayed()
        state.value = state.value.copy(lines = mapOf(line.id to Translation.Done("¿Me oyes?")))
        shown("¿Me oyes?").assertIsDisplayed()
        shown(text(R.string.calls_translation_keep_nothing)).assertIsDisplayed()
        check()
        state.value = state.value.copy(lines = mapOf(line.id to Translation.Skipped))
        shown(text(R.string.calls_translation_skipped)).assertIsDisplayed()
        shown(text(R.string.calls_translation_off)).performClick()
        assertEquals(null, chosen)
    }

    @Test
    fun aReplyInALanguageTheVoiceCannotSaySaysSo() {
        val reply = ReplyTranslation("One moment", Translation.Done("Un momento"))
        val translation = CallTranslation(toEnglish, TranslationStatus.Ready, reply = reply, translatesHeard = false)
        compose.setContent {
            SmartDialerTheme {
                TranslationReplyScreen(
                    front,
                    translation,
                    ReplySpeech(refusal = null, status = null, onSpeak = {}, onStop = {}),
                    onTranslate = { true },
                    onBack = {},
                    onEnd = {},
                )
            }
        }
        shown("Un momento").assertIsDisplayed()
        shown(text(R.string.calls_translation_cannot_speak)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.calls_translation_speak)).assertDoesNotExist()
        check()
    }
}
