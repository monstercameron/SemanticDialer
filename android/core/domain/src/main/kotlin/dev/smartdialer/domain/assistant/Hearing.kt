// Hearing the caller under one permission to record: one capture, shared by the saved audio and the
// live transcript. Nothing here exists before a RecordingGrant does.

package dev.smartdialer.domain.assistant

import dev.smartdialer.domain.data.NoConsentException
import dev.smartdialer.domain.data.TranscriptProof
import dev.smartdialer.domain.recording.AudioSide
import dev.smartdialer.domain.recording.CallAudioChunk
import dev.smartdialer.domain.recording.RecordingGrant
import dev.smartdialer.domain.recording.captureWhileGranted
import dev.smartdialer.domain.speech.AudioChunk
import dev.smartdialer.domain.speech.TranscriptEvent
import dev.smartdialer.model.LineId
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration

/** How much sound may wait for a slow transcript before the oldest is skipped. */
private const val WAITING_CHUNKS = 512

/** What the conversation hears about while listening. */
internal sealed interface Signal {
    /** The caller made a sound or said something. */
    data object Activity : Signal

    data class Pressed(val reply: Reply) : Signal

    data class Broke(val failure: AssistantFailure) : Signal
}

internal class Hearing(
    private val ports: AssistantPorts,
    private val grant: RecordingGrant,
    private val header: HeardHeader,
    private val scope: CoroutineScope,
    /** Whether the sound itself is to be saved from the start. See [keepAudio]. */
    private var keeping: Boolean,
    /** How far into the call the capture began. */
    private val offset: Duration,
    private val show: (AssistantLine) -> Unit,
    private val signal: (Signal) -> Unit,
) {
    private var entry: Deferred<HeardEntry?>? = null
    private val toKeep = Channel<CallAudioChunk>(Channel.UNLIMITED)
    private val toWrite = Channel<AudioChunk>(WAITING_CHUNKS, BufferOverflow.DROP_OLDEST)
    private var pump: Job? = null
    private var keeper: Job? = null
    private var writer: Job? = null

    /** Rises each time the caller is heard. */
    var activity = 0
        private set
    var lastActivity: Duration = Duration.ZERO
        private set

    /** When sound last arrived, or when listening began. */
    var lastSound: Duration = ports.time.elapsed()
        private set
    private var heardFor: Duration = Duration.ZERO
    private var keptFor: Duration = Duration.ZERO

    /** The caller's lines that were saved, in the order first heard. */
    private val saved = LinkedHashMap<LineId, String>()
    private val unfinished = mutableSetOf<LineId>()
    private var closing = false
    private var soundOver = false
    private var transcriptBroke = false
    private var storageBroke = false

    val permission: RecordingGrant get() = grant

    /** Makes the saved entry and starts listening. False when nothing can be saved. */
    suspend fun begin(): Boolean {
        // In its own job, so that an entry made while the conversation ends is still settled.
        val opening = scope.async {
            try {
                ports.archive.open(grant, header)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }
        entry = opening
        val made = withTimeoutOrNull(ports.limits.preparing.toMillis()) { opening.await() } ?: return false
        if (closing) return false
        lastSound = ports.time.elapsed()
        if (keeping) keeper = scope.launch { keep(made) }
        writer = scope.launch { write() }
        pump = scope.launch { listen() }
        return true
    }

    /** From now on the sound is saved too, as for a message left during screening. */
    suspend fun keepAudio() {
        if (keeping || closing) return
        val made = entry?.await() ?: return
        keeping = true
        keeper = scope.launch { keep(made) }
    }

    private suspend fun listen() {
        try {
            ports.capture.captureWhileGranted(grant).collect { chunk ->
                if (chunk.side == AudioSide.Me || !grant.isActive) return@collect
                lastSound = ports.time.elapsed()
                heardFor += chunk.duration
                if (keeping && toKeep.trySend(chunk).isSuccess) keptFor += chunk.duration
                toWrite.trySend(chunk.toSpeechAudio())
                if (chunk.isAudible()) heard()
            }
            if (!closing) signal(Signal.Broke(AssistantFailure.CaptureFailed))
        } catch (cancelled: CancellationException) {
            currentCoroutineContext().ensureActive()
            signal(Signal.Broke(AssistantFailure.CaptureFailed))
        } catch (_: Exception) {
            if (!closing) signal(Signal.Broke(AssistantFailure.CaptureFailed))
        } finally {
            soundOver = true
            toKeep.close()
            toWrite.close()
        }
    }

    private suspend fun keep(made: HeardEntry) {
        try {
            made.keepAudio(toKeep.receiveAsFlow())
            // Returning while sound is still coming means it is not being saved.
            if (!closing && !soundOver) broken()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            broken()
        }
    }

    private fun broken() {
        storageBroke = true
        if (!closing) signal(Signal.Broke(AssistantFailure.StorageFailed))
    }

    private suspend fun write() {
        try {
            ports.speechToText.live(toWrite.receiveAsFlow(), Speaker.Them).collect { event ->
                when (event) {
                    is TranscriptEvent.Partial -> take(event.line, final = false)
                    is TranscriptEvent.Final -> take(event.line, final = true)
                    is TranscriptEvent.Skipped -> Unit
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            transcriptBroke = true
            if (!closing) signal(Signal.Broke(AssistantFailure.TranscriptFailed))
        }
    }

    private suspend fun take(heard: TranscriptLine, final: Boolean) {
        if (!grant.isActive || heard.text.isBlank()) return
        val line = heard.copy(at = heard.at + offset)
        show(AssistantLine(line.id, line.speaker, line.text, line.at, final))
        unfinished += line.id
        heard()
        if (final && save(line)) {
            unfinished -= line.id
            saved[line.id] = line.text
        }
    }

    /** Adds a line to the call's transcript, if recording is still allowed. */
    suspend fun save(line: TranscriptLine): Boolean = try {
        val done = withTimeoutOrNull(ports.limits.flush.toMillis()) {
            ports.transcripts.append(grant.call, line, TranscriptProof.LiveCall(grant))
        }
        if (done == null) broken()
        done != null
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: NoConsentException) {
        false
    } catch (_: Exception) {
        broken()
        false
    }

    private fun heard() {
        activity++
        lastActivity = ports.time.elapsed()
        signal(Signal.Activity)
    }

    /** Stops taking sound at once. */
    fun cut() {
        closing = true
        pump?.cancel()
        toKeep.close()
        toWrite.close()
    }

    /** Stops taking sound and, while recording is still allowed, lets unfinished words be saved. */
    suspend fun drain() {
        cut()
        withTimeoutOrNull(ports.limits.flush.toMillis()) { writer?.join() }
    }

    /**
     * Finishes the saved entry after [cut]: kept if the caller was heard and something of it was
     * saved, otherwise removed. True when kept.
     */
    suspend fun settle(complete: Boolean, answeredByUser: Boolean): Boolean {
        val limit = ports.limits.flush.toMillis()
        withTimeoutOrNull(limit) { listOfNotNull(writer, keeper).joinAll() }
        val audioSettled = keeper?.isCompleted != false
        writer?.cancel()
        keeper?.cancel()
        val made = withTimeoutOrNull(limit) { entry?.await() } ?: run {
            entry?.cancel()
            return false
        }
        val words = saved.values.joinToString("\n").ifEmpty { null }
        val audio = !keptFor.isZero && !storageBroke
        val keep = activity > 0 && (audio || words != null)
        return try {
            if (keep) {
                made.finish(
                    HeardContents(
                        duration = if (keptFor.isZero) heardFor else keptFor,
                        transcript = words,
                        complete = complete && audioSettled && !storageBroke,
                        transcriptComplete = !transcriptBroke && unfinished.isEmpty(),
                        answeredByUser = answeredByUser,
                    ),
                )
            } else {
                made.discard()
            }
            keep
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
    }
}
