// Discarding what was saved about one call.

package dev.smartdialer.feature.records.notes

import dev.smartdialer.domain.data.CallNotesRepository
import dev.smartdialer.domain.data.RecordingRepository
import dev.smartdialer.domain.data.TranscriptRepository
import dev.smartdialer.feature.records.MainDispatcherRule
import dev.smartdialer.feature.records.START
import dev.smartdialer.feature.records.addCall
import dev.smartdialer.feature.records.common.valueOrNull
import dev.smartdialer.feature.records.line
import dev.smartdialer.feature.records.party
import dev.smartdialer.feature.records.seconds
import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.Recording
import dev.smartdialer.model.RecordingId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private val CALL = CallId("call")
private val SECOND = RecordingId("second")

@OptIn(ExperimentalCoroutinesApi::class)
class DiscardCallTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val fixture = NotesModelFixture()
    private val data get() = fixture.data

    /** A call with two recordings, words, notes and a call log entry; and another call. */
    private suspend fun saved() {
        data.callLog.put(CallEntry(CALL, party("+15550101"), CallKind.Incoming, START, seconds(120)))
        data.addCall(CALL.value, lines = listOf(line(CALL.value, 5, "Hello"))) {
            it.copy(summary = listOf("Moved"), note = "Mine")
        }
        val first = data.recordings.forCall(CALL).first().single()
        data.recordings.put(first.copy(id = SECOND, startedAt = first.startedAt.plusSeconds(60)))
        data.addCall("other", lines = listOf(line("other", 5, "Elsewhere")))
    }

    private fun discard(
        notes: CallNotesRepository = data.notes,
        transcripts: TranscriptRepository = data.transcripts,
        recordings: RecordingRepository = data.recordings,
    ) = DiscardCall(notes, transcripts, recordings)

    private suspend fun recordingsLeft() = data.recordings.forCall(CALL).first().map { it.id }

    private suspend fun linesLeft() = data.transcripts.lines(CALL).first()

    private suspend fun notesLeft() = data.notes.notes(CALL).first()

    @Test
    fun everythingAboutTheCallGoesAndNothingElse() = runTest(main.dispatcher) {
        saved()

        val report = discard()(CALL)

        assertTrue(report.complete)
        assertEquals(
            listOf(DiscardPart.Recordings(2), DiscardPart.Transcript, DiscardPart.Notes),
            report.deleted,
        )
        assertTrue(recordingsLeft().isEmpty())
        assertTrue(linesLeft().isEmpty())
        assertNull(notesLeft())
        // The phone's call history and the other call are untouched.
        assertNotNull(data.callLog.call(CALL).first())
        assertNotNull(data.notes.notes(CallId("other")).first())
        assertEquals(1, data.transcripts.lines(CallId("other")).first().size)
    }

    @Test
    fun aRecordingThatCannotBeDeletedIsSaidAndTheNotesStayForAnotherTry() = runTest(main.dispatcher) {
        saved()
        val stuck = object : RecordingRepository by data.recordings {
            override suspend fun delete(id: RecordingId) {
                if (id == SECOND) error("no storage")
                data.recordings.delete(id)
            }
        }

        val report = discard(recordings = stuck)(CALL)

        assertEquals(listOf(DiscardPart.Recordings(1), DiscardPart.Transcript), report.deleted)
        assertEquals(listOf(DiscardPart.Recordings(1), DiscardPart.Notes), report.left)
        assertEquals(listOf(SECOND), recordingsLeft())
        assertEquals("Mine", notesLeft()?.note)

        // Trying again finishes the job.
        assertTrue(discard()(CALL).complete)
        assertNull(notesLeft())
    }

    @Test
    fun aTranscriptThatCannotBeDeletedKeepsTheNotes() = runTest(main.dispatcher) {
        saved()
        val stuck = object : TranscriptRepository by data.transcripts {
            override suspend fun delete(id: CallId): Unit = error("no storage")
        }

        val report = discard(transcripts = stuck)(CALL)

        assertEquals(listOf<DiscardPart>(DiscardPart.Recordings(2)), report.deleted)
        assertEquals(listOf(DiscardPart.Transcript, DiscardPart.Notes), report.left)
        assertNotNull(notesLeft())
    }

    @Test
    fun notesThatCannotBeDeletedAreSaid() = runTest(main.dispatcher) {
        saved()
        val stuck = object : CallNotesRepository by data.notes {
            override suspend fun delete(id: CallId): Unit = error("no storage")
        }

        val report = discard(notes = stuck)(CALL)

        assertEquals(listOf<DiscardPart>(DiscardPart.Notes), report.left)
        assertEquals(listOf(DiscardPart.Recordings(2), DiscardPart.Transcript), report.deleted)
    }

    @Test
    fun recordingsThatCannotBeReadAreNotCalledDeleted() = runTest(main.dispatcher) {
        saved()
        val unreadable = object : RecordingRepository by data.recordings {
            override fun forCall(call: CallId): Flow<List<Recording>> = error("no storage")
        }

        val report = discard(recordings = unreadable)(CALL)

        assertEquals(listOf(DiscardPart.Recordings(null), DiscardPart.Notes), report.left)
        assertNotNull(notesLeft())
    }

    @Test
    fun thePageSaysWhenItIsDoneAndThatTheNotesAreGone() = runTest(main.dispatcher) {
        saved()
        val model = with(fixture) { model(CALL.value) }
        model.editor.setNote(CALL, "Typed just before")

        model.discard(CALL)
        runCurrent()

        val done = model.discardStatus.value as DiscardStatus.Done
        assertTrue(done.report.complete)
        assertEquals(NotesShown.Missing(CALL, canStart = true), model.state.value.load.valueOrNull)
        // The change asked for before was not mistaken for a failed save.
        assertNull(model.notice.value)
        model.dismissDiscard()
        assertNull(model.discardStatus.value)
    }

    @Test
    fun nothingIsDiscardedWhileACallIsBeingRecordedOrForAnotherCall() = runTest(main.dispatcher) {
        saved()
        val first = data.recordings.forCall(CALL).first().first()
        data.recordings.put(first.copy(duration = seconds(0), complete = false))
        val model = with(fixture) { model(CALL.value) }
        assertTrue(model.call.recordingInProgress)

        model.discard(CALL)
        model.discard(CallId("other"))
        runCurrent()

        assertNull(model.discardStatus.value)
        assertNotNull(notesLeft())
        assertNotNull(data.notes.notes(CallId("other")).first())
    }
}
