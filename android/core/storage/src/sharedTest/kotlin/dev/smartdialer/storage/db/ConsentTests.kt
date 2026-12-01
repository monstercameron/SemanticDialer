package dev.smartdialer.storage.db

import dev.smartdialer.domain.data.NoConsentException
import dev.smartdialer.domain.data.NotesEdit
import dev.smartdialer.domain.data.SampleIdException
import dev.smartdialer.domain.data.TranscriptProof
import dev.smartdialer.domain.recording.Reading
import dev.smartdialer.domain.recording.RecordingGrant
import dev.smartdialer.domain.recording.RecordingState
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.CallId
import dev.smartdialer.model.ConsentAction
import dev.smartdialer.model.ConsentRecord
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.LineId
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.MessageOrigin
import dev.smartdialer.model.NoticeOccasion
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.PlaceSettings
import dev.smartdialer.model.RecordingId
import dev.smartdialer.model.RecordingRuleSettings
import dev.smartdialer.model.RecordingSettings
import dev.smartdialer.model.RegionCode
import dev.smartdialer.model.SAMPLE_ID_PREFIX
import dev.smartdialer.model.SavedCall
import dev.smartdialer.model.SpamCallerAction
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.Tone
import dev.smartdialer.model.ToneId
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.model.UnknownCallerAction
import dev.smartdialer.model.VoiceMessage
import dev.smartdialer.testing.recording.ONE_PARTY_NUMBER
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import kotlin.concurrent.thread

private val call = CallId("call-1")
private val started: Instant = Instant.parse("2026-12-01T18:00:00Z")
private val saved = SavedCall(
    Party.Known(PhoneNumber("4155550112"), PersonId("ada")),
    started,
    Duration.ofSeconds(90),
    "Ada",
)

private suspend inline fun <reified E : Throwable> throws(action: () -> Unit): E {
    try {
        action()
    } catch (e: Throwable) {
        if (e is E) return e
        throw e
    }
    throw AssertionError("Expected ${E::class.java.simpleName}")
}

/** What may be recorded and saved, and what happens when saved choices cannot be read. */
@OptIn(ExperimentalCoroutinesApi::class)
abstract class ConsentTests : DatabaseTest() {
    @Test
    fun removingSupersededLinesComparesWithCurrentLinesAndHighlights() = runTest {
        val rig = openRig()
        val transcripts = rig.repositories.transcripts
        val notes = rig.repositories.notes
        notes.create(call, saved)
        val writer = rig.storage.recordingWriter
        val recording = writer.startRecording(rig.grant(call), saved, FileRef("audio-1"), started)
        val proof = TranscriptProof.StoredRecording(recording.id)
        val heard = listOf("edited", "marked", "obsolete").mapIndexed { index, text ->
            TranscriptLine(LineId("live-$text"), Duration.ofSeconds(index.toLong()), Speaker.Them, text)
        }
        heard.forEach { transcripts.append(call, it, proof) }
        val snapshot = transcripts.lines(call).first()

        assertTrue(transcripts.correct(call, heard[0].id, "my correction"))
        assertTrue(notes.apply(call, NotesEdit.SetHighlight(heard[1].id, true)))
        val added = TranscriptLine(LineId("written"), Duration.ofSeconds(3), Speaker.Them, "new words")
        transcripts.append(call, added, proof)
        transcripts.removeSuperseded(call, snapshot, proof)

        val expected = listOf(heard[0].copy(correction = "my correction"), heard[1], added)
        assertEquals(expected, transcripts.lines(call).first())
        assertEquals(setOf(heard[1].id), notes.notes(call).first()?.highlights)
    }

    @Test
    fun aRecordingIsSavedWithItsConsentRecordAndKeepsItsOwnCopyOfTheCall() = runTest {
        val rig = openRig()
        val grant = rig.grant(call)
        val writer = rig.storage.recordingWriter

        val recording = writer.startRecording(grant, saved, FileRef("audio-1"), started)
        assertFalse(recording.complete)
        assertEquals(grant.consent, recording.consent)
        assertTrue(writer.finishRecording(recording.id, Duration.ofSeconds(80)))
        writer.recordConsent(grant)
        rig.repositories.notes.create(call, saved)
        rig.reopen()

        val stored = rig.repositories.recordings.forCall(call).first().single()
        assertEquals(recording.copy(duration = Duration.ofSeconds(80), complete = true), stored)
        assertEquals(saved, rig.storage.recordingWriter.savedCall(recording.id).first())
        assertEquals(listOf(grant.consent), rig.storage.recordingWriter.consent(call).first())
        assertEquals(listOf(grant.consent), rig.repositories.notes.notes(call).first()?.consent)
        assertEquals(1, rig.rows(Tables.CONSENT).size)
    }

