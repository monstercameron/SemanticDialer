package dev.smartdialer.feature.calls

import dev.smartdialer.feature.calls.state.CallInputs
import dev.smartdialer.feature.calls.state.CallTitle
import dev.smartdialer.feature.calls.state.CallerView
import dev.smartdialer.feature.calls.state.CallsView
import dev.smartdialer.feature.calls.state.RttSpeech
import dev.smartdialer.feature.calls.state.callsView
import dev.smartdialer.feature.calls.ui.CallScreen
import dev.smartdialer.feature.calls.ui.screenFor
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.RttLine
import dev.smartdialer.model.RttSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Real-time text as the call screens see it, and what of it a screen reader hears. */
class CallTextTest {
    private fun theirs(text: String, open: Boolean = true, id: Int = 1) = RttLine(id, false, text, open)

    @Test
    fun theScreensShowTheTextOfTheCallInFront() {
        val front = call("a")
        val held = call("b", CallState.Holding)
        val session = RttSession(active = true)
        val inputs = CallInputs(
            calls = listOf(held, front),
            rtt = mapOf(front.id to session, held.id to RttSession(ended = true)),
        )
        assertEquals(session, callsView(inputs).rtt)
        assertEquals(RttSession(), callsView(inputs.copy(rtt = emptyMap())).rtt)
    }

    @Test
    fun aRequestForTextTakesTheScreenFromTheKeypad() {
        val view = CallsView(front = CallerView(CallId("a"), CallTitle.Hidden, CallState.Active))
        assertEquals(CallScreen.Keypad, screenFor(view, keypad = true))
        val asked = view.copy(rtt = RttSession(request = 1))
        assertEquals(CallScreen.InCall, screenFor(asked, keypad = true))
    }

    @Test
    fun typingIsNotSaidCharacterByCharacter() {
        val speech = RttSpeech()
        for (text in listOf("H", "He", "Hel", "Hello")) {
            assertNull(speech.due(listOf(theirs(text)), paused = false))
        }
        assertEquals("Hello", speech.due(listOf(theirs("Hello")), paused = true))
        assertNull(speech.due(listOf(theirs("Hello")), paused = true))
    }

    @Test
    fun anEndedLineIsSaidAtOnceAndOnlyWhatIsNew() {
        val speech = RttSpeech()
        assertEquals("On my", speech.due(listOf(theirs("On my")), paused = true))
        assertEquals("way", speech.due(listOf(theirs("On my way", open = false)), paused = false))
        assertNull(speech.due(listOf(theirs("On my way", open = false)), paused = true))
    }

    @Test
    fun aWordThatWasHalfTypedOrCorrectedIsSaidAgainFromItsStart() {
        val speech = RttSpeech()
        assertEquals("See you so", speech.due(listOf(theirs("See you so")), paused = true))
        assertEquals("soon", speech.due(listOf(theirs("See you soon")), paused = true))
        // An erasure alone says nothing.
        assertNull(speech.due(listOf(theirs("See you")), paused = true))
        assertEquals("later", speech.due(listOf(theirs("See you later")), paused = true))
    }

    @Test
    fun theUsersOwnLinesAreNeverReadBack() {
        assertNull(RttSpeech().due(listOf(RttLine(1, true, "mine", open = false)), paused = true))
    }
}
