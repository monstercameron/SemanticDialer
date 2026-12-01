// What the history and Home ask the saved records for when thousands of calls are saved.

package dev.smartdialer.feature.everyday

import dev.smartdialer.domain.data.HistoryEnd
import dev.smartdialer.domain.data.RecordingRepository
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.CallNotes
import dev.smartdialer.model.ConsentRecord
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.Party
import dev.smartdialer.model.Recording
import dev.smartdialer.model.RecordingId
import dev.smartdialer.model.SavedCall
import dev.smartdialer.testing.data.FakeRepositories
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.onEach
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.time.Instant

private const val CALLS = 3_000

class HistoryReadsTest {
    @get:Rule
    val main = MainDispatcherRule()

    /** The recordings, noting what was asked and how many each answer held. */
    private class Counted(private val inner: RecordingRepository) : RecordingRepository by inner {
        var everything = 0
        val asked = mutableListOf<Int>()
        val given = mutableListOf<Int>()

        override fun recordings(limit: Int): Flow<List<Recording>> = inner.recordings(limit).also { everything++ }

        override fun forCalls(calls: Set<CallId>): Flow<List<Recording>> {
            asked.add(calls.size)
            return inner.forCalls(calls).onEach { given.add(it.size) }
        }
    }

    /** [CALLS] calls with Ada, each with notes saved under a live call's id and a recording. */
    private data class Phone(val data: Repositories, val counted: Counted, val fakes: FakeRepositories)

    private fun recording(id: String, call: CallId, at: Instant) = Recording(
        RecordingId(id),
        call,
        at,
        Duration.ofMinutes(1),
        FileRef("audio-$id"),
        ConsentRecord.NoticeGiven(Duration.ofSeconds(5)),
    )

    private fun filled(): Phone {
        val fakes = FakeRepositories()
        fakes.contacts.put(ADA)
        val party = Party.Known(ADA.numbers.single().number, ADA.id)
        repeat(CALLS) { number ->
            val at = NOW.minusSeconds((number + 1) * 600L)
            val length = Duration.ofMinutes(2)
            fakes.callLog.put(CallEntry(CallId("log-$number"), party, CallKind.Incoming, at, length))
            val live = CallId("live-$number")
            fakes.notes.put(CallNotes(live, SavedCall(party, at.plusSeconds(1), length)))
            fakes.recordings.put(recording("recording-$number", live, at))
        }
        val counted = Counted(fakes.recordings)
        val data = Repositories(
            origin = fakes.origin,
            contacts = fakes.contacts,
            callLog = fakes.callLog,
            notes = fakes.notes,
            transcripts = fakes.transcripts,
            recordings = counted,
            messages = fakes.messages,
            personPrefs = fakes.personPrefs,
            rules = fakes.rules,
            places = fakes.places,
            portraits = fakes.portraits,
            sounds = fakes.sounds,
            settings = fakes.repositories.settings,
        )
        return Phone(data, counted, fakes)
    }

    @Test
    fun homeAsksForTheRecordingsOfThePageItShows() = main.run {
        val (data, counted) = filled()
        val model = HomeViewModel(data, FakeTelecom(), allAvailable(), main.time())
        val state = watch(model.state)

        val rows = (state().calls as Load.Ready).value.flatMap { it.rows }

        assertEquals(CALL_PAGE_SIZE, rows.sumOf { it.count })
        assertTrue(rows.all { it.mark == CallMark.Recorded })
        assertEquals(0, counted.everything)
        // The listed calls' own ids, and those of the records saved about them.
        assertEquals(listOf(2 * CALL_PAGE_SIZE), counted.asked)
        assertEquals(listOf(CALL_PAGE_SIZE), counted.given)
    }

    @Test
    fun aHistoryReadsItsRecordsAsFarAsItsPageReaches() = main.run {
        val (data, counted) = filled()
        val model = HistoryViewModel(ADA.id, data, FakeTelecom(), allAvailable(), main.time())
        val state = watch(model.state)

        val first = (state().sections as Load.Ready).value.flatMap { it.rows }

        assertEquals(HistoryEnd.More, state().olderEnd)
        assertTrue(first.all { it is HistoryRow.Calls && it.recording != null })
        assertEquals(0, counted.everything)
        assertEquals(listOf(CALL_PAGE_SIZE), counted.given)

        model.readMore(CALL_PAGE_SIZE)
        val second = (state().sections as Load.Ready).value.flatMap { it.rows }

        assertTrue(second.all { it is HistoryRow.Calls && it.recording != null })
        assertEquals(2 * CALL_PAGE_SIZE, counted.given.last())
        assertEquals(0, counted.everything)
    }

    @Test
    fun aRecordingOfACallTheHistoryDroppedShowsOnceTheOldestCallIsReached() = main.run {
        val (data, _, fakes) = filled()
        // Older than every listed call, as when Android has trimmed its log.
        val old = CallId("trimmed")
        val at = NOW.minusSeconds((CALLS + 100) * 600L)
        val call = SavedCall(Party.Known(ADA.numbers.single().number, ADA.id), at, Duration.ofMinutes(1))
        fakes.notes.put(CallNotes(old, call))
        fakes.recordings.put(recording("trimmed", old, at))
        val model = HistoryViewModel(ADA.id, data, FakeTelecom(), allAvailable(), main.time())
        val state = watch(model.state)

        fun alone() = (state().sections as Load.Ready).value.flatMap { it.rows }
            .filterIsInstance<HistoryRow.OnlyRecording>()
            .map { it.recording.call }

        assertEquals(HistoryEnd.More, state().olderEnd)
        assertEquals(emptyList<CallId>(), alone())
        model.readMore(CALLS)

        assertEquals(HistoryEnd.Complete, state().olderEnd)
        assertEquals(listOf(old), alone())
    }
}