    @Test
    fun aWithdrawnGrantSavesNoRecording() = runTest {
        val rig = openRig()
        val allowed = rig.allowed(call)
        allowed.controller.stop(call)

        throws<NoConsentException> {
            rig.storage.recordingWriter.startRecording(allowed.grant, saved, FileRef("audio-1"), started)
        }

        assertTrue(rig.rows(Tables.RECORDING).isEmpty())
        assertTrue(rig.rows(Tables.CONSENT).isEmpty())
    }

    @Test
    fun theDatabaseItselfRefusesARecordingWithoutAConsentRow() = runTest {
        val rig = openRig()
        val row = mapOf<String, Any?>(
            "item" to byteArrayOf(1),
            "live" to 1L,
            "call_key" to byteArrayOf(2),
            "time" to 0L,
            "file_key" to byteArrayOf(3),
            "body" to byteArrayOf(4),
        )

        throws<Exception> { rig.database.insert(Tables.RECORDING, row + ("consent_id" to 999L)) }
        throws<Exception> { rig.database.insert(Tables.RECORDING, row + ("consent_id" to null)) }

        assertTrue(rig.rows(Tables.RECORDING).isEmpty())
    }

    @Test
    fun aRecordingWhoseConsentCannotBeReadIsNotShown() = runTest {
        val rig = openRig()
        rig.storage.recordingWriter.startRecording(rig.grant(call), saved, FileRef("audio-1"), started)

        rig.damage(Tables.CONSENT)
        rig.reopen()

        assertTrue(rig.repositories.recordings.recordings(10).first().isEmpty())
        assertEquals(1, rig.rows(Tables.RECORDING).size)
        assertTrue(rig.storage.problems.value.any { it.kind == Tables.RECORDING })
    }

    @Test
    fun anAudioFileHasOneOwner() = runTest {
        val rig = openRig()
        val writer = rig.storage.recordingWriter
        val grant = rig.grant(call)
        writer.startRecording(grant, saved, FileRef("audio-1"), started)

        throws<FileInUseException> { writer.startRecording(grant, saved, FileRef("audio-1"), started) }
        throws<FileInUseException> {
            rig.storage.toneWriter.saveTone(Tone(ToneId("mine"), "Mine", FileRef("audio-1")))
        }

        assertEquals(1, rig.rows(Tables.RECORDING).size)
    }

    private fun taken(id: String = "m", audio: String? = "audio-$id") = VoiceMessage(
        MessageId(id),
        saved.party,
        started,
        Duration.ZERO,
        MessageOrigin.TakenHere,
        audio = audio?.let(::FileRef),
        call = call,
    )

    @Test
    fun aMessageTakenHereNeedsPermissionForItsAudioAndWords() = runTest {
        val rig = openRig()
        val writer = rig.storage.messageWriter
        val message = taken()
        val allowed = rig.allowed(call, occasion = NoticeOccasion.TakingMessage)
        val grant = allowed.grant
        val silent = rig.allowed(CallId("one"), ONE_PARTY_NUMBER).grant
        assertTrue(silent.consent is ConsentRecord.NoNotice)

        throws<NoConsentException> { writer.addMessage(message) }
        throws<NoConsentException> { writer.addMessage(message.copy(audio = null, transcript = "hi")) }
        throws<NoConsentException> { writer.addMessage(message.copy(audio = null, consent = grant.consent)) }
        throws<NoConsentException> { writer.addMessage(message.copy(call = CallId("other")), grant) }
        throws<NoConsentException> { writer.addMessage(message.copy(call = silent.call), silent) }
        assertTrue(rig.rows(Tables.MESSAGE).isEmpty())

        assertTrue(writer.addMessage(message, grant))
        assertFalse(writer.addMessage(message, grant))
        allowed.controller.end(call)
        // The length and the words from the stored audio follow once the call is over.
        assertTrue(writer.finishMessage(message.id, Duration.ofSeconds(5)))
        assertTrue(writer.setMessageTranscript(message.id, "hello"))
        rig.reopen()

        val stored = rig.repositories.messages.message(message.id).first()
        val expected = message.copy(consent = grant.consent, transcript = "hello", duration = Duration.ofSeconds(5))
        assertEquals(expected, stored)
    }

