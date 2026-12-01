package dev.smartdialer.feature.calls

import dev.smartdialer.feature.calls.ui.FreshKeyPress
import dev.smartdialer.feature.calls.ui.SwipeOutcome
import dev.smartdialer.feature.calls.ui.swipeOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What counts as answering on the call screen: only what the user does there from start to end. */
class AnswerInputTest {
    private fun swipe(offset: Float, limit: Float = 100f, cancelled: Boolean = false, enabled: Boolean = true) =
        swipeOutcome(offset, limit, cancelled, enabled)

    @Test
    fun onlyAHandleLetGoFarEnoughAnswersOrDeclines() {
        assertEquals(SwipeOutcome.Answer, swipe(80f))
        assertEquals(SwipeOutcome.Decline, swipe(-80f))
        assertEquals(SwipeOutcome.Nothing, swipe(60f))
        assertEquals(SwipeOutcome.Nothing, swipe(0f))
    }

    @Test
    fun aDragTheSystemTookAwayAsksForNothing() {
        assertEquals(SwipeOutcome.Nothing, swipe(100f, cancelled = true))
        assertEquals(SwipeOutcome.Nothing, swipe(-100f, cancelled = true))
    }

    @Test
    fun aDragThatEndsWhileTouchesAreIgnoredAsksForNothing() {
        assertEquals(SwipeOutcome.Nothing, swipe(100f, enabled = false))
    }

    @Test
    fun aHandleWithNowhereToGoNeverAnswers() {
        // On a page narrower than the handle the limit would be zero or less.
        assertEquals(SwipeOutcome.Nothing, swipe(0f, limit = -8f))
        assertEquals(SwipeOutcome.Nothing, swipe(0f, limit = 0f))
    }

    @Test
    fun aKeyAnswersOnlyWhenPressedAndLetGoHere() {
        val press = FreshKeyPress()
        // The end of a press that began before the screen appeared.
        assertFalse(press.released("enter", cancelled = false))

        press.pressed("enter", repeat = 0)
        assertTrue(press.released("enter", cancelled = false))
        // Once only.
        assertFalse(press.released("enter", cancelled = false))
    }

    @Test
    fun aHeldKeyThatArrivesRepeatingDoesNotAnswer() {
        val press = FreshKeyPress()
        press.pressed("enter", repeat = 3)

        assertFalse(press.released("enter", cancelled = false))
    }

    @Test
    fun aCancelledOrInterruptedPressDoesNotAnswer() {
        val press = FreshKeyPress()
        press.pressed("enter", repeat = 0)
        assertFalse(press.released("enter", cancelled = true))

        press.pressed("enter", repeat = 0)
        press.forget()
        assertFalse(press.released("enter", cancelled = false))

        press.pressed("space", repeat = 0)
        assertFalse(press.released("enter", cancelled = false))
    }
}
