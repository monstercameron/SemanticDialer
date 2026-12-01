package dev.smartdialer.feature.records

import android.content.ClipData
import android.content.ClipDescription
import android.content.Intent
import android.provider.CalendarContract
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.feature.records.common.AndroidActions
import dev.smartdialer.feature.records.common.PageOptions
import dev.smartdialer.feature.records.common.SystemActions
import dev.smartdialer.feature.records.notes.CallNotesScreen
import dev.smartdialer.feature.records.notes.CallNotesSource
import dev.smartdialer.feature.records.notes.CallNotesViewModel
import dev.smartdialer.feature.records.notes.NotesCapability
import dev.smartdialer.feature.records.player.SimulatedPlayer
import dev.smartdialer.feature.records.recordings.RecordedCalls
import dev.smartdialer.feature.records.recordings.RecordingsScreen
import dev.smartdialer.feature.records.recordings.RecordingsViewModel
import dev.smartdialer.model.CallId
import dev.smartdialer.testing.SequentialIds
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.Page
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CallScreensTest : RecordsScreenTestBase() {
    private val navigator = navigator(Page.Home, Page.Recordings)

    private fun showRecordings() {
        val calls = RecordedCalls(data.recordings, data.notes, data.callLog)
        val model = RecordingsViewModel(calls, flowOf(true), flowOf(CapabilityState.Available))
        show { RecordingsScreen(model, navigator, PageOptions()) }
    }

    private fun showNotes(id: CallId, actions: SystemActions = QuietActions) {
        navigator.open(Destination.CallNotes(id))
        val source = CallNotesSource(
            origin = DataOrigin.Real,
            notes = data.notes,
            transcripts = data.transcripts,
            recordings = data.recordings,
            callLog = data.callLog,
            contacts = data.contacts,
            places = data.places,
            tagging = flowOf(true),
        )
        val model = CallNotesViewModel(
            id = id,
            source = source,
            notes = data.notes,
            transcripts = data.transcripts,
            recordings = data.recordings,
            ids = SequentialIds(),
            actions = actions,
            capability = flowOf(NotesCapability()),
            players = ::SimulatedPlayer,
        )
        show { CallNotesScreen(model, navigator, PageOptions()) }
    }

    @Test
    fun aRecordingOpensItsNotes() {
        val id = runBlocking { addCall() }
        showRecordings()
        waitForText("Ada Example")

        compose.onNodeWithText("Ada Example").performClick()

        assertEquals(Destination.CallNotes(id), navigator.route.destination)
    }

    @Test
    fun aSearchWithoutMatchesSaysSo() {
        runBlocking { addCall() }
        showRecordings()
        waitForText("Ada Example")

        compose.onNode(hasSetTextAction()).performTextInput("zebra")

        waitForText("No calls match")
    }

    @Test
    fun recordingsPassAccessibilityChecks() {
        runBlocking { addCall() }
        showRecordings()
        waitForText("Ada Example")

        checkAccessibility()
    }

    @Test
    fun callNotesShowTheSummaryAndNextSteps() {
        showNotes(runBlocking { addCall() })
        waitForText("The meeting moved")

        compose.onNodeWithContentDescription("Bring printouts").assertIsDisplayed()
    }

    @Test
    fun copyingIsConfirmed() {
        showNotes(runBlocking { addCall() })
        waitForText("The meeting moved")

        compose.onNodeWithContentDescription("Copy or share notes and transcript").performClick()
        compose.onNodeWithText("Copy notes and transcript").performClick()

        waitForText("Copied the notes and transcript.")
    }

    /** The page's list is the first thing that scrolls; the tabs above it can scroll too. */
    private fun scrollTo(node: SemanticsMatcher) {
        compose.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToNode(node)
    }

    @Test
    fun addingANextStepAsksTheCalendarForAFilledInEvent() {
        val phone = CapturingContext(InstrumentationRegistry.getInstrumentation().targetContext)
        showNotes(runBlocking { addCall() }, AndroidActions(phone))
        waitForText("The meeting moved")
        val add = hasContentDescription("Add to calendar: Bring printouts")

        scrollTo(add)
        compose.onNode(add).performClick()
        compose.waitForIdle()

        val asked = phone.started.single()
        assertEquals(Intent.ACTION_INSERT, asked.action)
        assertEquals(CalendarContract.Events.CONTENT_URI, asked.data)
        assertEquals("Bring printouts", asked.getStringExtra(CalendarContract.Events.TITLE))
        // The name is isolated for text direction, so its marks are left out of the comparison.
        val description = asked.getStringExtra(CalendarContract.Events.DESCRIPTION).orEmpty()
        assertEquals("From a call with Ada Example", description.filterNot { it.code in 0x2066..0x2069 })
        // Started from the application context, which needs a new task.
        assertTrue(asked.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test
    fun withoutACalendarAppThePageSaysSo() {
        val phone = CapturingContext(InstrumentationRegistry.getInstrumentation().targetContext, installed = false)
        showNotes(runBlocking { addCall() }, AndroidActions(phone))
        waitForText("The meeting moved")
        val add = hasContentDescription("Add to calendar: Bring printouts")

        scrollTo(add)
        compose.onNode(add).performClick()

        waitForText("No calendar app was found.")
    }

    @Test
    fun copyingFromTheNotesMarksTheClipAsSensitive() {
        val clips = mutableListOf<ClipData>()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        showNotes(runBlocking { addCall() }, AndroidActions(context, clips::add))
        waitForText("The meeting moved")

        compose.onNodeWithContentDescription("Copy or share notes and transcript").performClick()
        compose.onNodeWithText("Copy notes and transcript").performClick()
        waitForText("Copied the notes and transcript.")

        val clip = clips.single()
        assertEquals(true, clip.description.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE))
        assertTrue("Spoken line number 0" in clip.getItemAt(0).text)
    }

    @Test
    fun discardingAsksFirstAndThenDeletesTheCallsRecords() {
        val id = runBlocking { addCall() }
        showNotes(id)
        waitForText("The meeting moved")
        val discard = hasText("Discard call record") and hasClickAction()

        scrollTo(discard)
        compose.onNode(discard).performClick()
        waitForText("1 recording")
        compose.onNodeWithText("call history", substring = true).assertIsDisplayed()
        checkAccessibility()
        compose.onNodeWithText("Keep").performClick()
        assertNotNull(runBlocking { data.notes.notes(id).first() })

        compose.onNode(discard).performClick()
        compose.onNodeWithText("Discard").performClick()

        waitForText("Call record discarded.")
        runBlocking {
            assertNull(data.notes.notes(id).first())
            assertTrue(data.transcripts.lines(id).first().isEmpty())
            assertTrue(data.recordings.forCall(id).first().isEmpty())
        }
    }

    @Test
    fun aVeryLongTranscriptCanBeScrolledToItsEnd() {
        showNotes(runBlocking { addCall(lines = 2_000) })
        waitForText("The meeting moved")

        compose.onNodeWithText("Transcript").performClick()
        // The tabs above the list can scroll too; the page's list is the first.
        compose.onAllNodes(hasScrollToIndexAction()).onFirst()
            .performScrollToNode(hasText("Spoken line number 1999"))

        compose.onNodeWithText("Spoken line number 1999").assertIsDisplayed()
    }

    @Test
    fun theTranscriptTabPassesAccessibilityChecks() {
        showNotes(runBlocking { addCall(lines = 60) })
        waitForText("The meeting moved")
        compose.onNodeWithText("Transcript").performClick()
        waitForText("Spoken line number 0")
        scrollTo(hasText("Spoken line number 59"))
        compose.waitForIdle()

        checkAccessibility()
    }

    @Test
    fun callNotesPassAccessibilityChecks() {
        showNotes(runBlocking { addCall() })
        waitForText("The meeting moved")

        checkAccessibility()
    }
}
