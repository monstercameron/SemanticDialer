package dev.smartdialer.storage.db

import dev.smartdialer.domain.data.SearchField
import dev.smartdialer.domain.data.TranscriptProof
import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.LineId
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Recording
import dev.smartdialer.model.RecordingId
import dev.smartdialer.model.SavedCall
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import kotlin.time.Duration.Companion.minutes

private const val CALLS = 2_000
private const val LINES = 5
private const val PAGE = 200

private val firstCall: Instant = Instant.parse("2025-01-01T00:00:00Z")

/** The reads storage made: how many, and how many rows each table gave. */
private class Reads(rig: Rig) {
    var queries = 0
    var largest = 0
    val rows = mutableMapOf<String, Int>()

    init {
        rig.onSelect = { table, count ->
            queries++
            largest = maxOf(largest, count)
            rows.merge(table, count, Int::plus)
        }
    }

    fun clear() {
        queries = 0
        largest = 0
        rows.clear()
    }

    override fun toString() = "$queries queries, ${rows.values.sum()} rows, at most $largest in one: $rows"
}

/**
 * What reading costs with thousands of calls saved: a page of the history reads its own records,
 * and search holds one page of private text at a time. The database is the one in memory; the
 * statements the real one is given are in SqlTextTest.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ScaleTest {
    private fun entry(number: Int) = CallEntry(
        CallId("log-$number"),
        Party.Known(PhoneNumber("+1415555%04d".format(number % 40)), PersonId("person-${number % 40}")),
        CallKind.Incoming,
        // Far enough apart that each call has its own span of time.
        firstCall.plusSeconds(number * 600L),
        Duration.ofMinutes(2),
    )

    /** [calls] calls, each with notes under a live id, a recording and a short transcript. */
    private suspend fun TestScope.filled(calls: Int): Rig {
        val rig = Rig(this, MemoryEnvironment()).open()
        repeat(calls) { number ->
            val logged = entry(number)
            val live = CallId("live-$number")
            val call = SavedCall(logged.party, logged.startedAt.plusSeconds(1), logged.duration, "Caller $number")
            rig.repositories.notes.create(live, call)
            val recording = rig.addRecording(
                Recording(
                    RecordingId("unused"),
                    live,
                    call.startedAt,
                    logged.duration,
                    FileRef("audio-$number"),
                    rig.grant(live).consent,
                ),
            )
            val lines = (0 until LINES).map {
                val words = if (number == 0 && it == LINES - 1) "the only walrus" else "ordinary words $it"
                TranscriptLine(LineId("line-$it"), Duration.ofSeconds(it.toLong()), Speaker.Them, words)
            }
            rig.repositories.transcripts.replace(live, lines, TranscriptProof.StoredRecording(recording.id))
        }
        advanceUntilIdle()
        return rig
    }

    @Test
    fun aPageOfTheHistoryReadsOnlyItsOwnRecords() = runTest(timeout = 5.minutes) {
        val rig = filled(CALLS)
        val reads = Reads(rig)
        val page = (CALLS - 1 downTo CALLS - PAGE).map(::entry)

        val saved = rig.repositories.notes.savedFor(page).first()
        val recordings = rig.repositories.recordings.forCalls(saved.keys + page.map { it.id }).first()

        assertEquals(PAGE, saved.size)
        assertEquals(PAGE, recordings.size)
        // Notes by id, two lots of spans of time, recordings of the 400 ids and their consent records.
        assertTrue("$reads", reads.queries <= 5)
        assertEquals("$reads", PAGE, reads.rows.getValue(Tables.NOTES))
        assertEquals("$reads", PAGE, reads.rows.getValue(Tables.RECORDING))
        assertTrue("$reads", reads.rows.getValue(Tables.CONSENT) <= PAGE)
        println("page of $PAGE among $CALLS calls: $reads")

        reads.clear()
        assertEquals(CALLS, rig.repositories.recordings.recordings(Int.MAX_VALUE).first().size)
        println("every recording of $CALLS calls: $reads")
    }

    @Test
    fun listsReadConsentRecordsTogether() = runTest(timeout = 5.minutes) {
        val rig = filled(600)
        val reads = Reads(rig)

        val recorded = rig.repositories.recordings.recordings(PAGE).first()

        assertEquals(PAGE, recorded.size)
        assertEquals("$reads", 2, reads.queries)
        reads.clear()

        val written = rig.repositories.notes.list(limit = PAGE).first()

        assertEquals(PAGE, written.count { it.consent.size == 1 })
        assertEquals("$reads", 2, reads.queries)
    }

    @Test
    fun searchTakesOnePageAtATimeAndKeepsNothing() = runTest(timeout = 5.minutes) {
        val rig = filled(CALLS)
        val reads = Reads(rig)

        // Said once, in the oldest call, so that every call is looked through.
        val hits = rig.repositories.notes.search("walrus", 100)

        assertEquals(listOf(CallId("live-0")), hits.map { it.call })
        assertEquals(LineId("line-${LINES - 1}"), hits.single().line)
        assertTrue("$reads", reads.largest <= maxOf(SEARCH_CALLS, SEARCH_ROWS))
        assertEquals("$reads", CALLS, reads.rows.getValue(Tables.NOTES))
        assertEquals("$reads", CALLS * LINES, reads.rows.getValue(Tables.LINE))
        // One for each page of notes, and one for each call's lines and each full page of those.
        val pages = CALLS / SEARCH_CALLS + 1
        assertTrue("$reads", reads.queries <= pages + CALLS + CALLS * LINES / SEARCH_ROWS)
        println("search of $CALLS calls and ${CALLS * LINES} lines for a rare word: $reads")
        val first = reads.queries

        reads.clear()
        rig.repositories.notes.search("walrus", 100)

        // Nothing opened was kept, so the same is read again.
        assertEquals("$reads", first, reads.queries)
    }

    @Test
    fun searchStopsWhenItHasEnough() = runTest(timeout = 5.minutes) {
        val rig = filled(600)
        val reads = Reads(rig)

        val hits = rig.repositories.notes.search("ordinary", 20)

        assertEquals((599 downTo 580).map { CallId("live-$it") }, hits.map { it.call })
        assertEquals("$reads", SEARCH_CALLS, reads.rows.getValue(Tables.NOTES))
        assertEquals("$reads", SEARCH_CALLS * LINES, reads.rows.getValue(Tables.LINE))

        reads.clear()
        assertEquals(20, rig.repositories.notes.search("caller", 20, listOf(SearchField.Name)).size)

        assertEquals("A match in the notes needs no transcript: $reads", 1, reads.queries)
    }

    @Test
    fun aCancelledSearchStopsReading() = runTest(timeout = 5.minutes) {
        val rig = filled(600)
        var queries = 0
        var found: Int? = null
        val search = launch(start = CoroutineStart.LAZY) {
            found = rig.repositories.notes.search("walrus", 100).size
        }
        rig.onSelect = { _, _ -> if (++queries == 3) search.cancel() }

        search.start()
        search.join()

        assertEquals(null, found)
        assertTrue("$queries", queries <= 4)
    }

    @Test
    fun aLongTranscriptIsReadInPagesAndItsEarliestMatchWins() = runTest(timeout = 5.minutes) {
        val rig = filled(1)
        val call = CallId("live-0")
        val recording = rig.repositories.recordings.forCall(call).first().single()
        val lines = (0 until 3 * SEARCH_ROWS).map {
            val words = if (it == 10 || it == 2 * SEARCH_ROWS + 5) "needle" else "hay"
            // The later row was said earlier.
            val at = if (it == 10) 5_000L else it.toLong()
            TranscriptLine(LineId("long-$it"), Duration.ofSeconds(at), Speaker.Me, words)
        }
        // Appended one by one, so that rows keep the order given here.
        val proof = TranscriptProof.StoredRecording(recording.id)
        rig.repositories.transcripts.delete(call)
        lines.forEach { rig.repositories.transcripts.append(call, it, proof) }
        val reads = Reads(rig)

        val hit = rig.repositories.notes.search("needle", 5).single()

        assertEquals(LineId("long-${2 * SEARCH_ROWS + 5}"), hit.line)
        assertTrue("$reads", reads.largest <= SEARCH_ROWS)
        assertEquals("$reads", lines.size, reads.rows.getValue(Tables.LINE))
    }

    @Test
    fun callsOfTheSameMomentAreEachFoundOnce() = runTest(timeout = 5.minutes) {
        val rig = Rig(this, MemoryEnvironment()).open()
        val calls = (1..3 * SEARCH_CALLS + 7).map { CallId("tie-$it") }
        calls.forEach { rig.repositories.notes.create(it, SavedCall(Party.Hidden, firstCall, Duration.ZERO, "Tie")) }

        val hits = rig.repositories.notes.search("tie", 1_000)

        assertEquals(calls.reversed(), hits.map { it.call })
    }
}
