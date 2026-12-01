package dev.smartdialer.feature.records.notes

import dev.smartdialer.domain.data.CallNotesRepository
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.NotesEdit
import dev.smartdialer.feature.records.MainDispatcherRule
import dev.smartdialer.feature.records.START
import dev.smartdialer.feature.records.addCall
import dev.smartdialer.feature.records.common.ActionOutcome
import dev.smartdialer.feature.records.common.Notice
import dev.smartdialer.feature.records.common.valueOrNull
import dev.smartdialer.feature.records.line
import dev.smartdialer.feature.records.party
import dev.smartdialer.feature.records.seconds
import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.LineId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Which notes are shown, playing them, and what is asked of other apps. */
@OptIn(ExperimentalCoroutinesApi::class)
class CallNotesViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val fixture = NotesModelFixture()
    private val data = fixture.data

    @Test
    fun showsTheCallAskedFor() = runTest(main.dispatcher) {
        data.addCall("older", daysAgo = 1, lines = listOf(line("older", 2, "Hello")))
        data.addCall("newer")

        val model = with(fixture) { model("older") }

        assertEquals("older", model.call.id.value)
        assertEquals("Ada", model.call.who.name)
        assertEquals(listOf("Hello"), model.call.lines.map { it.text })
        assertTrue(model.call.recorded)
    }

    @Test
    fun aCallWithoutNotesIsNeverReplacedByAnother() = runTest(main.dispatcher) {
        data.addCall("other")
        data.callLog.put(CallEntry(CallId("plain"), party("+15550111"), CallKind.Incoming, START, seconds(5)))

        val model = with(fixture) { model("plain") }

        assertEquals(NotesShown.Missing(CallId("plain"), canStart = true), model.state.value.load.valueOrNull)
        model.startNotes()
        runCurrent()
        assertEquals("plain", model.call.id.value)
        assertEquals(seconds(5), model.call.notes.call.duration)
    }

    @Test
    fun aPaneWithoutAChoiceShowsTheNewestCall() = runTest(main.dispatcher) {
        data.addCall("older", daysAgo = 1)
        data.addCall("newer")

        assertEquals("newer", with(fixture) { model(null) }.call.id.value)
        assertEquals("newer", with(fixture) { model("gone", inFront = false) }.call.id.value)
    }

    @Test
    fun withNoNotesAtAllThereIsNothingToStart() = runTest(main.dispatcher) {
        val model = with(fixture) { model(null) }

        assertEquals(NotesShown.Missing(null), model.state.value.load.valueOrNull)
    }

    @Test
    fun playingFollowsTheTimeInTheCall() = runTest(main.dispatcher) {
        val lines = listOf(line("one", 20, "First"), line("one", 40, "Second"))
        // Recording began fifteen seconds into the call.
        data.addCall("one", lines = lines, startsAfter = 15)
        val model = with(fixture) { model("one") }
        assertEquals(seconds(105), model.playback.value.duration)
        assertEquals(seconds(15), model.call.audioStart)

        model.playFrom(seconds(40))
        advanceTimeBy(1_001)

        assertTrue(model.playback.value.playing)
        assertEquals(seconds(26), model.playback.value.position)
        assertEquals(LineId("one-40"), model.call.lineAt(seconds(41))?.id)
        model.hidden()
        assertFalse(model.playback.value.playing)
    }

    @Test
    fun aRealCallWithoutAudioCannotBePlayedButASampleCan() = runTest(main.dispatcher) {
        data.addCall("typed", recorded = false)

        assertFalse(with(fixture) { model("typed") }.call.playable)
        assertTrue(with(fixture) { model("typed", origin = DataOrigin.Sample) }.call.playable)
    }

    @Test
    fun aSampleCallWithoutRecordedRegionsGetsThemWorkedOut() = runTest(main.dispatcher) {
        data.addCall("one")

        assertTrue(with(fixture) { model("one") }.call.sides.isEmpty())
        assertEquals(2, with(fixture) { model("one", origin = DataOrigin.Sample) }.call.sides.size)
    }

    @Test
    fun findsTheLineBeingSpokenInAVeryLongTranscript() = runTest(main.dispatcher) {
        data.addCall("long", lines = (1L..2_000L).map { line("long", it * 2, "Line $it") })
        val call = with(fixture) { model("long") }.call

        assertNull(call.lineAt(seconds(1)))
        assertEquals("Line 1", call.lineAt(seconds(2))?.text)
        assertEquals("Line 700", call.lineAt(seconds(1_401))?.text)
        assertEquals("Line 2000", call.lineAt(seconds(9_999))?.text)
        assertEquals(1, matchingLines(call.lines, "line 1999").size)
        assertEquals(2_000, matchingLines(call.lines, "").size)
    }

    @Test
    fun countsMatchesOutsideTheTranscript() = runTest(main.dispatcher) {
        data.addCall("one") { it.copy(summary = listOf("Room booked"), note = "Ask about the room") }

        assertEquals(2, matchesInNotes(with(fixture) { model("one") }.call, "room"))
    }

    @Test
    fun calendarCopyAndShareReportWhatHappened() = runTest(main.dispatcher) {
        data.addCall("one")
        val model = with(fixture) { model("one") }

        model.addToCalendar("Bring printouts", "From a call")
        assertEquals(listOf("calendar Bring printouts"), fixture.actions.asked)
        assertNull(model.notice.value)
        model.copy("Notes", "text")
        assertEquals(CopyStatus.Copied, model.copyStatus.value)

        fixture.actions.outcome = ActionOutcome.Simulated
        model.addToCalendar("Bring printouts", "From a call")
        assertEquals(Notice.CalendarPreview("Bring printouts"), model.notice.value)

        fixture.actions.outcome = ActionOutcome.Unavailable
        model.addToCalendar("Bring printouts", "From a call")
        assertEquals(Notice.NoCalendarApp, model.notice.value)
        model.share("Notes", "text")
        assertEquals(Notice.ShareFailed, model.notice.value)
        model.copy("Notes", "text")
        assertEquals(CopyStatus.Blocked("text"), model.copyStatus.value)
    }

    @Test
    fun textMadeForCopyingIsMadeOffTheMainThreadAndThenCopied() = runTest(main.dispatcher) {
        data.addCall("one")
        val model = with(fixture) { model("one") }
        val mainThread = Thread.currentThread()
        var madeOn: Thread? = null

        model.copyMade("Notes") {
            madeOn = Thread.currentThread()
            "made text"
        }
        runCurrent()
        // Copying waits for a thread that is not the main one, so give it a moment.
        withContext(kotlinx.coroutines.Dispatchers.Default) { kotlinx.coroutines.delay(200) }
        runCurrent()

        assertEquals(CopyStatus.Copied, model.copyStatus.value)
        assertNotEquals(mainThread, madeOn)
    }

    @Test
    fun aChangeThatCannotBeSavedIsSaidAndTheTextKept() = runTest(main.dispatcher) {
        data.addCall("one")
        val broken = object : CallNotesRepository by data.notes {
            override suspend fun apply(id: CallId, edit: NotesEdit): Boolean = error("no storage")
        }
        val model = with(fixture) { model("one", notes = broken) }

        model.editor.setNote(model.call.id, "Typed")
        runCurrent()

        assertEquals(Notice.SaveFailed, model.notice.value)
        assertEquals("Typed", model.editor.text(Field.Note(model.call.id), model.call.notes.note))
        assertEquals("", data.notes.notes(CallId("one")).first()?.note)
    }
}
