package dev.smartdialer.feature.calls

import dev.smartdialer.ui.data.AppState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingNoticeTest {
    private val name = "Ada Okafor"
    private val app = AppState().apply { places.contactRegion[name] = "US-CA" }
    private val session = CallSession().apply { start(name) }
    private val sample = app.calls.forName(name)!!
    private val before = sample.consent

    private fun call(assistant: Boolean = false) = Recording(app, session, name, assistant)

    @Test
    fun nothingIsRecordedUntilTheNoticeHasFinished() {
        assertTrue(call().telling)
        assertFalse(call().recording)
        assertEquals(before, sample.consent)

        call().finishNotice()

        assertTrue(call().recording)
        assertEquals("Notice given; they stayed on the line at 2:41", sample.consent)
    }

    @Test
    fun aCallThatEndsDuringTheNoticeKeepsNothing() {
        val ringing = call()
        ringing.end()

        assertEquals(false, session.ended?.recorded)
        assertEquals(before, sample.consent)
    }

    @Test
    fun stoppingDuringTheNoticeCancelsItAndResumingStartsItAgain() {
        call().setStopped(true)
        call().finishNotice()
        assertFalse(call().recording)
        assertEquals(before, sample.consent)

        call().setStopped(false)
        assertTrue(call().telling)
        assertFalse(call().recording)
    }

    @Test
    fun recordingCanBeStoppedAfterTheNotice() {
        call().finishNotice()
        call().setStopped(true)
        assertFalse(call().recording)

        call().end()
        assertEquals(true, session.ended?.recorded)
    }

    @Test
    fun theAssistantGivesTheNoticeEvenWhereNoneIsNeeded() {
        val oneParty = { Recording(app, session, "(503) 555-0107", assistant = true) }

        assertTrue(oneParty().telling)
        assertFalse(oneParty().recording)
        oneParty().finishNotice()
        assertTrue(oneParty().recording)
    }

    @Test
    fun theAssistantDoesNothingOnAPhoneThatCannotSpeak() {
        app.places.canSpeakNotice = false
        assertFalse(call(assistant = true).allowed)
        assertFalse(call(assistant = true).telling)
        assertFalse(call().recording)
    }
}
