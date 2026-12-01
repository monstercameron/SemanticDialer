package dev.smartdialer.platform.audio.record

import dev.smartdialer.domain.data.NoConsentException
import dev.smartdialer.domain.export.MediaKind
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.domain.recording.AudioSide
import dev.smartdialer.domain.recording.CallAudioCapture
import dev.smartdialer.domain.recording.CallAudioChunk
import dev.smartdialer.domain.recording.RecordingGrant
import dev.smartdialer.domain.recording.captureWhileGranted
import dev.smartdialer.model.FileRef
import dev.smartdialer.platform.audio.AudioFailure
import dev.smartdialer.platform.audio.CallAudioException
import dev.smartdialer.platform.audio.store.RecordingFiles
import dev.smartdialer.platform.audio.store.SidesWriter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Duration
import java.time.Instant

/** The saved entry of one sound, such as a recording or a message. Tell it one thing, once. */
interface AudioEntry {
    /** All of it was saved. */
    suspend fun finished(duration: Duration)

    /** It was cut short or lacks a side: what there is stays, marked incomplete. */
    suspend fun interrupted(duration: Duration, failure: AudioFailure)

    /** No sound was saved at all, so no entry should remain. */
    suspend fun discard()
}

/**
 * Where entries are kept. The app connects it to storage, whose writers refuse a withdrawn grant
 * by themselves.
 */
fun interface AudioLedger {
    /**
     * Makes an unfinished entry for [audio], before any of it is written. Throws
     * [NoConsentException] when the grant no longer allows it.
     */
    suspend fun begin(grant: RecordingGrant, audio: FileRef, startedAt: Instant): AudioEntry
}

/** What came of one recording. */
sealed interface RecordingResult {
    data class Saved(val audio: FileRef, val duration: Duration) : RecordingResult

    data class Incomplete(val audio: FileRef, val duration: Duration, val failure: AudioFailure) : RecordingResult

    /** No file was kept. */
    data class Nothing(val failure: AudioFailure?) : RecordingResult
}

/**
 * Saves the sound of a call to an encrypted file while a grant lasts, one channel for each of
 * [sides] in that order. Nothing is captured, and no file is made, without an active grant.
 */
class CallRecorder internal constructor(
    private val capture: CallAudioCapture,
    private val sides: List<AudioSide>,
    private val files: RecordingFiles,
    private val ledger: AudioLedger,
    private val time: TimeSource,
    private val dispatchers: AppDispatchers,
    private val kind: MediaKind,
    private val sampleRate: Int,
) {
    /**
     * Records until the grant is withdrawn or the capture ends. Cancelling it stops the recording
     * and marks it incomplete.
     */
    suspend fun record(grant: RecordingGrant): RecordingResult {
        if (!grant.isActive) return RecordingResult.Nothing(AudioFailure.GrantInactive)
        return save(grant, capture.captureWhileGranted(grant))
    }

    /**
     * Saves sound that someone else captured under [grant], until [audio] ends: for a caller whose
     * one capture also feeds something else. Nothing is written once the grant is withdrawn, and
     * [audio] is still collected to its end then. Without an active grant nothing is collected.
     */
    suspend fun save(grant: RecordingGrant, audio: Flow<CallAudioChunk>): RecordingResult {
        if (!grant.isActive) return RecordingResult.Nothing(AudioFailure.GrantInactive)
        val file: FileRef
        val entry: AudioEntry
        try {
            file = files.newFile(kind)
            entry = ledger.begin(grant, file, time.now())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: NoConsentException) {
            return RecordingResult.Nothing(AudioFailure.GrantInactive)
        } catch (_: Exception) {
            return RecordingResult.Nothing(AudioFailure.StorageFailed)
        }
        var writer: SidesWriter? = null
        var failure: AudioFailure? = AudioFailure.Failed
        var result: RecordingResult? = null
        try {
            failure = try {
                audio.collect { chunk ->
                    withContext(dispatchers.io) {
                        // Asked at the last moment: nothing is written after a withdrawal.
                        if (grant.isActive) {
                            val open = writer ?: SidesWriter(files.write(file), sides, sampleRate).also { writer = it }
                            open.add(chunk)
                        }
                    }
                }
                null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failed: CallAudioException) {
                failed.failure
            } catch (_: IOException) {
                AudioFailure.StorageFailed
            } catch (_: Exception) {
                AudioFailure.Failed
            }
        } finally {
            withContext(NonCancellable) { result = settle(file, entry, writer, failure) }
        }
        return checkNotNull(result)
    }

    private suspend fun settle(
        file: FileRef,
        entry: AudioEntry,
        writer: SidesWriter?,
        captureFailure: AudioFailure?,
    ): RecordingResult {
        var failure = captureFailure
        if (writer != null) {
            try {
                withContext(dispatchers.io) { writer.close() }
            } catch (_: Exception) {
                failure = AudioFailure.StorageFailed
            }
        }
        val duration = writer?.duration ?: Duration.ZERO
        return try {
            if (writer == null || duration.isZero) {
                withContext(dispatchers.io) { files.delete(file) }
                entry.discard()
                RecordingResult.Nothing(failure)
            } else {
                // A side that never made a sound may not pass for a complete recording.
                val why = failure ?: AudioFailure.SideMissing.takeIf { writer.silentSides.isNotEmpty() }
                if (why == null) {
                    entry.finished(duration)
                    RecordingResult.Saved(file, duration)
                } else {
                    entry.interrupted(duration, why)
                    RecordingResult.Incomplete(file, duration, why)
                }
            }
        } catch (_: Exception) {
            if (writer == null) {
                RecordingResult.Nothing(AudioFailure.StorageFailed)
            } else {
                RecordingResult.Incomplete(file, duration, AudioFailure.StorageFailed)
            }
        }
    }
}
