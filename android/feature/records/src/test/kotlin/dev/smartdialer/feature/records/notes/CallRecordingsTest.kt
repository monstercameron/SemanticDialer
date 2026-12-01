// Playing and deleting the recordings of one call.

package dev.smartdialer.feature.records.notes

import dev.smartdialer.domain.data.TranscriptProof
import dev.smartdialer.feature.records.MainDispatcherRule
import dev.smartdialer.feature.records.addCall
import dev.smartdialer.feature.records.line
import dev.smartdialer.feature.records.seconds
import dev.smartdialer.model.CallId
import dev.smartdialer.model.ConsentRecord
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.Recording
import dev.smartdialer.model.RecordingId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private val CALL = CallId("call")
private val FIRST = RecordingId("recording-call")
private val SECOND = RecordingId("second")

@OptIn(ExperimentalCoroutinesApi::class)
class CallRecordingsTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val fixture = NotesModelFixture()
    private val data get() = fixture.data

    /** A call of two minutes: a recording from its start and another from 1:30. */
    private suspend fun twoRecordings() {
        data.addCall(CALL.value, lines = listOf(line(CALL.value, 5, "Hello")))
        val first = data.recordings.forCall(CALL).first().single()
        data.recordings.delete(FIRST)
        data.recordings.put(first.copy(duration = seconds(20)))
        data.recordings.put(
            Recording(
                SECOND,
                CALL,
                first.startedAt.plusSeconds(90),
                seconds(10),
                FileRef("audio/second"),
                ConsentRecord.NoticeGiven(seconds(90)),
            ),
        )
        data.transcripts.append(CALL, line(CALL.value, 5, "Hello"), TranscriptProof.StoredRecording(FIRST))
        data.transcripts.append(CALL, line(CALL.value, 92, "Back again"), TranscriptProof.StoredRecording(SECOND))
    }

    @Test
    fun theNextRecordingFollowsTheOneThatEnded() = runTest(main.dispatcher) {
        twoRecordings()
        val model = with(fixture) { model(CALL.value) }
        assertEquals(listOf(FIRST, SECOND), model.call.recordings.map { it.id })
        assertEquals(FIRST, model.call.recording?.id)

        model.playPause()
        advanceTimeBy(21_000)
        runCurrent()

        assertEquals(SECOND, model.call.recording?.id)
        assertTrue(model.playback.value.playing)
        assertEquals(seconds(10), model.playback.value.duration)

        advanceTimeBy(11_000)
        runCurrent()
        // After the last, playing stops.
        assertEquals(SECOND, model.call.recording?.id)
        assertEquals(false, model.playback.value.playing)
        model.hidden()
    }

    @Test
    fun aMomentInTheCallPlaysTheRecordingThatHoldsIt() = runTest(main.dispatcher) {
        twoRecordings()
        val model = with(fixture) { model(CALL.value) }

        model.playFrom(seconds(95))
        runCurrent()

        assertEquals(SECOND, model.call.recording?.id)
        assertEquals(seconds(5), model.playback.value.position)
        model.playFrom(seconds(5))
        runCurrent()
        assertEquals(FIRST, model.call.recording?.id)
        model.hidden()
    }

    @Test
    fun aMomentBetweenTwoRecordingsHasNoSound() = runTest(main.dispatcher) {
        twoRecordings()
        val model = with(fixture) { model(CALL.value) }

        model.playFrom(seconds(60))
        runCurrent()

        assertFalse(model.call.canPlay(seconds(60)))
        assertFalse(model.playback.value.playing)
        assertEquals(FIRST, model.call.recording?.id)
        // A note rounded to a whole second just past an end still plays that end.
        model.playFrom(seconds(21))
        assertEquals(seconds(19), model.playback.value.position)
        model.hidden()
    }

    @Test
    fun skippingPastAnEndGoesOnIntoTheNeighbouringRecording() = runTest(main.dispatcher) {
        twoRecordings()
        val model = with(fixture) { model(CALL.value) }
        model.seekTo(seconds(15))

        model.skip(seconds(10))
        runCurrent()

        assertEquals(SECOND, model.call.recording?.id)
        assertEquals(seconds(5), model.playback.value.position)
        assertFalse(model.playback.value.playing)

        model.skip(seconds(-10))
        runCurrent()

        assertEquals(FIRST, model.call.recording?.id)
        assertEquals(seconds(15), model.playback.value.position)
        // Before the first there is nothing to go back to.
        model.skip(seconds(-60))
        assertEquals(seconds(0), model.playback.value.position)
        model.hidden()
    }

    @Test
    fun onlyALineOfTheRecordingBeingPlayedIsMarked() = runTest(main.dispatcher) {
        twoRecordings()
        val model = with(fixture) { model(CALL.value) }
        assertEquals("Hello", model.call.lineHeard(seconds(6))?.text)

        model.play(SECOND)
        runCurrent()

        // The second recording's first line is two seconds in.
        assertNull(model.call.lineHeard(seconds(1)))
        assertEquals("Back again", model.call.lineHeard(seconds(2))?.text)
        model.hidden()
    }

    @Test
    fun theTranscriptShowsEveryRecordingInOrder() = runTest(main.dispatcher) {
        twoRecordings()
        val call = with(fixture) { model(CALL.value) }.call

        assertTrue(call.divided)
        assertEquals(listOf(1, 2), call.sections.map { it.number })
        assertEquals(listOf(seconds(0), seconds(90)), call.sections.map { it.from })
        assertEquals(listOf(seconds(20), seconds(100)), call.sections.map { it.to })
        assertEquals(listOf(listOf("Hello"), listOf("Back again")), call.sections.map { s -> s.lines.map { it.text } })
        val rows = transcriptRows(call, call.lines.map { it.id }, searching = false)
        assertEquals(4, rows.size)
        // While searching, only the recording with a match keeps its heading.
        val found = transcriptRows(call, matchingLines(call.lines, "again"), searching = true)
        assertEquals(listOf(2), found.filterIsInstance<TranscriptItem.Heading>().map { it.section.number })
    }

    @Test
    fun aRecordingWithoutWordsIsStillShown() = runTest(main.dispatcher) {
        twoRecordings()
        data.transcripts.delete(CALL)
        data.transcripts.append(CALL, line(CALL.value, 5, "Hello"), TranscriptProof.StoredRecording(FIRST))
        val call = with(fixture) { model(CALL.value) }.call

        assertEquals(listOf(2), call.unwritten)
        val rows = transcriptRows(call, call.lines.map { it.id }, searching = false)
        assertTrue(rows.last() is TranscriptItem.Silent)
    }

    @Test
    fun theWordsOfADeletedRecordingStayWithoutSound() = runTest(main.dispatcher) {
        twoRecordings()
        val model = with(fixture) { model(CALL.value) }

        model.deleteRecording(FIRST)
        runCurrent()

        val call = model.call
        assertTrue(call.divided)
        assertEquals(listOf(null, 1), call.sections.map { it.number })
        assertEquals(listOf("Hello"), call.sections.first().lines.map { it.text })
        assertFalse(call.canPlay(seconds(5)))
        model.playFrom(seconds(5))
        assertFalse(model.playback.value.playing)
        // What is left plays at its own time in the call.
        model.playFrom(seconds(92))
        assertEquals(seconds(2), model.playback.value.position)
        model.hidden()
    }

    @Test
    fun oneRecordingThatHoldsEveryLineIsNotDivided() = runTest(main.dispatcher) {
        data.addCall("one", lines = listOf(line("one", 20, "First")), startsAfter = 15)
        val call = with(fixture) { model("one") }.call

        assertFalse(call.divided)
        assertEquals(listOf<Int?>(null), call.sections.map { it.number })
    }

    @Test
    fun theTranscriptGoesOnlyWithTheLastRecording() = runTest(main.dispatcher) {
        twoRecordings()
        val model = with(fixture) { model(CALL.value) }

        model.deleteRecording(FIRST)
        runCurrent()
        assertEquals(listOf(SECOND), model.call.recordings.map { it.id })
        assertEquals(2, model.call.lines.size)

        model.deleteRecording(SECOND)
        runCurrent()
        assertTrue(model.call.recordings.isEmpty())
        assertTrue(model.call.lines.isEmpty())
        assertEquals(false, model.call.playable)
        // The notes of the call stay.
        assertEquals(CALL, model.call.id)
    }
}