    @Test
    fun aWithdrawnOrStaleGrantSavesNoMessageOrRecording() = runTest {
        val rig = openRig()
        val messages = rig.storage.messageWriter
        val records = rig.storage.recordingWriter
        val ended = rig.allowed(call)
        ended.controller.end(call)
        val restarted = rig.allowed(call)
        restarted.controller.stop(call)
        restarted.controller.start(call)
        testScheduler.runCurrent()
        val current = (restarted.controller.state(call).value as RecordingState.Recording).grant

        listOf(ended.grant, restarted.grant).forEach { stale ->
            throws<NoConsentException> { messages.addMessage(taken(), stale) }
            throws<NoConsentException> { messages.addMessage(taken(audio = null), stale) }
            throws<NoConsentException> { records.startRecording(stale, saved, FileRef("a"), started) }
        }
        listOf(Tables.MESSAGE, Tables.RECORDING, Tables.CONSENT)
            .forEach { assertTrue(it, rig.rows(it).isEmpty()) }

        assertTrue(messages.addMessage(taken(), current))
        records.startRecording(current, saved, FileRef("a"), started)
    }

    @Test
    fun permissionWithdrawnWhileSavingKeepsNothing() = runTest {
        val rig = openRig()
        val messages = rig.storage.messageWriter
        val transcripts = rig.repositories.transcripts
        val line = TranscriptLine(LineId("a"), Duration.ZERO, Speaker.Them, "hi")

        suspend fun withdrawnDuring(table: String, write: suspend (RecordingGrant) -> Unit) {
            val allowed = rig.allowed(call)
            var reached = false
            rig.onWrite = {
                if (it == table) {
                    reached = true
                    allowed.controller.stop(call)
                }
            }
            throws<NoConsentException> { write(allowed.grant) }
            rig.onWrite = {}
            assertTrue("The write to $table must have begun", reached)
        }

        withdrawnDuring(Tables.RECORDING) {
            rig.storage.recordingWriter.startRecording(it, saved, FileRef("a"), started)
        }
        withdrawnDuring(Tables.MESSAGE) { messages.addMessage(taken(), it) }
        withdrawnDuring(Tables.LINE) { transcripts.append(call, line, TranscriptProof.LiveCall(it)) }
        listOf(Tables.RECORDING, Tables.MESSAGE, Tables.LINE, Tables.CONSENT)
            .forEach { assertTrue(it, rig.rows(it).isEmpty()) }

        transcripts.append(call, line, rig.live(call))
        withdrawnDuring(Tables.LINE) {
            transcripts.replace(call, listOf(line.copy(id = LineId("b"))), TranscriptProof.LiveCall(it))
        }
        assertEquals(listOf(line), transcripts.lines(call).first())

        assertTrue(messages.addMessage(taken(), rig.grant(call)))
        withdrawnDuring(Tables.MESSAGE) { messages.setMessageTranscript(MessageId("m"), "late", it) }
        assertEquals(null, rig.repositories.messages.message(MessageId("m")).first()?.transcript)
    }

    @Test
    fun aWithdrawalBetweenTheLastCheckAndTheCommitKeepsNothing() = runTest {
        val rig = openRig()
        val messages = rig.storage.messageWriter
        val transcripts = rig.repositories.transcripts
        val line = TranscriptLine(LineId("a"), Duration.ZERO, Speaker.Them, "hi")

        suspend fun withdrawnAtCommit(write: suspend (RecordingGrant) -> Unit) {
            val allowed = rig.allowed(call)
            var reached = false
            rig.beforeCommit = {
                reached = true
                allowed.controller.stop(call)
            }
            throws<NoConsentException> { write(allowed.grant) }
            rig.beforeCommit = {}
            assertTrue("The write must have reached its commit", reached)
        }

        withdrawnAtCommit { rig.storage.recordingWriter.startRecording(it, saved, FileRef("a"), started) }
        withdrawnAtCommit { messages.addMessage(taken(), it) }
        withdrawnAtCommit { transcripts.append(call, line, TranscriptProof.LiveCall(it)) }
        withdrawnAtCommit { transcripts.replace(call, listOf(line), TranscriptProof.LiveCall(it)) }
        listOf(Tables.RECORDING, Tables.MESSAGE, Tables.LINE, Tables.CONSENT)
            .forEach { assertTrue(it, rig.rows(it).isEmpty()) }

        // What was saved before stays as it was.
        transcripts.append(call, line, rig.live(call))
        withdrawnAtCommit { transcripts.append(call, line.copy(text = "late"), TranscriptProof.LiveCall(it)) }
        withdrawnAtCommit {
            transcripts.append(call, line.copy(id = LineId("b")), TranscriptProof.LiveCall(it))
        }
        withdrawnAtCommit {
            transcripts.replace(call, listOf(line.copy(id = LineId("c"))), TranscriptProof.LiveCall(it))
        }
        assertEquals(listOf(line), transcripts.lines(call).first())
        assertEquals(1, rig.rows(Tables.CONSENT).size)

        val message = taken(audio = null)
        assertTrue(messages.addMessage(message, rig.grant(call)))
        withdrawnAtCommit { messages.setMessageTranscript(message.id, "late", it) }
        withdrawnAtCommit { messages.attachMessageAudio(message.id, FileRef("late"), it) }
        val kept = rig.repositories.messages.message(message.id).first()
        assertEquals(null, kept?.transcript)
        assertEquals(null, kept?.audio)
        // The file that was not kept is free again.
        assertTrue(messages.attachMessageAudio(message.id, FileRef("late"), rig.grant(call)))
        rig.reopen()
        assertEquals(listOf(line), rig.repositories.transcripts.lines(call).first())
    }

