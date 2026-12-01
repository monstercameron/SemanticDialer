// What the assistant saves and says, with the app's own archive, history and alert over fake storage
// that refuses what the real one refuses.

package dev.smartdialer.assistant

import dev.smartdialer.domain.assistant.AssistantFailure
import dev.smartdialer.domain.assistant.AssistantOutcome
import dev.smartdialer.domain.assistant.AssistantPhase
import dev.smartdialer.domain.assistant.AssistantPorts
import dev.smartdialer.domain.assistant.AssistantReport
import dev.smartdialer.domain.assistant.CallAssistant
import dev.smartdialer.domain.assistant.MessageTrigger
import dev.smartdialer.domain.assistant.RingReason
import dev.smartdialer.domain.data.MessageFilter
import dev.smartdialer.domain.data.NoConsentException
import dev.smartdialer.domain.recording.CallAudioChunk
import dev.smartdialer.domain.recording.RecordingGrant
import dev.smartdialer.model.CallId
import dev.smartdialer.model.ConsentRecord
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.MessageOrigin
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.VoiceMessage
import dev.smartdialer.platform.audio.AudioFailure
import dev.smartdialer.platform.audio.record.AudioLedger
import dev.smartdialer.platform.audio.record.RecordingResult
import dev.smartdialer.recording.StoredSound
import dev.smartdialer.storage.db.MessageWriter
import dev.smartdialer.testing.SequentialIds
import dev.smartdialer.testing.assistant.AssistantRig
import dev.smartdialer.testing.assistant.STRANGER
import dev.smartdialer.testing.data.FakeRepositories
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

private val CALL = CallId("call")

/** Messages in the fake repositories, refusing what the real database refuses. */
private class FakeMessageWriter(private val data: FakeRepositories) : MessageWriter {
    private suspend fun find(id: MessageId) = data.messages.message(id).first()

    private suspend fun change(id: MessageId, change: (VoiceMessage) -> VoiceMessage): Boolean {
        val old = find(id) ?: return false
        data.messages.put(change(old))
        return true
    }

    private fun require(grant: RecordingGrant) {
        if (!grant.isActive) throw NoConsentException("Withdrawn.")
    }

    override suspend fun addMessage(message: VoiceMessage, grant: RecordingGrant?): Boolean {
        require(checkNotNull(grant))
        if (find(message.id) != null) return false
        data.messages.put(message.copy(consent = grant.consent))
        return true
    }

    override suspend fun finishMessage(id: MessageId, duration: Duration) = change(id) { it.copy(duration = duration) }

    override suspend fun attachMessageAudio(id: MessageId, audio: FileRef, grant: RecordingGrant): Boolean {
        require(grant)
        if (find(id)?.audio != null) return false
        return change(id) { it.copy(audio = audio) }
    }

    override suspend fun detachMessageAudio(id: MessageId): Boolean =
        find(id)?.audio != null && change(id) { it.copy(audio = null) }

    override suspend fun setMessageTranscript(id: MessageId, transcript: String, grant: RecordingGrant?): Boolean {
        if (grant != null) {
            require(grant)
        } else if (find(id)?.audio == null) {
            throw NoConsentException("No stored audio.")
        }
        return change(id) { it.copy(transcript = transcript) }
    }
}

/** Saves sound as the real recorder does: only while the grant lasts, and nothing when there is none. */
private class FakeSound : MessageSound {
    var fails = false
    var saved: Duration = Duration.ZERO

    override suspend fun save(
        grant: RecordingGrant,
        ledger: AudioLedger,
        audio: Flow<CallAudioChunk>,
    ): RecordingResult {
        if (!grant.isActive) return RecordingResult.Nothing(AudioFailure.GrantInactive)
        val file = FileRef("sealed-message-1")
        val entry = ledger.begin(grant, file, Instant.EPOCH)
        if (fails) {
            entry.discard()
            return RecordingResult.Nothing(AudioFailure.StorageFailed)
        }
        audio.collect { if (grant.isActive) saved += it.duration }
        return if (saved.isZero) {
            entry.discard()
            RecordingResult.Nothing(null)
        } else {
            entry.finished(saved)
            RecordingResult.Saved(file, saved)
        }
    }
}

