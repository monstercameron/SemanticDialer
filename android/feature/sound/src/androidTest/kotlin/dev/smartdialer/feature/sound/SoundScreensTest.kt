package dev.smartdialer.feature.sound

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.smartdialer.designsystem.SmartDialerTheme
import dev.smartdialer.feature.sound.model.ContactSoundState
import dev.smartdialer.feature.sound.model.PersonRow
import dev.smartdialer.feature.sound.model.RingtonesState
import dev.smartdialer.feature.sound.model.SoundName
import dev.smartdialer.feature.sound.model.SoundSummary
import dev.smartdialer.feature.sound.model.SoundsState
import dev.smartdialer.feature.sound.model.ToneRow
import dev.smartdialer.feature.sound.model.VibrationState
import dev.smartdialer.feature.sound.pattern.builtInSoundCatalog
import dev.smartdialer.model.PatternId
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonSound
import dev.smartdialer.model.RingMode
import dev.smartdialer.model.ToneId
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The list pages drawn from fixed values, with Google's accessibility checks. */
@RunWith(AndroidJUnit4::class)
class SoundScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private val summary = SoundSummary(RingMode.Both, SoundName.Text("Chime"), SoundName.Text("Pulse"))

    private fun show(content: @Composable () -> Unit) {
        compose.setContent { SmartDialerTheme(content = content) }
        compose.enableAccessibilityChecks()
    }

    private fun check() = compose.onRoot().tryPerformAccessibilityChecks()

    @Test
    fun soundsListsPeopleAndOpensOne() {
        var opened: PersonId? = null
        val state = SoundsState(
            mode = RingMode.Both,
            startQuiet = true,
            everyone = summary,
            people = listOf(PersonRow(PersonId("maya"), "Maya Chen", null)),
            changed = 0,
        )
        show { SoundsScreen(state, SoundsActions(person = { opened = it }), onBack = {}) }

        check()
        compose.onNodeWithText("Maya Chen").performScrollTo().performClick()

        assertEquals(PersonId("maya"), opened)
    }

    @Test
    fun aPersonsPageOffersTryItAndReset() {
        var tried = 0
        val state = ContactSoundState(
            found = true,
            name = "Maya Chen",
            number = null,
            own = PersonSound(mode = RingMode.Ring),
            everyoneMode = RingMode.Both,
            effective = summary.copy(mode = RingMode.Ring),
            steps = listOf(3, 0),
        )
        show { ContactSoundScreen(state, ContactSoundActions(tryIt = { tried++ }), onBack = {}) }

        check()
        compose.onNodeWithText("Reset").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Try it").performScrollTo().performClick()

        assertEquals(1, tried)
    }

    @Test
    fun ringThroughSilentIsOffUntilAPersonOptsIn() {
        var allowed: Boolean? = null
        val state = ContactSoundState(
            found = true,
            name = "Maya Chen",
            number = null,
            own = PersonSound(),
            everyoneMode = RingMode.Both,
            effective = summary,
            steps = listOf(3, 0),
        )
        show { ContactSoundScreen(state, ContactSoundActions(ringThroughSilent = { allowed = it }), onBack = {}) }

        check()
        compose.onNodeWithText("Ring through silent").performScrollTo().assertIsOff().performClick()

        assertEquals(true, allowed)
    }

    @Test
    fun ringtonesChooseAndPreview() {
        var picked: ToneId? = null
        var played: ToneRow? = null
        val chime = ToneRow(ToneId("chime"), SoundName.Text("Chime"))
        val state = RingtonesState(forPerson = true, chosen = null, builtIn = listOf(chime))
        show {
            RingtonesScreen(state, RingtonesActions(pick = { picked = it }, play = { played = it }), onBack = {})
        }

        check()
        compose.onNode(hasText("Same as everyone")).assertIsSelected()
        compose.onNodeWithContentDescription("Play Chime").performScrollTo().performClick()
        compose.onNodeWithText("Chime").performClick()

        assertEquals(chime, played)
        assertEquals(chime.id, picked)
    }

    @Test
    fun melodiesCanBeCopied() {
        var edited: PatternId? = null
        val state = VibrationState(
            forPerson = false,
            chosen = PatternId("pulse"),
            builtIn = builtInSoundCatalog.patterns.take(1),
        )
        show { VibrationScreen(state, VibrationActions(edit = { edited = it }), onBack = {}) }

        check()
        compose.onNodeWithContentDescription("Copy Pulse").performScrollTo().performClick()

        assertEquals(PatternId("pulse"), edited)
    }
}
