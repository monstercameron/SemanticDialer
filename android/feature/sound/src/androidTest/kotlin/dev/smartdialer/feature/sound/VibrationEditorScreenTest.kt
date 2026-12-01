package dev.smartdialer.feature.sound

import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.smartdialer.designsystem.SmartDialerTheme
import dev.smartdialer.feature.sound.editor.EditorActions
import dev.smartdialer.feature.sound.editor.EditorState
import dev.smartdialer.feature.sound.editor.SuggestedName
import dev.smartdialer.feature.sound.editor.VibrationEditorScreen
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The step editor as a screen reader meets it: large targets, each step adjustable. */
@RunWith(AndroidJUnit4::class)
class VibrationEditorScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val done = mutableListOf<String>()

    private val actions = object : EditorActions {
        override fun setName(name: String) = note("name $name")
        override fun setBrush(strength: Int) = note("brush $strength")
        override fun paint(step: Int, strength: Int) = note("paint $step $strength")
        override fun cycle(step: Int) = note("cycle $step")
        override fun setSpeed(stepMillis: Int) = note("speed $stepMillis")
        override fun setLength(steps: Int) = note("length $steps")
        override fun clear() = note("clear")
        override fun press() = note("press")
        override fun lift() = note("lift")
        override fun togglePlay() = note("play")
        override fun follow() = note("follow")
        override fun save(name: String) = note("save $name")
        override fun delete() = note("delete")
    }

    private fun note(what: String) {
        done += what
    }

    @Before
    fun show() {
        val state = EditorState(SuggestedName.New(1), steps = listOf(1) + List(15) { 0 })
        compose.setContent {
            SmartDialerTheme { VibrationEditorScreen(state, actions, onBack = {}, largeTargets = true) }
        }
        compose.enableAccessibilityChecks()
    }

    @Test
    fun theEditorPassesAccessibilityChecks() {
        compose.onRoot().tryPerformAccessibilityChecks()
    }

    @Test
    fun aStepIsALargeAdjustableControlThatSaysItsStrength() {
        val step = compose.onNodeWithContentDescription("Step 1")

        step.assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        step.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Soft"))
        step.assert(
            SemanticsMatcher.expectValue(
                SemanticsProperties.ProgressBarRangeInfo,
                ProgressBarRangeInfo(1f, 0f..3f, 2),
            ),
        )
        step.performSemanticsAction(SemanticsActions.SetProgress) { it(2f) }
        step.performSemanticsAction(SemanticsActions.OnClick)

        assertEquals(listOf("paint 0 2", "cycle 0"), done)
    }

    @Test
    fun aScreenReaderCanTapARhythmAndSave() {
        compose.onNodeWithText("Tap your rhythm here").performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Save and use").performScrollTo().performClick()

        assertEquals(listOf("press", "lift", "save Melody 1"), done)
    }
}
