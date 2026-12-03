package dev.smartdialer

import dev.smartdialer.ui.nav.Page
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellLayoutTest {
    @Test
    fun portraitPhoneUsesSinglePaneAndBottomBar() {
        val home = layoutFor(Page.Home, widthDp = 363f, heightDp = 792f, endedCallHasNotes = false)
        assertEquals(listOf(Page.Home), home.panes)
        assertFalse(home.rail)
        assertTrue(home.bar)
    }

    @Test
    fun mountedLandscapePhoneUsesDualPaneAndSideRail() {
        val home = layoutFor(Page.Home, widthDp = 792f, heightDp = 363f, endedCallHasNotes = false)
        assertEquals(listOf(Page.Home, Page.History), home.panes)
        assertTrue(home.rail)
        assertFalse(home.bar)

        val messages = layoutFor(Page.Messages, widthDp = 792f, heightDp = 363f, endedCallHasNotes = false)
        assertEquals(listOf(Page.Messages, Page.Message), messages.panes)
        assertTrue(messages.rail)
        assertFalse(messages.bar)

        val notes = layoutFor(Page.CallNotes, widthDp = 792f, heightDp = 363f, endedCallHasNotes = false)
        assertEquals(listOf(Page.Messages, Page.CallNotes), notes.panes)
        assertTrue(notes.rail)

        val keypad = layoutFor(Page.Keypad, widthDp = 792f, heightDp = 363f, endedCallHasNotes = false)
        assertEquals(listOf(Page.Keypad), keypad.panes)
        assertTrue(keypad.rail)
        assertFalse(keypad.bar)
    }
}
