// Where recordings are entered into the saved data, and looked after afterwards: what a process
// that died left unfinished, and what the user's retention choice says to delete.

package dev.smartdialer.recording

import dev.smartdialer.domain.data.CallNotesRepository
import dev.smartdialer.domain.data.NotesEdit
import dev.smartdialer.domain.data.RecordingRepository
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.domain.recording.Reading
import dev.smartdialer.domain.recording.RecordingGrant
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallNotes
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.Recording
import dev.smartdialer.model.RecordingId
import dev.smartdialer.model.RecordingSettings
import dev.smartdialer.model.SavedCall
import dev.smartdialer.platform.audio.AudioFailure
import dev.smartdialer.platform.audio.record.AudioEntry
import dev.smartdialer.platform.audio.record.AudioLedger
import dev.smartdialer.storage.db.RecordingWriter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/** The saved data recording writes to. [writer] is only there when the saved data can be used. */
internal class RecordingData(
    val writer: RecordingWriter,
    val recordings: RecordingRepository,
    val notes: CallNotesRepository,
)

/**
 * The recordings being written now. Nothing else may repair, delete or work on them. [lock] keeps
 * a new entry from being taken for an abandoned one before it is in hand.
 */
internal class RecordingsInHand {
    private val ids = ConcurrentHashMap.newKeySet<RecordingId>()
    private val lock = Mutex()

    operator fun contains(id: RecordingId): Boolean = id in ids

    fun add(id: RecordingId) {
        ids.add(id)
    }

    fun remove(id: RecordingId) {
        ids.remove(id)
    }

    suspend fun <T> locked(block: suspend () -> T): T = lock.withLock { block() }
}

/** [AudioLedger] over the saved data, for one recording of the call that [call] describes. */
internal class RecordingLedger(
    private val data: suspend () -> RecordingData?,
    private val inHand: RecordingsInHand,
    private val call: SavedCall,
    /** A recording has sound saved, and may be worked on. */
    private val saved: (RecordingId, CallId) -> Unit,
) : AudioLedger {
    override suspend fun begin(grant: RecordingGrant, audio: FileRef, startedAt: Instant): AudioEntry {
        val into = checkNotNull(data()) { "The saved data cannot be used." }
        // Refuses, saving nothing, when the grant was withdrawn.
        val recording = inHand.locked {
            into.writer.startRecording(grant, call, audio, startedAt).also { inHand.add(it.id) }
        }
        // The recording stands without its notes; they only give it a page.
        val madeNotes = attempt {
            val missing = into.notes.notes(grant.call).first() == null
            if (missing) into.notes.create(grant.call, call)
            missing
        } == true
        return Entry(into, recording, madeNotes)
    }

    private inner class Entry(
        private val into: RecordingData,
        private val recording: Recording,
        private val madeNotes: Boolean,
    ) : AudioEntry {
        override suspend fun finished(duration: Duration) = settle {
            into.writer.finishRecording(recording.id, duration)
        }

        override suspend fun interrupted(duration: Duration, failure: AudioFailure) = settle {
            into.writer.interruptRecording(recording.id, duration)
        }

        private suspend fun settle(write: suspend () -> Unit) {
            try {
                write()
            } finally {
                // If the write failed, the entry stays unfinished and is repaired at the next start.
                inHand.remove(recording.id)
            }
            saved(recording.id, recording.call)
        }

        override suspend fun discard() {
            try {
                into.recordings.delete(recording.id)
                val notes = into.notes.notes(recording.call).first()
                val others = into.recordings.forCall(recording.call).first()
                if (madeNotes && others.isEmpty() && notes?.untouched() == true) {
                    into.notes.delete(recording.call)
                }
            } finally {
                inHand.remove(recording.id)
            }
        }
    }
}

private fun CallNotes.untouched() = summary.isEmpty() && nextSteps.isEmpty() && note.isEmpty() &&
    timedNotes.isEmpty() && highlights.isEmpty() && tags.isEmpty()

private suspend fun <T> attempt(action: suspend () -> T): T? = try {
    action()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}

/** Puts the length of a call that has ended on its notes. */
internal suspend fun noteCallLength(data: RecordingData, call: CallId, lasted: Duration) {
    val notes = data.notes.notes(call).first() ?: return
    data.notes.apply(call, NotesEdit.SetCall(notes.call.copy(duration = lasted)))
}

/** What a recording's file holds. */
internal sealed interface StoredSound {
    data class Holds(val duration: Duration) : StoredSound

    data object Missing : StoredSound

    /** There is a file with no sound in it. */
    data object Empty : StoredSound

    /** It cannot be read now. It is left alone. */
    data object Unreadable : StoredSound
}

/** Looks after saved recordings. Both functions may run at any time, also while one is made. */
internal class RecordingUpkeep(
    private val data: suspend () -> RecordingData?,
    private val sound: suspend (FileRef) -> StoredSound,
    /** The user's recording choices. */
    private val settings: suspend () -> Reading<RecordingSettings>,
    private val inHand: RecordingsInHand,
    private val time: TimeSource,
    private val saved: (RecordingId, CallId) -> Unit,
) {
    /**
     * Finishes what a process that stopped left unfinished: a recording with sound keeps it, marked
     * incomplete, and one without any is removed.
     */
    suspend fun recover() {
        val from = data() ?: return
        for (found in from.recordings.recordings(Int.MAX_VALUE).first().filter { it.abandoned() }) {
            inHand.locked {
                // Looked at again, now that no entry can be starting.
                val now = from.recordings.forCall(found.call).first().firstOrNull { it.id == found.id }
                if (now == null || !now.abandoned() || now.id in inHand) return@locked
                when (val held = sound(now.audio)) {
                    is StoredSound.Holds -> {
                        from.writer.interruptRecording(now.id, held.duration)
                        saved(now.id, now.call)
                    }

                    StoredSound.Missing, StoredSound.Empty -> from.recordings.delete(now.id)

                    StoredSound.Unreadable -> Unit
                }
            }
        }
    }

    // A length is written only when a recording ends, so none means that it never did.
    private fun Recording.abandoned() = !complete && duration.isZero

    /**
     * Deletes the recordings older than the user keeps them. Nothing is deleted while the choice
     * cannot be read. Notes and transcripts stay.
     */
    suspend fun deleteOld() {
        val chosen = (settings() as? Reading.Value)?.value ?: return
        val age = chosen.retention.maxAge ?: return
        val from = data() ?: return
        val cutoff = time.now().minus(age)
        from.recordings.recordings(Int.MAX_VALUE).first()
            .filter { it.id !in inHand && it.startedAt.plus(it.duration) < cutoff }
            .forEach { from.recordings.delete(it.id) }
    }
}
