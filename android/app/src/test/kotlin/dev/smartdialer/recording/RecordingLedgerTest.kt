package dev.smartdialer.recording

import dev.smartdialer.domain.data.NoConsentException
import dev.smartdialer.domain.data.NotesEdit
import dev.smartdialer.domain.recording.Reading
import dev.smartdialer.model.CallId
import dev.smartdialer.model.ConsentRecord
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.Party
import dev.smartdialer.model.Recording
import dev.smartdialer.model.RecordingId
import dev.smartdialer.model.RecordingSettings
import dev.smartdialer.model.Retention
import dev.smartdialer.model.SavedCall
import dev.smartdialer.platform.audio.AudioFailure
import dev.smartdialer.testing.data.FakeRepositories
import dev.smartdialer.testing.platform.TestTimeSource
import dev.smartdialer.testing.recording.grantRecording
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.Duration
import java.time.Instant

private val CALL = CallId("live:7")
private val START: Instant = Instant.parse("2026-12-01T18:00:00Z")
private val SAVED = SavedCall(Party.Hidden, START, Duration.ZERO)
private val AUDIO = FileRef("sealed-recording-a")

@OptIn(ExperimentalCoroutinesApi::class)
class RecordingLedgerTest {
    private val data = FakeRepositories()
    private val writer = FakeRecordingWriter(data)
    private val into = RecordingData(writer, data.recordings, data.notes)
    private val inHand = RecordingsInHand()
    private val jobs = mutableListOf<RecordingId>()

    private fun ledger() = RecordingLedger({ into }, inHand, SAVED) { id, _ -> jobs += id }

    @Test
    fun aFinishedRecordingHasNotesAndIsHandedOn() = runTest {
        val grant = grantRecording(CALL).grant
        val entry = ledger().begin(grant, AUDIO, START)
        val id = writer.all().single().id
        assertTrue(id in inHand)
        assertTrue(jobs.isEmpty())
        entry.finished(Duration.ofSeconds(8))
        assertFalse(id in inHand)
        assertEquals(listOf(id), jobs)
        assertTrue(writer.all().single().complete)
        assertEquals(CALL, data.notes.notes(CALL).first()?.id)
        noteCallLength(into, CALL, Duration.ofSeconds(90))
        assertEquals(Duration.ofSeconds(90), data.notes.notes(CALL).first()?.call?.duration)
    }

    @Test
    fun aCutShortRecordingKeepsItsLengthAndStaysIncomplete() = runTest {
        val entry = ledger().begin(grantRecording(CALL).grant, AUDIO, START)
        entry.interrupted(Duration.ofSeconds(3), AudioFailure.Stalled)
        val recording = writer.all().single()
        assertFalse(recording.complete)
        assertEquals(Duration.ofSeconds(3), recording.duration)
        assertEquals(1, jobs.size)
    }

    @Test
    fun aGrantWithdrawnWhileSavingLeavesNothing() = runTest {
        val allowed = grantRecording(CALL)
        writer.whileSaving = { allowed.controller.stop(CALL) }
        try {
            ledger().begin(allowed.grant, AUDIO, START)
            fail("A withdrawn grant must save nothing.")
        } catch (_: NoConsentException) {
            // Expected.
        }
        assertTrue(writer.all().isEmpty())
        assertNull(data.notes.notes(CALL).first())
        assertTrue(jobs.isEmpty())
    }

    @Test
    fun aDiscardedEntryTakesItsEmptyNotesWithIt() = runTest {
        ledger().begin(grantRecording(CALL).grant, AUDIO, START).discard()
        assertTrue(writer.all().isEmpty())
        assertNull(data.notes.notes(CALL).first())
    }

    @Test
    fun aDiscardedEntryKeepsNotesTheUserWrote() = runTest {
        val entry = ledger().begin(grantRecording(CALL).grant, AUDIO, START)
        data.notes.apply(CALL, NotesEdit.SetNote("ring back"))
        entry.discard()
        assertEquals("ring back", data.notes.notes(CALL).first()?.note)
    }

    private fun recording(id: String, started: Instant, length: Long = 0, complete: Boolean = false) = Recording(
        RecordingId(id),
        CallId("call-$id"),
        started,
        Duration.ofSeconds(length),
        FileRef("sealed-recording-$id"),
        ConsentRecord.NoNotice(Duration.ZERO),
        complete,
    )

    private fun TestScope.upkeep(
        sounds: Map<String, StoredSound> = emptyMap(),
        retention: Reading<RecordingSettings> = Reading.Value(RecordingSettings()),
    ) = RecordingUpkeep(
        { into },
        { file -> sounds[file.value.removePrefix("sealed-recording-")] ?: StoredSound.Missing },
        { retention },
        inHand,
        TestTimeSource(testScheduler, START),
        { id, _ -> jobs += id },
    )

    @Test
    fun whatAStoppedProcessLeftIsKeptOrRemoved() = runTest {
        listOf("sound", "none", "empty", "locked", "busy").forEach { data.recordings.put(recording(it, START)) }
        data.recordings.put(recording("done", START, length = 4, complete = true))
        data.recordings.put(recording("cut", START, length = 2))
        inHand.add(RecordingId("busy"))
        upkeep(
            mapOf(
                "sound" to StoredSound.Holds(Duration.ofSeconds(11)),
                "empty" to StoredSound.Empty,
                "locked" to StoredSound.Unreadable,
            ),
        ).recover()

        val left = writer.all().associateBy { it.id.value }
        assertEquals(setOf("sound", "locked", "busy", "done", "cut"), left.keys)
        assertEquals(Duration.ofSeconds(11), left.getValue("sound").duration)
        assertFalse(left.getValue("sound").complete)
        assertEquals(listOf(RecordingId("sound")), jobs)
    }

    @Test
    fun oldRecordingsAreDeletedAsChosen() = runTest {
        data.recordings.put(recording("old", START.minus(Duration.ofDays(31)), 60, complete = true))
        data.recordings.put(recording("new", START.minus(Duration.ofDays(29)), 60, complete = true))
        data.recordings.put(recording("busy", START.minus(Duration.ofDays(40))))
        inHand.add(RecordingId("busy"))

        upkeep(retention = Reading.Value(RecordingSettings(retention = Retention.Never))).deleteOld()
        upkeep(retention = Reading.Unreadable).deleteOld()
        assertEquals(3, writer.all().size)

        upkeep(retention = Reading.Value(RecordingSettings(retention = Retention.Month))).deleteOld()
        assertEquals(setOf("new", "busy"), writer.all().map { it.id.value }.toSet())
    }
}
