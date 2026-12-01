package dev.smartdialer.feature.records

import androidx.compose.ui.test.assertIsDisplayed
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
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.feature.records.common.PageOptions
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
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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

    private fun showNotes(id: CallId) {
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
            actions = QuietActions,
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
    fun callNotesPassAccessibilityChecks() {
        showNotes(runBlocking { addCall() })
        waitForText("The meeting moved")

        checkAccessibility()
    }
}