private class FakeNotices : AssistantNotices {
    val messages = mutableListOf<MessageId>()
    val answered = mutableListOf<AssistantReport>()

    override fun newMessage(report: AssistantReport, name: String?, message: MessageId) {
        messages += message
    }

    override fun answered(report: AssistantReport, name: String?, hasNotes: Boolean) {
        answered += report
    }
}

private class Kept(val rig: AssistantRig, private val test: TestScope) {
    val data = FakeRepositories()
    val sound = FakeSound()
    val notices = FakeNotices()
    val missing = mutableListOf<MessageId>()
    val device = FakeAlertDevice()
    val alert = RingingAlert(device) {}
    var usable = true
    val writer = FakeMessageWriter(data)

    val archive = AppAssistantArchive(
        { MessageData(writer, data.messages).takeIf { usable } },
        sound,
        SequentialIds("message"),
    ) { id, _ -> missing += id }

    val history = AppAssistantHistory(data.notes, { null }, archive::takeKept, { it.name }, notices)

    private val rigged = rig.ports

    /** The rig's parts, with the app's own archive, history and alert. */
    private val ports = AssistantPorts(
        telecom = rigged.telecom,
        ownership = rigged.ownership,
        recorder = rigged.recorder,
        voice = rigged.voice,
        speechToText = rigged.speechToText,
        injector = rigged.injector,
        capture = rigged.capture,
        transcripts = HeardWords(rigged.transcripts, archive::heard),
        archive = archive,
        history = history,
        alert = alert,
        spam = spamReports(data.rules),
        abilities = rigged.abilities,
        emergency = rigged.emergency,
        screening = rigged.screening,
        takeMessage = rigged.takeMessage,
        openings = rigged.openings,
        ids = rigged.ids,
        time = rigged.time,
        missedWords = rigged.missedWords,
    )

    val assistant = CallAssistant(ports, test.backgroundScope)

    fun ring() {
        rig.phone.ring()
        rig.run()
    }

    fun takeMessage() {
        ring()
        assertNull(assistant.takeMessage(CALL, STRANGER, MessageTrigger.Rule))
        untilListening()
    }

    fun screen() {
        ring()
        assertNull(assistant.screen(CALL, STRANGER))
        untilListening()
    }

    fun untilListening() = rig.until { assistant.state.value?.phase == AssistantPhase.Listening }

    fun says(words: String) {
        rig.caller.talk()
        rig.advance(600)
        rig.transcriber.hear(words)
        rig.run()
    }

    fun end() {
        rig.seconds(1)
        rig.phone.remove(CALL)
        rig.seconds(15)
    }

    fun <T> now(read: suspend () -> T): T {
        var value: T? = null
        test.backgroundScope.launch { value = read() }
        rig.run()
        @Suppress("UNCHECKED_CAST")
        return value as T
    }

    fun messages(): List<VoiceMessage> = now { data.messages.messages(MessageFilter(), 10).first() }
}

@OptIn(ExperimentalCoroutinesApi::class)
private fun kept(body: Kept.() -> Unit) = runTest(StandardTestDispatcher()) {
    Kept(AssistantRig(this, backgroundScope), this).body()
}

class AssistantKeepingTest {
    @Test
    fun `a message is saved with its sound, its words and why it was allowed`() = kept {
        takeMessage()
        says("It’s Sam.")
        says("Call me.")
        end()

        val message = messages().single()
        assertEquals(MessageOrigin.TakenHere, message.origin)
        assertEquals(CALL, message.call)
        assertEquals("It’s Sam.\nCall me.", message.transcript)
        assertNotNull(message.audio)
        assertTrue(message.consent is ConsentRecord.NoticeGiven)
        assertEquals(sound.saved, message.duration)
        assertTrue(message.unread)
        assertEquals(listOf(message.id), notices.messages)
        assertTrue(notices.answered.isEmpty())
        assertEquals(listOf("TakingMessage"), now { data.notes.notes(CALL).first() }?.tags?.toList())
        assertTrue(missing.isEmpty())
    }

