package dev.smartdialer.feature.places

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertAll
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.Page
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import dev.smartdialer.ui.R as UiR

/** The pages with fake data: what they say, what they do and Google's accessibility checks. */
@RunWith(AndroidJUnit4::class)
class PlacesPagesTest {
    @get:Rule
    val compose = createComposeRule()

    private val radio = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)

    private fun show(harness: PageHarness, destination: Destination) = harness.navigator(destination).also {
        compose.setContent { harness.Page(it) }
        compose.enableAccessibilityChecks()
    }

    private fun checkAccessibility() = compose.onRoot().tryPerformAccessibilityChecks()

    @Test
    fun theListShowsPlacesAndOpensOne() {
        val harness = PageHarness()
        runBlocking { harness.data.places.save(studio) }
        val navigator = show(harness, Destination.Plain(Page.Places))
        compose.onNodeWithText(text(R.string.places_list_here_simulated)).assertIsDisplayed()
        checkAccessibility()
        // The tag is the user's own words, so the page isolates their direction.
        compose.onNodeWithText(text(R.string.places_list_summary_tag, "⁨Work⁩"), substring = true)
            .performClick()
        assertEquals(Destination.PlaceEditor(studio.id), navigator.route.destination)
    }

    @Test
    fun theChosenPlaceIsASelectedRadioChoice() {
        val harness = PageHarness()
        show(harness, Destination.Plain(Page.Places))
        compose.onNode(radio and hasText(text(R.string.places_location_unavailable))).assertIsSelected()
    }

    @Test
    fun theEditorSavesWhatWasTyped() {
        val harness = PageHarness()
        val navigator = show(harness, Destination.PlaceEditor())
        compose.onNodeWithText(text(R.string.places_editor_name_needed)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription(text(R.string.places_editor_name_description))
            .performScrollTo()
            .performTextInput("Library")
        checkAccessibility()
        compose.onNodeWithText(text(R.string.places_editor_save)).performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(listOf("Library"), runBlocking { harness.data.places.places().first() }.map { it.name })
        assertEquals(Page.Places, navigator.current)
    }

    @Test
    fun theRadiusSliderIsNamedSpokenAndBigEnough() {
        show(PageHarness(), Destination.PlaceEditor())
        val slider = compose.onNodeWithContentDescription(text(R.string.places_editor_radius_description))
        slider.performScrollTo().assertHeightIsAtLeast(48.dp)
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(500f) }
        slider.assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription))
        compose.onNodeWithContentDescription(text(R.string.places_kind_other)).assertIsSelected()
        checkAccessibility()
    }

    @Test
    fun theDraftSurvivesRecreation() {
        val harness = PageHarness()
        val navigator = harness.navigator(Destination.PlaceEditor())
        val restoration = StateRestorationTester(compose)
        restoration.setContent { harness.Page(navigator) }
        compose.onNodeWithContentDescription(text(R.string.places_editor_name_description))
            .performScrollTo()
            .performTextInput("Half typed")
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Half typed").assertExists()
    }

    @Test
    fun theRegionPickerSearches() {
        show(PageHarness(), Destination.PlaceEditor())
        val unknown = text(R.string.places_picker_not_known)
        compose.onNodeWithContentDescription(text(R.string.places_editor_region_description, unknown))
            .performScrollTo()
            .performClick()
        compose.onNodeWithText(text(R.string.places_search_placeholder)).performTextInput("germ")
        compose.onNodeWithText("Germany").assertIsDisplayed()
        compose.onAllNodes(radio).assertCountEquals(2 + 8) // Not known, Germany and the icons.
    }

    @Test
    fun theNoticeCannotBeTurnedOffWhereEveryoneMustConsent() {
        show(PageHarness(), Destination.RecordingRules())
        compose.onNodeWithText(text(R.string.places_rules_not_advice).substringBefore('.'), substring = true)
            .assertIsDisplayed()
        checkAccessibility()
        compose.onNodeWithText(text(R.string.places_rules_choice_everyone)).performScrollTo().performClick()
        // The menu offers these two and nothing else. The one-party row behind it may still say
        // "Record without a notice", which is its own saved choice.
        compose.onAllNodes(radio).assertCountEquals(2)
        compose.onNode(radio and hasText(text(R.string.places_rules_action_announce))).assertIsDisplayed()
        compose.onNode(radio and hasText(text(R.string.places_rules_action_off))).assertIsDisplayed()
        val quiet = text(R.string.places_rules_action_quiet)
        compose.onNode(radio and hasText(quiet)).assertDoesNotExist()
        compose.onAllNodes(hasText(quiet))
            .assertCountEquals(1)
            .assertAll(hasText(text(R.string.places_rules_choice_one_party)))
    }

    @Test
    fun australiaIsShownAsAlwaysOff() {
        show(PageHarness(), Destination.RecordingRules())
        compose.onNodeWithText(text(R.string.places_search_placeholder)).performScrollTo().performTextInput("austra")
        compose.onNodeWithText(text(R.string.places_rules_region_off)).performScrollTo().performClick()
        compose.onNodeWithText(text(R.string.places_rules_region_off_detail)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(text(R.string.places_rules_region_stricter)).assertDoesNotExist()
        checkAccessibility()
    }

    @Test
    fun aRealPageThatIsNotEnabledSaysSoAndOffersTheSample() {
        val harness = PageHarness(DataOrigin.Real)
        val navigator = show(harness, Destination.Plain(Page.Places))
        compose.onNodeWithText(text(R.string.places_list_add)).assertDoesNotExist()
        checkAccessibility()
        compose.onNodeWithText(text(UiR.string.ui_action_see_sample)).performClick()
        assertEquals(DataOrigin.Sample, navigator.route.origin)
    }

    @Test
    fun anEnabledRealPageNeverOffersAPretendPosition() {
        val enabled = mapOf(FeatureId.Places to CapabilityState.Available)
        show(PageHarness(DataOrigin.Real, enabled), Destination.PlaceEditor())
        compose.onNodeWithText(text(R.string.places_editor_location_unavailable)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(text(R.string.places_editor_location_use)).assertDoesNotExist()
        checkAccessibility()
    }
}