    /** The app's process ending at a chosen moment: nothing after it runs. */
    private class ProcessDied : Error()

    private val heard = TranscriptLine(LineId("a"), Duration.ZERO, Speaker.Them, "hi")

    /** Every kind of write a permission allows, with what must exist before it. */
    private fun permittedWrites(rig: Rig): List<Pair<suspend () -> Unit, suspend (RecordingGrant) -> Unit>> {
        val messages = rig.storage.messageWriter
        val transcripts = rig.repositories.transcripts
        val bare = taken(audio = null)
        val nothing: suspend () -> Unit = {}
        val message: suspend () -> Unit = { messages.addMessage(bare, rig.grant(call)) }
        return listOf(
            nothing to { it -> rig.storage.recordingWriter.startRecording(it, saved, FileRef("a"), started) },
            nothing to { it -> messages.addMessage(taken(), it) },
            nothing to { it -> transcripts.append(call, heard, TranscriptProof.LiveCall(it)) },
            nothing to { it -> transcripts.replace(call, listOf(heard), TranscriptProof.LiveCall(it)) },
            message to { it -> messages.attachMessageAudio(bare.id, FileRef("late"), it) },
            message to { it -> messages.setMessageTranscript(bare.id, "late", it) },
        )
    }

    private val guarded = listOf(Tables.RECORDING, Tables.MESSAGE, Tables.LINE, Tables.CONSENT)

    /** Everything stored about calls, as it is on disk now. */
    private fun stored(rig: Rig): List<String> = guarded.flatMap { table ->
        rig.database.select(table).map { row ->
            "$table ${row.id} ${row.long("live")} ${row.blob("body").contentToString()}"
        }
    }

    @Test
    fun noSavedStateEverHoldsAnythingOfAWithdrawnWrite() = runTest {
        repeat(6) { index ->
            val rig = openRig()
            val (prepare, write) = permittedWrites(rig)[index]
            prepare()
            val before = stored(rig)
            val allowed = rig.allowed(call)
            // What is on disk after each save, which is what a restart would find.
            val states = mutableListOf<List<String>>()
            rig.beforeCommit = { allowed.controller.stop(call) }
            rig.afterCommit = { states.add(stored(rig)) }

            throws<NoConsentException> { write(allowed.grant) }

            rig.beforeCommit = {}
            rig.afterCommit = {}
            states.forEach { assertEquals("write $index", before, it) }
            assertEquals("write $index", before, stored(rig))
        }
    }

    @Test
    fun aProcessThatDiesAroundAWithdrawalLeavesNothingOfTheWrite() = runTest {
        repeat(6) { index ->
            // Death before the decision, and death right after anything at all is saved.
            listOf(true, false).forEach { early ->
                val rig = openRig()
                val (prepare, write) = permittedWrites(rig)[index]
                prepare()
                val before = stored(rig)
                val allowed = rig.allowed(call)
                rig.beforeCommit = {
                    allowed.controller.stop(call)
                    if (early) throw ProcessDied()
                }
                rig.afterCommit = { throw ProcessDied() }

                val failure = runCatching { write(allowed.grant) }.exceptionOrNull()

                assertTrue("$failure", failure is ProcessDied || failure is NoConsentException)
                rig.beforeCommit = {}
                rig.afterCommit = {}
                rig.reopen()
                assertEquals("write $index", before, stored(rig))
            }
        }
    }

