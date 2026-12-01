// Where messages and screenings are saved: encrypted voice messages with the consent record of the
// grant they were heard under. The entry is made before anything is written, its sound goes into an
// encrypted file as it arrives, and its words are saved while the permission still stands.

package dev.smartdialer.assistant

import dev.smartdialer.domain.assistant.AssistantArchive
import dev.smartdialer.domain.assistant.HeardContents
import dev.smartdialer.domain.assistant.HeardEntry
import dev.smartdialer.domain.assistant.HeardHeader
import dev.smartdialer.domain.data.MessageFilter
import dev.smartdialer.domain.data.MessageRepository
import dev.smartdialer.domain.data.TranscriptProof
import dev.smartdialer.domain.data.TranscriptRepository
import dev.smartdialer.domain.platform.IdSource
import dev.smartdialer.domain.recording.CallAudioChunk
import dev.smartdialer.domain.recording.RecordingGrant
import dev.smartdialer.model.CallId
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.LineId
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.MessageOrigin
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.model.VoiceMessage
import dev.smartdialer.platform.audio.AudioFailure
import dev.smartdialer.platform.audio.record.AudioEntry
import dev.smartdialer.platform.audio.record.AudioLedger
import dev.smartdialer.platform.audio.record.RecordingResult
import dev.smartdialer.recording.StoredSound
import dev.smartdialer.storage.db.MessageWriter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import java.io.IOException
import java.time.Duration

/** The saved data messages go into. */
internal class MessageData(val writer: MessageWriter, val messages: MessageRepository)

/** Saves sound that arrives under a grant to an encrypted file, entered through a ledger. */
internal fun interface MessageSound {
    suspend fun save(grant: RecordingGrant, ledger: AudioLedger, audio: Flow<CallAudioChunk>): RecordingResult
}

/** A message that was kept. */
internal data class KeptMessage(val id: MessageId, val answeredByUser: Boolean)

/**
 * [AssistantArchive] over the saved data. Main thread only.
 *
 * @param data the saved data, or null while it cannot be used
 * @param missingWords told of a saved sound whose words may be incomplete
 */
