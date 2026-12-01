package dev.smartdialer.recording

import dev.smartdialer.domain.data.NoConsentException
import dev.smartdialer.domain.recording.RecordingGrant
import dev.smartdialer.model.CallId
import dev.smartdialer.model.ConsentRecord
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.Recording
import dev.smartdialer.model.RecordingId
import dev.smartdialer.model.SavedCall
import dev.smartdialer.storage.db.RecordingWriter
import dev.smartdialer.testing.data.FakeRepositories
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.Duration
import java.time.Instant

/** Recordings saved in the fake repositories, refusing a withdrawn grant as storage does. */
internal class FakeRecordingWriter(private val data: FakeRepositories) : RecordingWriter {
    private val calls = MutableStateFlow<Map<RecordingId, SavedCall>>(emptyMap())
    private var number = 0

    /** Runs in the middle of saving a new recording. */
    var whileSaving: () -> Unit = {}

    suspend fun all(): List<Recording> = data.recordings.recordings(Int.MAX_VALUE).first()

    override fun consent(call: CallId): Flow<List<ConsentRecord>> =
        data.recordings.forCall(call).map { all -> all.map { it.consent } }

    override fun savedCall(id: RecordingId): Flow<SavedCall?> = calls.map { it[id] }

    override suspend fun recordConsent(grant: RecordingGrant) = Unit

    override suspend fun startRecording(
        grant: RecordingGrant,
        call: SavedCall,
        audio: FileRef,
        startedAt: Instant,
    ): Recording {
        if (!grant.isActive) throw NoConsentException("Withdrawn.")
        whileSaving()
        // All or nothing: withdrawn in the middle saves nothing.
        if (!grant.isActive) throw NoConsentException("Withdrawn.")
        val recording = Recording(
            RecordingId("recording-${++number}"),
            grant.call,
            startedAt,
            Duration.ZERO,
            audio,
            grant.consent,
            complete = false,
        )
        calls.value = calls.value + (recording.id to call)
        data.recordings.put(recording)
        return recording
    }

    override suspend fun finishRecording(id: RecordingId, duration: Duration, call: SavedCall?): Boolean =
        change(id) { it.copy(duration = duration, complete = true) }

    override suspend fun interruptRecording(id: RecordingId, duration: Duration): Boolean =
        change(id) { it.copy(duration = duration, complete = false) }

    private suspend fun change(id: RecordingId, change: (Recording) -> Recording): Boolean {
        val old = all().firstOrNull { it.id == id } ?: return false
        data.recordings.put(change(old))
        return true
    }
}
