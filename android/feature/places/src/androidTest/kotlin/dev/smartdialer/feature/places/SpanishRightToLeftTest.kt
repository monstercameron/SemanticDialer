package dev.smartdialer.feature.places

import android.content.res.Configuration
import android.view.ContextThemeWrapper
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.LayoutDirection
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.smartdialer.domain.recording.RecordingRegions
import dev.smartdialer.model.RegionCode
import dev.smartdialer.ui.nav.Destination
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale
import dev.smartdialer.ui.R as UiR

/**
 * The recording rules in Spanish, laid out right to left: region names and summaries, the choices
 * about the notice, dates and where each summary is from.
 */
@RunWith(AndroidJUnit4::class)
class SpanishRightToLeftTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val radio = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)

    private val locale = Locale.forLanguageTag("es-ES")

    private val spanish = InstrumentationRegistry.getInstrumentation().targetContext.let { context ->
        val configuration = Configuration(context.resources.configuration)
        configuration.setLocale(locale)
        context.createConfigurationContext(configuration)
    }

    private fun spanish(id: Int, vararg values: Any): String = spanish.getString(id, *values)

    @Before
    fun show() {
        val harness = PageHarness()
        val navigator = harness.navigator(Destination.RecordingRules())
        val activity = compose.activity
        compose.runOnUiThread {
            // The popup takes its context from the host view. Give that view Spanish resources.
            val context = ContextThemeWrapper(activity, 0).apply {
                applyOverrideConfiguration(Configuration().apply { setLocale(locale) })
            }
            activity.setContentView(
                ComposeView(context).apply {
                    setContent {
                        DeviceConfigurationOverride(DeviceConfigurationOverride.LayoutDirection(LayoutDirection.Rtl)) {
                            harness.Page(navigator)
                        }
                    }
                },
            )
        }
    }

    private fun shown(text: String): SemanticsNodeInteraction =
        compose.onNodeWithText(text, substring = true).performScrollTo().assertIsDisplayed()

    /** Searches the list for [name] and opens that region. */
    private fun open(name: String) {
        // The field keeps what was typed, so it is found by what it can do, not by its hint.
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText))
            .performScrollTo()
            .performTextReplacement(name)
        compose.onNode(hasText(name) and SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription))
            .performScrollTo()
            .performClick()
    }

    @Test
    fun theDateTheSummariesWereReadIsWrittenInSpanish() {
        val banner = shown("1 de diciembre de 2026").fetchSemanticsNode()
        assertEquals(LayoutDirection.Rtl, banner.layoutInfo.layoutDirection)
    }

    @Test
    fun theChoicesAboutTheNoticeAreInSpanish() {
        compose.onNodeWithText(spanish(R.string.places_rules_choice_everyone)).performScrollTo().performClick()
        compose.onNode(
            radio and hasText(spanish(R.string.places_rules_action_announce)),
        ).assertIsDisplayed()
        compose.onNode(
            radio and hasText(spanish(R.string.places_rules_action_off)),
        ).assertIsDisplayed()
        compose.onNode(radio and hasText(spanish(R.string.places_rules_action_quiet))).assertDoesNotExist()
    }

    @Test
    fun aRegionHasASpanishNameSummaryAndSource() {
        open("Alemania")
        shown(spanish(UiR.string.ui_region_note_criminal_offence))
        shown(spanish(R.string.places_rules_region_translated))
        // The source says no date of its own, so the month it was read is given.
        shown("página leída diciembre de 2026")
        shown(source("DE"))
        // The notice stands at the top of the page and again under the region.
        compose.onAllNodesWithText(spanish(R.string.places_rules_not_advice), substring = true).onLast()
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun aDatedSourceIsNamedWithItsMonthInSpanish() {
        open("Hawái")
        shown(spanish(UiR.string.ui_region_note_private_places))
        shown("mayo de 2020")
        shown(source("US-HI"))
    }

    private fun source(code: String): String = requireNotNull(RecordingRegions.byCode(RegionCode(code))).sourceUrl
}
