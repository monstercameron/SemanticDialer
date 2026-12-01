// The words of a call, written down while it happens: for the live transcript of a recording, and
// for live captions.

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
import dev.smartdialer.model.GAP_LINE_PREFIX
import dev.smartdialer.model.LineId
import dev.smartdialer.model.RecordingId
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.platform.audio.speech.asSpeechAudio
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.CoroutineContext

/**
 * Writes down a call as it happens, for a user who asked to read along. It hears only sound captured
 * under a grant.
 *
 * Of a recording, it saves a finished line only while that grant still stands and the user's choices
 * ask for transcripts. Of captions it saves nothing at all.
 *
 * No sound is missed silently. Where the engine falls behind, or stops, a line saying so takes the
 * place of the words ([TranscriptLine.isGap]), on screen and in a transcript that is being saved, so
 * that writing the recording down afterwards fills it in.
 *
 * [open], [begin], [caption], [closeCaptions], [end] and [forget] are for the main thread, and
 * [saved] and the sound may come on any.
 */
internal class LiveWords(
    private val speech: () -> SpeechToText,
    private val transcripts: TranscriptRepository,
    private val scope: CoroutineScope,
    private val work: CoroutineContext,
    private val time: TimeSource,
    /** The words of a line that stands for this much sound that was not written down. */
    private val missedText: (Duration) -> String,
) : LiveTranscripts,
    RecordingListener {
    /** One speaker's sound in a session. */
    private class Side {
        val sound = SoundBacklog()
        val timeline = SoundTimeline()

        /** Where in the sound the last finished line began. */
        @Volatile
        var writtenTo: Duration = Duration.ZERO
    }

    private class Gap(val speaker: Speaker, val missed: Missed)

    /** What is written down under one grant. */
    private class Session(
        val grant: RecordingGrant,
        val connectedAt: Instant,
        val save: Boolean,
        speakers: List<Speaker>,
        /** Set for captions: called when no more words can be written. */
        val lost: (() -> Unit)? = null,
    ) {
        val key: String = UUID.randomUUID().toString()
        val sides: Map<Speaker, Side> = speakers.associateWith { Side() }
        var listening = false

        /** The time in the call at which the sound begins. */
        @Volatile
        var offset: Duration? = null

        /** The recording that holds the sound, once it is saved. */
        @Volatile
        var recording: RecordingId? = null

        /** Nothing more of this session is shown. */
        @Volatile
        var discarded = false
        val shownLines: MutableSet<LineId> = ConcurrentHashMap.newKeySet()
        val gaps = ConcurrentHashMap<LineId, Gap>()
        val savingGaps = Mutex()

        fun inCall(position: Duration): Duration = (offset ?: Duration.ZERO) + position
    }

    /** The session capturing now, by call. */
    private val sessions = ConcurrentHashMap<CallId, Session>()

    /** Every session of the calls there are. */
    private val all = HashMap<CallId, MutableList<Session>>()
    private val wanted = HashSet<CallId>()
    private val shown = MutableStateFlow<Map<CallId, LiveCallWords>>(emptyMap())

    override val words: StateFlow<Map<CallId, LiveCallWords>> = shown.asStateFlow()

    override fun open(call: CallId) {
        wanted.add(call)
        sessions[call]?.let(::listen)
    }

    override fun begin(grant: RecordingGrant, connectedAt: Instant, save: Boolean): (CallAudioChunk) -> Unit {
        val session = Session(grant, connectedAt, save, listOf(Speaker.Them, Speaker.Me))
        val take = start(session)
        if (grant.call in wanted) listen(session)
        return take
    }

    override fun caption(grant: RecordingGrant, connectedAt: Instant, lost: () -> Unit): (CallAudioChunk) -> Unit {
        val session = Session(grant, connectedAt, save = false, listOf(Speaker.Them), lost)
        val take = start(session)
        listen(session)
        return take
    }

    private fun start(session: Session): (CallAudioChunk) -> Unit {
        val call = session.grant.call
        sessions.put(call, session)?.let(::close)
        all.getOrPut(call) { mutableListOf() }.add(session)
        shown.update { map -> map[call]?.let { map + (call to it.copy(problem = null)) } ?: map }
        return { chunk ->
            if (session.offset == null) {
                val since = Duration.between(session.connectedAt, time.now())
                session.offset = since.coerceAtLeast(Duration.ZERO)
            }
            val speaker = if (chunk.side == AudioSide.Me) Speaker.Me else Speaker.Them
            session.sides[speaker]?.let { side ->
                side.sound.offer(chunk)?.let { missed(session, speaker, it) }
            }
        }
    }

    /**
     * The sound of [call]'s current grant is saved as [recording]. What still waits to be written
     * down is marked as missed in a saved transcript, in case it never is.
     */
    fun saved(call: CallId, recording: RecordingId) {
        val session = sessions[call]?.takeIf { it.save } ?: return
        session.recording = recording
        session.sides.forEach { (speaker, side) ->
            // Not marked on screen, where the words may still appear.
            side.sound.waiting()?.let { missed(session, speaker, it, show = false) }
        }
        // Also those that could not be saved when they were found.
        session.gaps.keys.forEach { scope.launch(work) { saveGap(session, it) } }
    }

    override fun end(grant: RecordingGrant) {
        val session = sessions[grant.call]?.takeIf { it.grant === grant } ?: return
        sessions.remove(grant.call)
        close(session)
    }

    override fun closeCaptions(call: CallId) {
        val captions = all[call].orEmpty().filter { it.lost != null }
        captions.forEach { it.discarded = true }
        val lines = captions.flatMap { it.shownLines }.toSet()
        shown.update { map ->
            val words = map[call] ?: return@update map
            map +
                (call to LiveCallWords(words.lines.filterNot { it.id in lines }, unfinished = words.unfinished - lines))
        }
    }

    override fun forget(call: CallId) {
        sessions.remove(call)?.let(::close)
        all.remove(call)?.forEach { it.discarded = true }
        wanted.remove(call)
        shown.update { it - call }
    }

    private fun close(session: Session) = session.sides.values.forEach { it.sound.close() }

    private fun listen(session: Session) {
        if (session.listening) return
        session.listening = true
        session.sides.forEach { (speaker, side) ->
            side.sound.listen()?.let { missed(session, speaker, it) }
            scope.launch(work) { writeDown(session, speaker, side) }
        }
    }

    /** The side's sound in order, noting where in the call each piece of it lies. */
    private fun Side.pieces(): Flow<CallAudioChunk> = flow {
        while (true) {
            val piece = sound.take() ?: break
            timeline.give(piece)
            emit(piece.chunk)
        }
    }

    private suspend fun writeDown(session: Session, speaker: Speaker, side: Side) {
        try {
            speech().live(side.pieces().asSpeechAudio(), speaker).collect { event ->
                when (event) {
                    is TranscriptEvent.Partial -> show(session, session.placed(side, event.line), finished = false)

                    is TranscriptEvent.Final -> {
                        side.writtenTo = side.timeline.place(event.line.at)
                        val line = session.placed(side, event.line)
                        show(session, line, finished = true)
                        if (session.save) save(session.grant, line)
                    }

                    is TranscriptEvent.Skipped -> {
                        val from = side.timeline.place(event.at)
                        missed(session, speaker, Missed(from, from + event.length))
                    }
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
            stopped(session, speaker, side, problem)
        } catch (_: Exception) {
            stopped(session, speaker, side, LiveWordsProblem.Failed)
        }
    }

    private fun stopped(session: Session, speaker: Speaker, side: Side, problem: LiveWordsProblem) {
        val call = session.grant.call
        shown.update { map ->
            if (session.discarded) {
                map
            } else {
                map + (call to (map[call] ?: LiveCallWords()).copy(problem = problem))
            }
        }
        side.sound.abandon(side.writtenTo)?.let { missed(session, speaker, it) }
        session.lost?.invoke()
    }

    private fun Session.placed(side: Side, line: TranscriptLine) = line.copy(at = inCall(side.timeline.place(line.at)))

    /** Marks [missed] sound of [speaker]. A longer stretch from the same start replaces a shorter one. */
    private fun missed(session: Session, speaker: Speaker, missed: Missed, show: Boolean = true) {
        val id = LineId("$GAP_LINE_PREFIX${session.key}-${speaker.name}-${missed.from.toMillis()}")
        session.gaps.merge(id, Gap(speaker, missed)) { old, new -> if (new.missed.to > old.missed.to) new else old }
        if (show) show(session, session.gapLine(id), finished = true)
        if (session.save) scope.launch(work) { saveGap(session, id) }
    }

    private fun Session.gapLine(id: LineId): TranscriptLine {
        val gap = gaps.getValue(id)
        return TranscriptLine(id, inCall(gap.missed.from), gap.speaker, missedText(gap.missed.length))
    }

    /**
     * Saves the mark of a gap: under the grant while it stands, and afterwards as part of the saved
     * recording that holds the sound. One at a time, so that the longest is what stays.
     */
    private suspend fun saveGap(session: Session, id: LineId) = session.savingGaps.withLock {
        val proof = if (session.grant.isActive) {
            TranscriptProof.LiveCall(session.grant)
        } else {
            session.recording?.let(TranscriptProof::StoredRecording)
        }
        if (proof != null) append(session.grant.call, session.gapLine(id), proof)
    }

    private suspend fun save(grant: RecordingGrant, line: TranscriptLine) =
        append(grant.call, line, TranscriptProof.LiveCall(grant))

    private suspend fun append(call: CallId, line: TranscriptLine, proof: TranscriptProof) {
        try {
            transcripts.append(call, line, proof)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Withdrawn or not saveable: the after-call transcript is made from the recording.
        }
    }

    private fun show(session: Session, line: TranscriptLine, finished: Boolean) {
        val call = session.grant.call
        // Noted first, so that closing captions meanwhile takes this line away too.
        session.shownLines.add(line.id)
        shown.update { map ->
            if (session.discarded) return@update map
            val words = map[call] ?: LiveCallWords()
            val lines = words.lines.filterNot { it.id == line.id } + line
            val unfinished = if (finished) words.unfinished - line.id else words.unfinished + line.id
            map + (call to words.copy(lines = lines.sortedBy { it.at }, unfinished = unfinished))
        }
    }
}