    @Test
    fun aProcessThatDiesAtTheCommitLeavesTheWriteWholeOrNotAtAll() = runTest {
        repeat(6) { index ->
            listOf(true, false).forEach { saves ->
                val rig = openRig()
                val (prepare, write) = permittedWrites(rig)[index]
                prepare()
                val before = stored(rig)
                val grant = rig.grant(call)
                var committed: List<String>? = null
                if (saves) {
                    rig.afterCommit = {
                        committed = stored(rig)
                        throw ProcessDied()
                    }
                } else {
                    rig.duringCommit = { throw ProcessDied() }
                }

                throws<ProcessDied> { write(grant) }

                rig.duringCommit = {}
                rig.afterCommit = {}
                rig.reopen()
                if (saves) assertTrue("write $index", stored(rig) != before)
                assertEquals("write $index", committed ?: before, stored(rig))
            }
        }
    }

    @Test
    fun anotherThreadReadingDuringAWithdrawnWriteSeesNoneOfIt() = runTest {
        val rig = openRig()
        val allowed = rig.allowed(call)
        var seen: List<String>? = null
        var reader: Thread? = null
        rig.beforeCommit = {
            if (reader == null) {
                // A read that does not wait for the write has finished by the time the join gives up.
                reader = thread { seen = stored(rig) }.apply { join(200) }
                allowed.controller.stop(call)
            }
        }

        throws<NoConsentException> {
            rig.repositories.transcripts.append(call, heard, TranscriptProof.LiveCall(allowed.grant))
        }

        rig.beforeCommit = {}
        checkNotNull(reader).join()
        assertEquals(emptyList<String>(), seen)
    }

    @Test
    fun aWithdrawalFromAnotherThreadWaitsForACommitAlreadyUnderWay() = runTest {
        val rig = openRig()
        val allowed = rig.allowed(call)
        var stopping: Thread? = null
        var heldBack = false
        rig.duringCommit = {
            if (stopping == null) {
                val stop = thread { allowed.controller.stop(call) }.apply { join(200) }
                heldBack = stop.isAlive && allowed.grant.isActive
                stopping = stop
            }
        }

        rig.repositories.transcripts.append(call, heard, TranscriptProof.LiveCall(allowed.grant))

        rig.duringCommit = {}
        checkNotNull(stopping).join()
        assertTrue("The withdrawal must wait for the commit", heldBack)
        assertFalse(allowed.grant.isActive)
        assertEquals(listOf(heard), rig.repositories.transcripts.lines(call).first())
        // From then on nothing more is saved.
        assertFalse(allowed.grant.commitWhileActive { throw AssertionError("Committed after a withdrawal") })
    }

    @Test
    fun finishingAfterAWithdrawalOnlyClosesAnOpenRecordingOnce() = runTest {
        val rig = openRig()
        val writer = rig.storage.recordingWriter
        val allowed = rig.allowed(call)
        val recording = writer.startRecording(allowed.grant, saved, FileRef("audio-1"), started)
        val cut = writer.startRecording(allowed.grant, saved, FileRef("audio-2"), started)
        allowed.controller.stop(call)

        assertTrue(writer.finishRecording(recording.id, Duration.ofSeconds(5)))
        assertFalse(writer.finishRecording(recording.id, Duration.ofSeconds(500)))
        assertTrue(writer.interruptRecording(cut.id, Duration.ofSeconds(3)))
        assertFalse(writer.finishRecording(cut.id, Duration.ofSeconds(500)))
        assertFalse(writer.finishRecording(RecordingId("none"), Duration.ofSeconds(1)))

        val stored = rig.repositories.recordings.forCall(call).first().associateBy { it.id }
        assertEquals(recording.copy(duration = Duration.ofSeconds(5), complete = true), stored[recording.id])
        assertEquals(cut.copy(duration = Duration.ofSeconds(3)), stored[cut.id])
        assertEquals(saved, writer.savedCall(recording.id).first())
    }

    @Test
    fun wordsWithoutStoredAudioNeedTheCallToBeUp() = runTest {
        val rig = openRig()
        val messages = rig.storage.messageWriter
        val allowed = rig.allowed(call, occasion = NoticeOccasion.Screening)
        val screened = taken(audio = null)
        messages.addMessage(screened, allowed.grant)

        assertTrue(messages.setMessageTranscript(screened.id, "heard", allowed.grant))
        throws<NoConsentException> {
            messages.setMessageTranscript(screened.id, "other", rig.grant(CallId("other")))
        }
        throws<NoConsentException> { messages.setMessageTranscript(screened.id, "later") }
        allowed.controller.end(call)
        throws<NoConsentException> { messages.setMessageTranscript(screened.id, "later", allowed.grant) }

        assertEquals("heard", rig.repositories.messages.message(screened.id).first()?.transcript)
    }

