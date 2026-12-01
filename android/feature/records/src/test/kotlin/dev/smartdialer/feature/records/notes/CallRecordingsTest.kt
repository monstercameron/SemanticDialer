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
    fun theTranscriptGoesOnlyWithTheLastRecording() = runTest(main.dispatcher) {
        twoRecordings()
        val model = with(fixture) { model(CALL.value) }

        model.deleteRecording(FIRST)
        runCurrent()
        assertEquals(listOf(SECOND), model.call.recordings.map { it.id })
        assertEquals(1, model.call.lines.size)

        model.deleteRecording(SECOND)
        runCurrent()
        assertTrue(model.call.recordings.isEmpty())
        assertTrue(model.call.lines.isEmpty())
        assertEquals(false, model.call.playable)
        // The notes of the call stay.
        assertEquals(CALL, model.call.id)
    }
}
