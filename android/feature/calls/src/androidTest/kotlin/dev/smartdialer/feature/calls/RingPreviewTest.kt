package dev.smartdialer.feature.calls

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.smartdialer.designsystem.SmartDialerTheme
import dev.smartdialer.feature.calls.preview.RingPreview
import dev.smartdialer.feature.calls.preview.RingSummary
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The ringing of a call preview, with a stand-in for what plays it. */
@RunWith(AndroidJUnit4::class)
class RingPreviewTest {
    @get:Rule
    val compose = createComposeRule()

    private class FakeRing : PreviewRing {
        override val state = MutableStateFlow(PreviewRingState())
        var asked = 0

        override fun toggle(person: PersonId?, number: PhoneNumber?) {
            asked++
            state.value = PreviewRingState(playing = !state.value.playing)
        }

        override fun stop() {
            state.value = PreviewRingState()
        }
    }

    private fun text(id: Int) = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    @Test
    fun nothingPlaysUntilPlayIsPressed() {
        val ring = FakeRing()
        compose.setContent {
            SmartDialerTheme {
                CompositionLocalProvider(LocalCallPreviewSupport provides CallPreviewSupport(ring = ring)) {
                    RingPreview(RingSummary("Beacon", null, video = true), PersonId("ada"))
                }
            }
        }
        compose.runOnIdle { assertEquals(0, ring.asked) }
        compose.enableAccessibilityChecks()
        compose.onRoot().tryPerformAccessibilityChecks()

        compose.onNodeWithText(text(R.string.calls_ring_video)).performClick()

        compose.onNodeWithText(text(R.string.calls_ring_stop_sound)).performClick()
        compose.runOnIdle { assertEquals(2, ring.asked) }
    }
}