    @Test
    fun soundJoinsATakenMessageOnlyUnderItsPermissionAndCanBeTakenOffAgain() = runTest {
        val rig = openRig()
        val writer = rig.storage.messageWriter
        val allowed = rig.allowed(call, occasion = NoticeOccasion.TakingMessage)
        val message = taken(audio = null)
        val audio = FileRef("audio-later")
        writer.addMessage(message, allowed.grant)

        throws<NoConsentException> { writer.attachMessageAudio(message.id, audio, rig.grant(CallId("other"))) }
        assertTrue(writer.attachMessageAudio(message.id, audio, allowed.grant))
        assertFalse(writer.attachMessageAudio(message.id, FileRef("audio-second"), allowed.grant))
        allowed.controller.end(call)
        assertEquals(audio, rig.repositories.messages.message(message.id).first()?.audio)

        assertTrue(writer.detachMessageAudio(message.id))
        assertFalse(writer.detachMessageAudio(message.id))
        assertEquals(null, rig.repositories.messages.message(message.id).first()?.audio)
        throws<NoConsentException> { writer.attachMessageAudio(message.id, audio, allowed.grant) }
    }

    @Test
    fun heardWordsKeepTheirConsentRecordAsLongAsTheyAreSaved() = runTest {
        val rig = openRig()
        val transcripts = rig.repositories.transcripts
        val line = TranscriptLine(LineId("a"), Duration.ZERO, Speaker.Them, "hi")
        val grant = rig.grant(call)

        transcripts.append(call, line, TranscriptProof.LiveCall(grant))
        transcripts.append(call, line.copy(id = LineId("b")), TranscriptProof.LiveCall(grant))

        assertEquals(listOf(grant.consent), rig.storage.recordingWriter.consent(call).first())
        // A consent record alone is no stored recording.
        throws<NoConsentException> {
            transcripts.append(call, line, TranscriptProof.StoredRecording(RecordingId("none")))
        }
        transcripts.delete(call)
        assertTrue(rig.rows(Tables.CONSENT).isEmpty())
    }

    @Test
    fun aRecordingWithUnreadableConsentGivesNoWords() = runTest {
        val rig = openRig()
        val recording = rig.storage.recordingWriter
            .startRecording(rig.grant(call), saved, FileRef("audio-1"), started)
        rig.damage(Tables.CONSENT)
        val line = TranscriptLine(LineId("a"), Duration.ZERO, Speaker.Them, "hi")

        throws<NoConsentException> {
            rig.repositories.transcripts.append(call, line, TranscriptProof.StoredRecording(recording.id))
        }

        assertTrue(rig.rows(Tables.LINE).isEmpty())
    }

    @Test
    fun aBareMessageGetsNoWordsAndCarrierVoicemailNeedsNoPermission() = runTest {
        val rig = openRig()
        val writer = rig.storage.messageWriter
        val bare = VoiceMessage(MessageId("bare"), Party.Hidden, started, Duration.ZERO, MessageOrigin.Screened)
        val carrier = VoiceMessage(
            MessageId("carrier"),
            Party.Hidden,
            started,
            Duration.ofSeconds(3),
            MessageOrigin.CarrierVoicemail,
            audio = FileRef("voicemail"),
        )

        assertTrue(writer.addMessage(bare))
        assertTrue(writer.addMessage(carrier))

        throws<NoConsentException> { writer.setMessageTranscript(bare.id, "words") }
        assertTrue(writer.setMessageTranscript(carrier.id, "words"))
    }

    @Test
    fun theAddedWritesRefuseSampleIds() = runTest {
        val rig = openRig()
        val sample = "${SAMPLE_ID_PREFIX}x"
        val grant = rig.grant(call)
        val sampleGrant = rig.grant(CallId(sample))
        val records = rig.storage.recordingWriter
        val messages = rig.storage.messageWriter
        val tones = rig.storage.toneWriter
        val message = VoiceMessage(MessageId("m"), Party.Hidden, started, Duration.ZERO, MessageOrigin.TakenHere)
        val person = Party.Known(PhoneNumber("4155550112"), PersonId(sample))
        val writes: List<suspend () -> Unit> = listOf(
            { records.recordConsent(sampleGrant) },
            { records.startRecording(sampleGrant, saved, FileRef("a"), started) },
            { records.startRecording(grant, saved, FileRef(sample), started) },
            { records.startRecording(grant, saved.copy(party = person), FileRef("a"), started) },
            { messages.addMessage(message.copy(id = MessageId(sample))) },
            { messages.addMessage(message.copy(party = person)) },
            { messages.addMessage(message.copy(call = CallId(sample))) },
            { messages.setMessageTranscript(MessageId(sample), "x") },
            { messages.setMessageTranscript(MessageId("m"), "x", sampleGrant) },
            { messages.finishMessage(MessageId(sample), Duration.ZERO) },
            { tones.saveTone(Tone(ToneId(sample), "x", FileRef("t"))) },
            { tones.saveTone(Tone(ToneId("t"), "x", FileRef(sample))) },
            { tones.deleteTone(ToneId(sample)) },
        )

        writes.forEach { write -> throws<SampleIdException> { write() } }

        listOf(Tables.CONSENT, Tables.RECORDING, Tables.MESSAGE, Tables.TONE)
            .forEach { assertTrue(it, rig.rows(it).isEmpty()) }
    }

