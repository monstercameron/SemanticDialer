package dev.smartdialer.feature.settings

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.capability.Fix
import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.CallRule
import dev.smartdialer.model.RuleAction
import dev.smartdialer.model.RuleId
import dev.smartdialer.model.RuleMatch
import dev.smartdialer.model.SeedColor
import dev.smartdialer.ui.nav.Page
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** What the controls do and say. The tests look for the English text of this module. */
@RunWith(AndroidJUnit4::class)
class SettingsBehaviorTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val sample = SettingsPageHarness()

    private fun role(role: Role) = SemanticsMatcher.expectValue(SemanticsProperties.Role, role)

    private fun twoRules() = runBlocking {
        val first = CallRule(RuleId("a"), RuleMatch.NotInContacts, RuleAction.Block)
        val second = CallRule(RuleId("b"), RuleMatch.Repeat(), RuleAction.Allow)
        sample.data.rules.save(BlockingConfig(listOf(first, second)))
    }

    private fun ruleOrder() = runBlocking { sample.data.rules.rules().first().rules.map { it.id.value } }

    @Test
    fun aRuleMovesThroughTheHandlesMenu() {
        twoRules()
        sample.show(compose, Page.Blocking)

        compose.onNodeWithContentDescription("Reorder: Block unknown callers").performScrollTo().performClick()
        compose.onNodeWithText("Move down").performClick()
        compose.waitForIdle()

        assertEquals(listOf("b", "a"), ruleOrder())
    }

    @Test
    fun aRuleRowOffersMoveActionsToScreenReaders() {
        twoRules()
        sample.show(compose, Page.Blocking)

        val actions = compose.onNode(hasText("Block unknown callers")).fetchSemanticsNode()
            .config[SemanticsActions.CustomActions]
        assertEquals(listOf("Move down"), actions.map { it.label })
    }

    @Test
    fun switchRowsAreSwitches() {
        sample.show(compose, Page.Gestures)

        val flip = compose.onNode(hasText("Flip to silence") and role(Role.Switch))
        flip.performClick()
        flip.assertIsOff()
        assertEquals(false, sample.data.repositories.settings.gestures.value.value.flipToSilence)
    }

    @Test
    fun colorsAreNamedRadioButtons() {
        sample.show(compose, Page.Appearance)

        val rose = compose.onNode(hasContentDescription("Color: Rose") and role(Role.RadioButton))
        rose.performScrollTo().performClick()
        rose.assertIsSelected()

        assertEquals(SeedColor.Rose, sample.data.repositories.settings.appearance.value.value.seed)
    }

    @Test
    fun anInvalidRuleCannotBeSaved() {
        sample.show(compose, Page.Rule)

        compose.onNodeWithText("Prefix").performTextReplacement("abc")

        compose.onNodeWithText("Use digits, with + at the start for a country code").assertIsDisplayed()
        compose.onNodeWithText("Save rule").performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun aPatternRuleIsCheckedAndSaved() {
        sample.show(compose, Page.Rule)
        compose.onNodeWithText("Number pattern").performClick()

        compose.onNodeWithText("Pattern").performTextReplacement("(900)*")
        compose.onNodeWithText("Save rule").performScrollTo().assertIsNotEnabled()

        compose.onNodeWithText("Pattern").performScrollTo().performTextReplacement("+1 900 *")
        compose.onNodeWithText("Save rule").performScrollTo().performClick()
        compose.waitForIdle()

        val saved = runBlocking { sample.data.rules.rules().first().rules }
        assertEquals(listOf(RuleMatch.Pattern("+1 900 *")), saved.map { it.match })
    }

    @Test
    fun theDoNotCallRegistryRowSaysWhatAMatchMeans() {
        sample.show(compose, Page.OfflineData)

        compose.onNodeWithText("Do-not-call registry").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("never blocks, silences or screens a call", substring = true)
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun aRealPageThatIsNotEnabledOffersOnlyASample() {
        val real = SettingsPageHarness(DataOrigin.Real)
        real.show(compose, Page.Blocking)

        compose.onNodeWithText("Not enabled yet: Blocking and rules").assertIsDisplayed()
        compose.onAllNodesWithText("Add rule").assertCountEquals(0)
        compose.onNodeWithText("See a sample").performClick()
        compose.waitForIdle()

        assertEquals(DataOrigin.Sample, real.navigator.route.origin)
    }

    @Test
    fun theSetupListOffersTheFix() {
        val paused = CapabilityState.Paused(PauseReason.NotDefaultDialer, Fix.BecomeDefaultDialer)
        sample.features.set(FeatureId.Calls, paused)
        sample.show(compose, Page.Setup)

        compose.onNode(hasText("Default phone app")).performClick()

        assertEquals(listOf<Fix>(Fix.BecomeDefaultDialer), sample.fixes)
    }

    @Test
    fun aSampleModelImportSaysThatNothingWasRead() {
        sample.show(compose, Page.OfflineData)

        compose.onNodeWithText("Summary model").performScrollTo().performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Sample import, no file was read").assertIsDisplayed()
    }
}
