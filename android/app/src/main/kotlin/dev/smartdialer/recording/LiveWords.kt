// The live transcript: the sound of a recording, written down while it happens.

package dev.smartdialer.recording

import dev.smartdialer.domain.data.TranscriptProof
import dev.smartdialer.domain.data.TranscriptRepository
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.domain.recording.AudioSide
import dev.smartdialer.domain.recording.CallAudioChunk
import dev.smartdialer.domain.recording.RecordingGrant
import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.domain.speech.SpeechToText
import dev.smartdialer.domain.speech.TranscriptEvent
import dev.smartdialer.feature.calls.LiveCallWords
import dev.smartdialer.feature.calls.LiveTranscripts
import dev.smartdialer.feature.calls.LiveWordsProblem
import dev.smartdialer.model.CallId
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.platform.audio.speech.asSpeechAudio
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import kotlin.coroutines.CoroutineContext

/** Pieces of sound that may wait for the engine, about five seconds. Older ones are dropped. */
private const val WAITING_PIECES = 250

/**
 * Writes down a recording as it happens, for a call the user asked to read along with. It hears only
 * sound captured under a grant, and saves a finished line only while that grant still stands and the
 * user's choices ask for transcripts. [open], [begin], [end] and [forget] are for the main thread.
 */
internal class LiveWords(
    private val speech: () -> SpeechToText,
    private val transcripts: TranscriptRepository,
    private val scope: CoroutineScope,
    private val work: CoroutineContext,
    private val time: TimeSource,
) : LiveTranscripts,
    RecordingListener {
    private class Session(val grant: RecordingGrant, val connectedAt: Instant, val save: Boolean) {
        val sides = mapOf(Speaker.Them to side(), Speaker.Me to side())

        @Volatile
        var listening = false

        /** The time in the call at which the sound given to the engine begins. */
        @Volatile
        var offset: Duration? = null

        private fun side() = Channel<CallAudioChunk>(WAITING_PIECES, BufferOverflow.DROP_OLDEST)
    }

    private val sessions = HashMap<CallId, Session>()
    private val wanted = HashSet<CallId>()
    private val shown = MutableStateFlow<Map<CallId, LiveCallWords>>(emptyMap())

    override val words: StateFlow<Map<CallId, LiveCallWords>> = shown.asStateFlow()

    override fun open(call: CallId) {
        wanted.add(call)
        sessions[call]?.let(::listen)
    }

    override fun begin(grant: RecordingGrant, connectedAt: Instant, save: Boolean): (CallAudioChunk) -> Unit {
        val session = Session(grant, connectedAt, save)
        sessions.put(grant.call, session)?.let(::close)
        change(grant.call) { it.copy(problem = null) }
        if (grant.call in wanted) listen(session)
        return { chunk ->
            if (session.listening) {
                if (session.offset == null) {
                    val since = Duration.between(session.connectedAt, time.now())
                    session.offset = since.coerceAtLeast(Duration.ZERO)
                }
                val speaker = if (chunk.side == AudioSide.Me) Speaker.Me else Speaker.Them
                session.sides.getValue(speaker).trySend(chunk)
            }
        }
    }

    override fun end(grant: RecordingGrant) {
        val session = sessions[grant.call]?.takeIf { it.grant === grant } ?: return
        sessions.remove(grant.call)
        close(session)
    }

    override fun forget(call: CallId) {
        sessions.remove(call)?.let(::close)
        wanted.remove(call)
        shown.update { it - call }
    }

    private fun close(session: Session) = session.sides.values.forEach { it.close() }

    private fun listen(session: Session) {
        if (session.listening) return
        session.listening = true
        session.sides.forEach { (speaker, sound) ->
            scope.launch(work) { writeDown(session, speaker, sound) }
        }
    }

    private suspend fun writeDown(session: Session, speaker: Speaker, sound: Channel<CallAudioChunk>) {
        val call = session.grant.call
        try {
            speech().live(sound.consumeAsFlow().asSpeechAudio(), speaker).collect { event ->
                when (event) {
                    is TranscriptEvent.Partial -> show(call, session.placed(event.line))

                    is TranscriptEvent.Final -> {
                        val line = session.placed(event.line)
                        show(call, line)
                        if (session.save) save(session.grant, line)
                    }

                    is TranscriptEvent.Skipped -> Unit
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failed: EngineException) {
            val problem = if (failed.problem is EngineProblem.ModelMissing) {
                LiveWordsProblem.ModelMissing
            } else {
                LiveWordsProblem.Failed
            }
            change(call) { it.copy(problem = problem) }
        } catch (_: Exception) {
            change(call) { it.copy(problem = LiveWordsProblem.Failed) }
        }
    }

    private fun Session.placed(line: TranscriptLine) = line.copy(at = line.at + (offset ?: Duration.ZERO))

    private suspend fun save(grant: RecordingGrant, line: TranscriptLine) {
        try {
            transcripts.append(grant.call, line, TranscriptProof.LiveCall(grant))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Withdrawn or not saveable: the after-call transcript is made from the recording.
        }
    }

    private fun show(call: CallId, line: TranscriptLine) = change(call) { words ->
        val lines = words.lines.filterNot { it.id == line.id } + line
        words.copy(lines = lines.sortedBy { it.at })
    }

    private fun change(call: CallId, change: (LiveCallWords) -> LiveCallWords) = shown.update { all ->
        all + (call to change(all[call] ?: LiveCallWords()))
    }
}