    @Test
    fun unreadableRecordingChoicesStopRecordingAndAreNotWrittenOver() = runTest {
        val rig = openRig()
        val chosen = RecordingRuleSettings(oneParty = ConsentAction.Off, stricterRegions = setOf(RegionCode("US-TX")))
        rig.repositories.settings.recordingRules.update { chosen }
        assertEquals(Reading.Value(chosen), rig.storage.consent.recordingRules().first())
        val item = mapOf<String, Any?>("item" to "recordingRules".toByteArray())

        rig.damage(Tables.SETTING, item)
        val damaged = rig.rows(Tables.SETTING, item).single().blob("body")
        rig.reopen()

        val settings = rig.repositories.settings
        assertEquals(NOTHING_RECORDED, settings.recordingRules.value.value)
        assertEquals(Reading.Unreadable, rig.storage.consent.recordingRules().first())
        assertEquals(Reading.Unreadable, rig.storage.consent.recordingSettings().first())
        assertEquals(setOf(GuardedArea.RecordingChoices), rig.storage.consent.unreadable().first())
        assertTrue(rig.storage.problems.value.any { it.kind == Tables.SETTING })
        throws<UnreadableChoicesException> {
            settings.recordingRules.update { it.copy(oneParty = ConsentAction.Quiet) }
        }
        assertArrayEquals(damaged, rig.rows(Tables.SETTING, item).single().blob("body"))

        rig.storage.consent.acknowledge(GuardedArea.RecordingChoices)

        assertEquals(Reading.Value(NOTHING_RECORDED), rig.storage.consent.recordingRules().first())
        val rows = rig.rows(Tables.SETTING, item)
        assertEquals(listOf(0L, 1L), rows.map { it.long("live") })
        assertArrayEquals(damaged, rows.first().blob("body"))
        settings.recordingRules.update { it.copy(oneParty = ConsentAction.Quiet) }
        rig.reopen()
        assertEquals(
            Reading.Value(NOTHING_RECORDED.copy(oneParty = ConsentAction.Quiet)),
            rig.storage.consent.recordingRules().first(),
        )
    }

    @Test
    fun nothingIsRecordedOrAnsweredByItselfUntilSwitchedOn() = runTest {
        val rig = openRig()
        val settings = rig.repositories.settings
        val recording = settings.recording.value.value
        assertFalse(recording.unknownNumbers || recording.allContacts)
        assertTrue(recording.selectedPeople.isEmpty())
        val messages = settings.takeMessage.value.value
        assertFalse(messages.onMissed || messages.onDeclined)
        val screening = settings.screening.value.value
        assertFalse(screening.unknownCallers == UnknownCallerAction.Screen)
        assertFalse(screening.spamCallers == SpamCallerAction.Screen)
        assertTrue(settings.recordingRules.value.value.stricterRegions.isEmpty())

        // Changing something else switches nothing on.
        settings.recording.update { it.copy(summarize = false) }
        settings.takeMessage.update { it.copy(contactsGreetingOn = true) }
        assertFalse(settings.recording.value.value.unknownNumbers)
        assertFalse(settings.takeMessage.value.value.onMissed || settings.takeMessage.value.value.onDeclined)
    }

    @Test
    fun unreadableRecordingSettingsShowNothingTurnedOn() = runTest {
        val rig = openRig()
        rig.repositories.settings.recording.update { RecordingSettings(unknownNumbers = false) }

        rig.damage(Tables.SETTING, mapOf("item" to "recording".toByteArray()))
        rig.reopen()

        val shown = rig.repositories.settings.recording.value.value
        assertFalse(shown.unknownNumbers || shown.allContacts || shown.transcribe || shown.summarize)
        assertEquals(Reading.Unreadable, rig.storage.consent.recordingRules().first())
        throws<UnreadableChoicesException> {
            rig.repositories.settings.recording.update { it.copy(allContacts = true) }
        }
    }