internal class AppAssistantArchive(
    private val data: suspend () -> MessageData?,
    private val sound: MessageSound,
    private val ids: IdSource,
    private val missingWords: (MessageId, FileRef) -> Unit = { _, _ -> },
) : AssistantArchive {
    /** The messages being taken now, by call. */
    private val open = HashMap<CallId, Entry>()
    private val inHand = HashSet<MessageId>()
    private val kept = HashMap<CallId, KeptMessage>()

    override suspend fun open(grant: RecordingGrant, header: HeardHeader): HeardEntry {
        val into = checkNotNull(data()) { "The saved data cannot be used." }
        val message = VoiceMessage(
            id = MessageId(ids.newId()),
            party = header.party,
            receivedAt = header.receivedAt,
            duration = Duration.ZERO,
            origin = header.origin,
            call = header.call,
        )
        // In hand before it exists, so that repairing never takes it for an abandoned one.
        inHand.add(message.id)
        var made = false
        try {
            // Refuses, saving nothing, when the grant was withdrawn.
            made = into.writer.addMessage(message, grant)
            check(made) { "The message could not be made." }
        } finally {
            if (!made) inHand.remove(message.id)
        }
        kept.remove(header.call)
        return Entry(into, message.id, grant).also { open[header.call] = it }
    }

    /** The message kept for [call], once. */
    fun takeKept(call: CallId): KeptMessage? = kept.remove(call)

    /** A caller's line was saved to the transcript: the message gets the words, while it may. */
    suspend fun heard(call: CallId, line: TranscriptLine, grant: RecordingGrant) {
        open[call]?.heard(line, grant)
    }

    private inner class Entry(
        private val into: MessageData,
        private val id: MessageId,
        /** The permission the entry was made under, which its sound is saved under too. */
        private val permission: RecordingGrant,
    ) : HeardEntry {
        private val words = LinkedHashMap<LineId, TranscriptLine>()
        private var saved: FileRef? = null

        suspend fun heard(line: TranscriptLine, grant: RecordingGrant) {
            words[line.id] = line
            val text = words.values.sortedBy { it.at }.joinToString("\n") { it.text }
            attempt { into.writer.setMessageTranscript(id, text, grant) }
        }

        override suspend fun keepAudio(audio: Flow<CallAudioChunk>) {
            var collected = false
            val watched = flow {
                collected = true
                audio.collect { emit(it) }
            }
            val result = sound.save(permission, ledger(), watched)
            val failure = when (result) {
                is RecordingResult.Saved -> null
                is RecordingResult.Incomplete -> result.failure
                is RecordingResult.Nothing -> result.failure
            }
            if (failure == AudioFailure.StorageFailed || failure == AudioFailure.Failed) {
                throw IOException("The sound could not be saved.")
            }
            // Withdrawn before it began: the rest is let go by, so that the sound is not held up.
            if (!collected) audio.collect()
        }

        private fun ledger() = AudioLedger { grant, file, _ ->
            check(into.writer.attachMessageAudio(id, file, grant)) { "The message takes no sound." }
            saved = file
            object : AudioEntry {
                // The length is written when the message is finished.
                override suspend fun finished(duration: Duration) = Unit

                override suspend fun interrupted(duration: Duration, failure: AudioFailure) = Unit

                override suspend fun discard() {
                    into.writer.detachMessageAudio(id)
                    saved = null
                }
            }
        }

        override suspend fun finish(contents: HeardContents) {
            try {
                into.writer.finishMessage(id, contents.duration)
                val audio = saved
                val text = contents.transcript
                // Without stored sound, only what was written under the permission stays.
                if (text != null && audio != null) attempt { into.writer.setMessageTranscript(id, text) }
                if (contents.answeredByUser) attempt { into.messages.markRead(id) }
                kept[permission.call] = KeptMessage(id, contents.answeredByUser)
                if (audio != null && !contents.transcriptComplete) missingWords(id, audio)
            } finally {
                release()
            }
        }

        override suspend fun discard() {
            try {
                into.messages.delete(id)
            } finally {
                release()
            }
        }

        private fun release() {
            if (open[permission.call] === this) open.remove(permission.call)
            inHand.remove(id)
        }
    }

    /**
     * Repairs what a process that stopped left unfinished: a message with sound gets its length, and
     * one with neither sound nor words is removed.
     */
    suspend fun recover(held: suspend (FileRef) -> StoredSound) {
        val from = data() ?: return
        val taken = MessageFilter(origins = setOf(MessageOrigin.TakenHere, MessageOrigin.Screened))
        for (message in from.messages.messages(taken, Int.MAX_VALUE).first()) {
            // A length is written only when a message ends, so none means that it never did.
            if (!message.duration.isZero || message.id in inHand) continue
            var hasSound = false
            val audio = message.audio
            if (audio != null) {
                when (val stored = held(audio)) {
                    is StoredSound.Holds -> {
                        hasSound = true
                        from.writer.finishMessage(message.id, stored.duration)
                    }

                    StoredSound.Missing, StoredSound.Empty -> from.writer.detachMessageAudio(message.id)

                    StoredSound.Unreadable -> hasSound = true
                }
            }
            if (!hasSound && message.transcript == null) from.messages.delete(message.id)
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun attempt(action: suspend () -> Unit) {
        try {
            action()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // The permission was withdrawn, or the write failed: what is saved stays as it is.
        }
    }
}

/** The transcripts the assistant writes to: the caller's lines also go onto their message. */
internal class HeardWords(
    private val saved: TranscriptRepository,
    private val heard: suspend (CallId, TranscriptLine, RecordingGrant) -> Unit,
) : TranscriptRepository by saved {
    override suspend fun append(id: CallId, line: TranscriptLine, proof: TranscriptProof) {
        saved.append(id, line, proof)
        if (proof is TranscriptProof.LiveCall && line.speaker == Speaker.Them) heard(id, line, proof.grant)
    }
}