    @Test
    fun `screening without kept audio still keeps the words heard under the permission`() = kept {
        screen()
        says("A delivery.")
        rig.phone.userMutes(false)
        assertTrue(assistant.takeOver(CALL))
        rig.seconds(15)

        val message = messages().single()
        assertEquals(MessageOrigin.Screened, message.origin)
        assertEquals("A delivery.", message.transcript)
        assertNull(message.audio)
        assertEquals("The user was there", false, message.unread)
        assertTrue(notices.messages.isEmpty())
        assertTrue(notices.answered.isEmpty())
    }

    @Test
    fun `a saved message with a transcript gap is queued to be written down again`() = kept {
        takeMessage()
        says("Before")
        rig.transcriber.skip(Duration.ofMillis(600), Duration.ofMillis(400))
        rig.run()
        says("After")
        end()

        val message = messages().single()
        assertNotNull(message.audio)
        assertTrue(rig.saved().any { it.isGap })
        // Where the mark falls among the lines follows the moments the fake recognizer gave them.
        assertTrue(message.transcript.orEmpty().lines().containsAll(listOf("Before", "Skipped 400 ms", "After")))
        assertTrue(message.transcript.orEmpty().endsWith("After"))
        assertEquals(listOf(message.id), missing)
    }

    @Test
    fun `a caller who says nothing leaves no message`() = kept {
        takeMessage()
        rig.seconds(60)
        assertTrue(messages().isEmpty())
        assertTrue(notices.messages.isEmpty())
        assertEquals(AssistantOutcome.NothingSaid, notices.answered.single().outcome)
    }

    @Test
    fun `sound that cannot be saved rings the user`() = kept {
        sound.fails = true
        ring()
        assertNull(assistant.takeMessage(CALL, STRANGER, MessageTrigger.Rule))
        rig.until { device.shown.isNotEmpty() }
        assertEquals(RingReason.Failed(AssistantFailure.StorageFailed), device.shown.first())
        end()
        assertTrue(messages().all { it.audio == null })
        assertTrue(device.quiet)
    }

    @Test
    fun `saved data that cannot be used rings the user and keeps nothing`() = kept {
        usable = false
        ring()
        assertNull(assistant.takeMessage(CALL, STRANGER, MessageTrigger.Rule))
        rig.until { device.shown.isNotEmpty() }
        assertEquals(RingReason.Failed(AssistantFailure.StorageFailed), device.shown.first())
        assertTrue(rig.caller.captured.isEmpty())
        end()
        assertTrue(messages().isEmpty())
    }

    @Test
    fun `report spam blocks the number once`() = kept {
        screen()
        assertTrue(assistant.reportSpam(CALL))
        rig.seconds(15)
        val reports = spamReports(data.rules)
        val number = PhoneNumber("+1 (415) 555-0112")
        now {
            reports.report(CALL, Party.Known(number))
            reports.report(CALL, Party.Known(PhoneNumber("+14155550112")))
            reports.report(CALL, Party.Hidden)
        }
        val blocked = now { data.rules.rules().first() }.blockedNumbers
        // The caller of the screened call, and the number above.
        assertEquals(2, blocked.size)
        assertTrue(notices.answered.isEmpty() && notices.messages.isEmpty())
    }

    @Test
    fun `what a stopped process left unfinished is repaired`() = kept {
        fun left(id: String, audio: String?, words: String?) = VoiceMessage(
            MessageId(id),
            Party.Hidden,
            Instant.EPOCH,
            Duration.ZERO,
            MessageOrigin.TakenHere,
            transcript = words,
            audio = audio?.let(::FileRef),
            call = CallId(id),
        )
        data.messages.put(left("sound", "holds", null))
        data.messages.put(left("gone", "missing", null))
        data.messages.put(left("words", "missing", "Hello"))
        data.messages.put(left("nothing", null, null))

        now {
            archive.recover { file ->
                if (file.value == "holds") StoredSound.Holds(Duration.ofSeconds(4)) else StoredSound.Missing
            }
        }

        val after = messages().associateBy { it.id.value }
        assertEquals(setOf("sound", "words"), after.keys)
        assertEquals(Duration.ofSeconds(4), after.getValue("sound").duration)
        assertNull(after.getValue("words").audio)
    }
}