    @Test
    fun anUnreadablePlaceStopsRecordingEvenAfterItIsSavedAgain() = runTest {
        val rig = openRig()
        val clinic = Place(PlaceId("clinic"), "Clinic", neverRecord = true)
        rig.repositories.places.save(clinic)
        assertEquals(Reading.Value(SavedPlaces(listOf(clinic), null)), rig.storage.consent.places().first())

        rig.damage(Tables.PLACE)
        val damaged = rig.rows(Tables.PLACE).single().blob("body")
        rig.reopen()

        assertEquals(Reading.Unreadable, rig.storage.consent.places().first())
        rig.repositories.places.save(Place(PlaceId("home"), "Home"))
        rig.repositories.places.save(clinic.copy(neverRecord = false))
        rig.repositories.places.delete(clinic.id)
        assertEquals(Reading.Unreadable, rig.storage.consent.places().first())
        assertTrue(rig.rows(Tables.PLACE).any { it.blob("body").contentEquals(damaged) })

        rig.storage.consent.acknowledge(GuardedArea.Places)

        assertTrue(rig.storage.consent.places().first() is Reading.Value)
        assertTrue(rig.rows(Tables.PLACE).any { it.blob("body").contentEquals(damaged) })
    }

    @Test
    fun unreadablePlaceChoiceOrAMissingChosenPlaceStopsRecording() = runTest {
        val rig = openRig()
        rig.repositories.settings.places.update { PlaceSettings(chosenPlace = PlaceId("gone")) }
        assertEquals(Reading.Unreadable, rig.storage.consent.places().first())

        rig.repositories.settings.places.update { PlaceSettings() }
        rig.damage(Tables.SETTING, mapOf("item" to "places".toByteArray()))
        rig.reopen()

        assertEquals(Reading.Unreadable, rig.storage.consent.places().first())
        assertFalse(rig.repositories.settings.places.value.value.tagging)
        // Deleting a place must not write over the choice.
        rig.repositories.places.delete(PlaceId("any"))
        assertEquals(Reading.Unreadable, rig.storage.consent.places().first())
    }

    @Test
    fun unreadablePersonChoicesMakeTheirRegionUnreadable() = runTest {
        val rig = openRig()
        val ada = PersonId("ada")
        rig.repositories.personPrefs.update(ada) { it.copy(region = RegionCode("US-CA")) }
        assertEquals(Reading.Value(RegionCode("US-CA")), rig.storage.consent.setRegion(ada).first())

        rig.damage(Tables.PERSON_PREF)
        rig.reopen()

        assertEquals(Reading.Unreadable, rig.storage.consent.setRegion(ada).first())
        rig.repositories.personPrefs.update(ada) { it.copy(note = "new") }
        assertEquals(Reading.Unreadable, rig.storage.consent.setRegion(ada).first())
        assertEquals(PersonPrefs(ada, note = "new"), rig.repositories.personPrefs.prefs(ada).first())
        assertEquals(2, rig.rows(Tables.PERSON_PREF).size)
        rig.storage.consent.acknowledge(GuardedArea.PersonChoices)
        assertEquals(Reading.Value(null), rig.storage.consent.setRegion(ada).first())
    }

    @Test
    fun unreadableBlockingRulesAreKeptAndStopRecording() = runTest {
        val rig = openRig()
        rig.repositories.rules.save(BlockingConfig(blockedNumbers = listOf(PhoneNumber("2125550199"))))

        rig.damage(Tables.BLOCKING)
        val damaged = rig.rows(Tables.BLOCKING).single().blob("body")
        rig.reopen()

        assertEquals(Reading.Unreadable, rig.storage.consent.blockingRules().first())
        assertEquals(Reading.Unreadable, rig.storage.consent.recordingRules().first())
        throws<UnreadableChoicesException> { rig.repositories.rules.update { it.copy(blockHidden = true) } }
        throws<UnreadableChoicesException> { rig.repositories.rules.save(BlockingConfig()) }
        assertArrayEquals(damaged, rig.rows(Tables.BLOCKING).single().blob("body"))

        rig.storage.consent.acknowledge(GuardedArea.BlockingRules)
        rig.repositories.rules.update { it.copy(blockHidden = true) }

        assertEquals(BlockingConfig(blockHidden = true), rig.repositories.rules.rules().first())
        assertEquals(2, rig.rows(Tables.BLOCKING).size)
        assertTrue(rig.storage.consent.recordingRules().first() is Reading.Value)
    }
}
