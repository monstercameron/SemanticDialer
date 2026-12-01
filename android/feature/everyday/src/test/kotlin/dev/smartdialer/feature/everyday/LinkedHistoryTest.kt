// Records saved under a live call's id show on the history row of that call.

package dev.smartdialer.feature.everyday

import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.CallNotes
import dev.smartdialer.model.ConsentRecord
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Recording
import dev.smartdialer.model.RecordingId
import dev.smartdialer.model.SavedCall
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

class LinkedHistoryTest {
    private val start = Instant.parse("2026-03-10T14:00:00Z")
    private val party = Party.Known(PhoneNumber("+15125550134"))

    @Test
    fun aRecordingMadeDuringACallShowsOnItsRowAndNotOnItsOwn() {
        val entry = CallEntry(CallId("log:1"), party, CallKind.Incoming, start, Duration.ofMinutes(2))
        val live = CallId("live:9")
        val notes = CallNotes(live, SavedCall(party, start.plusSeconds(12), Duration.ofMinutes(2)))
        fun recording(id: String, seconds: Long) = Recording(
            RecordingId(id),
            live,
            start.plusSeconds(20),
            Duration.ofSeconds(seconds),
            FileRef(id),
            ConsentRecord.NoticeGiven(Duration.ofSeconds(8)),
        )

        val rows = historyRows(
            PersonRecords(listOf(entry), listOf(notes), listOf(recording("a", 30), recording("b", 15))),
            ZoneOffset.UTC,
        )

        val row = rows.single() as HistoryRow.Calls
        assertEquals(RecordingNote(live, Duration.ofSeconds(45), summary = false), row.recording)
        assertEquals(live, row.notes)
    }
}
