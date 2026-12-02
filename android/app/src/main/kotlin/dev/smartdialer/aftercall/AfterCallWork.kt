// What happens to a recording after its call: it is written down, then the call is summed up. One
// piece of work at a time and never during a call; the model coordinator also keeps large models
// from being loaded together. Progress is saved as it is made, so work goes on where it was after
// the process stops.

package dev.smartdialer.aftercall

import dev.smartdialer.domain.data.CallNotesRepository
import dev.smartdialer.domain.data.NoConsentException
import dev.smartdialer.domain.data.NotesEdit
import dev.smartdialer.domain.data.RecordingRepository
import dev.smartdialer.domain.data.TranscriptProof
import dev.smartdialer.domain.data.TranscriptRepository
import dev.smartdialer.domain.platform.IdSource
import dev.smartdialer.domain.recording.Reading
import dev.smartdialer.domain.speech.AudioSide
import dev.smartdialer.domain.speech.AudioSource
import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.domain.speech.SpeechToText
import dev.smartdialer.domain.speech.Summarizer
import dev.smartdialer.model.CallId
import dev.smartdialer.model.ModelKind
import dev.smartdialer.model.NextStep
import dev.smartdialer.model.Recording
import dev.smartdialer.model.RecordingId
import dev.smartdialer.model.RecordingSettings
import dev.smartdialer.model.SavedCall
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.StepId
import dev.smartdialer.model.endIn
import dev.smartdialer.model.holding
import dev.smartdialer.model.startIn
import dev.smartdialer.models.KeepAlive
import dev.smartdialer.recording.RecordingsInHand
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant

/** The saved data the work reads and writes. */
internal class WorkData(
    val recordings: RecordingRepository,
    val notes: CallNotesRepository,
    val transcripts: TranscriptRepository,
    /** A recording's own copy of its call. */
    val savedCall: (RecordingId) -> Flow<SavedCall?>,
)

/** What is being worked on now. [fraction] is null where it cannot be told. */
internal data class WorkProgress(val call: CallId, val stage: WorkStage, val fraction: Float? = null)

/** Something to tell the user about. */
internal sealed interface WorkEvent {
    val call: CallId

    /** Everything that was to be made for the call has been. */
    data class Ready(override val call: CallId) : WorkEvent

    data class Waiting(override val call: CallId, val problem: WorkProblem) : WorkEvent
}

/** After this many runs without progress the job waits for the user, so a crash cannot repeat for ever. */
internal const val MAX_ATTEMPTS = 3

private const val AFTER_INTERRUPTION_MILLIS = 2_000L

/** The two sides of a recording, as the transcriber is given them: the caller is the first channel. */
internal fun recordedSides(recording: Recording): AudioSource = AudioSource(
    listOf(
        AudioSide(sideOf(recording.audio, 0), Speaker.Them),
        AudioSide(sideOf(recording.audio, 1), Speaker.Me),
    ),
)

/** Lines written down while a call was live start like this; the transcript made afterwards replaces them. */
private const val LIVE_LINE = "live-"

internal class AfterCallWork(
    private val store: JobStore,
    private val data: suspend () -> WorkData?,
    private val settings: suspend () -> Reading<RecordingSettings>,
    private val speech: () -> SpeechToText,
    private val summarizer: () -> Summarizer,
    private val callActive: StateFlow<Boolean>,
    private val inHand: RecordingsInHand,
    private val ids: IdSource,
    /** Held while there is work that can be done, so that Android lets the process go on. */
    private val keep: KeepAlive,
    private val tell: (WorkEvent) -> Unit,
) {
    private val signals = Channel<Unit>(Channel.CONFLATED)
    private val current = MutableStateFlow<WorkProgress?>(null)

    val progress: StateFlow<WorkProgress?> = current.asStateFlow()
    val jobs: StateFlow<List<AfterCallJob>> get() = store.jobs

    /** A recording has sound saved. */
    fun add(recording: RecordingId, call: CallId) {
        store.add(AfterCallJob(recording, call))
        kick()
    }

    /** The user asked for a transcript, which is made whatever the automatic choice says. */
    fun ask(recording: RecordingId, call: CallId) {
        store.add(AfterCallJob(recording, call, asked = true))
        kick()
    }

    /** Looks for work again. */
    fun kick() {
        signals.trySend(Unit)
    }

    /** Tries again what waits for the call, at the user's request. */
    fun retry(call: CallId) {
        store.updateAll { if (it.call == call) it.copy(problem = null, attempts = 0) else it }
        kick()
    }

    /**
     * The imported models are now of these kinds. What waited for one that is there may go on, and
     * so may what waited for memory, since a model may have been replaced.
     */
    fun modelsChanged(imported: Set<ModelKind>) {
        store.updateAll {
            val ready = when (it.problem) {
                WorkProblem.NoTranscriptionModel -> ModelKind.Transcription in imported
                WorkProblem.NoSummaryModel -> ModelKind.Summary in imported
                WorkProblem.NotEnoughMemory -> true
                else -> false
            }
            if (ready) it.copy(problem = null, attempts = 0) else it
        }
        kick()
    }

    /** Does the work as it comes, until cancelled. Run it once in the process. */
    suspend fun run(): Unit = coroutineScope {
        launch { watchRecordings() }
        kick()
        for (signal in signals) runPending()
    }

    /**
     * Looks for work again when a recording of a call with work comes or goes. Deleting one may
     * free the summary that waited for it.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun watchRecordings() {
        store.jobs
            .map { jobs -> jobs.map { it.call }.toSet() }
            .distinctUntilChanged()
            .flatMapLatest { calls ->
                val from = if (calls.isEmpty()) null else data()
                if (from == null) {
                    emptyFlow()
                } else {
                    calls.map { call ->
                        from.recordings.forCall(call)
                            .map { all -> all.map { it.id } }
                            .distinctUntilChanged()
                            // What is there now is looked at anyway.
                            .drop(1)
                    }.merge()
                }
            }
            // Without the watch, work is still looked for after calls and at the next start.
            .catch { }
            .collect { kick() }
    }

    /** Drops the work on recordings that have been deleted, which would otherwise hold up their call. */
    private suspend fun forgetDeleted() {
        if (store.jobs.value.isEmpty()) return
        try {
            val from = data() ?: return
            for (job in store.jobs.value) {
                if (recording(job, from) == null) store.remove { it.recording == job.recording }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // They are looked at again when each job's turn comes.
        }
    }

    private suspend fun runPending() {
        var held = false
        try {
            forgetDeleted()
            while (next() != null) {
                if (!held) {
                    keep.begin()
                    held = true
                }
                callActive.first { !it }
                // Looked again: recordings may have been deleted while this waited or worked.
                forgetDeleted()
                process(next() ?: break)
            }
        } finally {
            current.value = null
            if (held) keep.end()
        }
    }

    /** All writing down comes first; a call is summed up when none of its recordings is still to be. */
    private fun next(): AfterCallJob? {
        val all = store.jobs.value
        val ready = all.filter { it.problem == null && it.recording !in inHand }
        return ready.firstOrNull { it.stage == WorkStage.Transcribe }
            ?: ready.firstOrNull { job ->
                all.none {
                    it.call == job.call &&
                        it.stage == WorkStage.Transcribe &&
                        it.problem != WorkProblem.UnreadableAudio
                }
            }
    }

    private suspend fun process(job: AfterCallJob) {
        try {
            if (job.attempts >= MAX_ATTEMPTS) {
                wait(job, WorkProblem.Failed)
                return
            }
            val from = data()
            if (from == null) {
                wait(job, WorkProblem.Failed)
                return
            }
            val chosen = (settings() as? Reading.Value)?.value
            if (chosen == null) {
                wait(job, WorkProblem.ChoicesUnreadable)
                return
            }
            when (job.stage) {
                WorkStage.Transcribe -> transcribe(job, from, chosen)
                WorkStage.Summarize -> summarize(job, from, chosen)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failed: EngineException) {
            engineFailed(job, failed.problem)
        } catch (_: NoConsentException) {
            // The recording was deleted while its words were being saved: nothing more comes of it.
            store.remove { it.recording == job.recording }
        } catch (_: Exception) {
            wait(job, WorkProblem.Failed)
        }
    }

    private suspend fun engineFailed(job: AfterCallJob, problem: EngineProblem) {
        when (problem) {
            EngineProblem.Interrupted -> {
                // Not the job's fault. It runs again when the call is over.
                store.update(job.recording) { it.copy(attempts = (it.attempts - 1).coerceAtLeast(0)) }
                delay(AFTER_INTERRUPTION_MILLIS)
            }

            is EngineProblem.ModelMissing -> wait(
                job,
                if (problem.kind == ModelKind.Summary) {
                    WorkProblem.NoSummaryModel
                } else {
                    WorkProblem.NoTranscriptionModel
                },
            )

            is EngineProblem.LoadFailed -> wait(job, WorkProblem.NotEnoughMemory)

            EngineProblem.UnreadableAudio -> wait(job, WorkProblem.UnreadableAudio)

            is EngineProblem.UnsupportedWords, EngineProblem.Failed -> wait(job, WorkProblem.Failed)
        }
    }

    private fun wait(job: AfterCallJob, problem: WorkProblem) {
        store.update(job.recording) {
            // Waiting for a model or for memory says nothing against the job.
            val attempts = if (problem in WAITS_FOR_MODELS) 0 else it.attempts
            it.copy(problem = problem, attempts = attempts)
        }
        tell(WorkEvent.Waiting(job.call, problem))
    }

    private fun begun(job: AfterCallJob) {
        store.update(job.recording) { it.copy(attempts = it.attempts + 1) }
    }

    private suspend fun recording(job: AfterCallJob, from: WorkData): Recording? =
        from.recordings.forCall(job.call).first().firstOrNull { it.id == job.recording }

    private suspend fun transcribe(job: AfterCallJob, from: WorkData, chosen: RecordingSettings) {
        val recording = recording(job, from)
        // Without a transcript there is nothing to sum up either.
        if (recording == null || !(chosen.transcribe || job.asked)) {
            store.remove { it.recording == job.recording }
            if (recording != null) tellIfDone(job.call)
            return
        }
        current.value = WorkProgress(job.call, WorkStage.Transcribe, 0f)
        val callStart = from.savedCall(recording.id).first()?.startedAt
        // Where in the call the recording begins.
        val offset = callStart?.let { Duration.between(it, recording.startedAt).coerceAtLeast(Duration.ZERO) }
            ?: Duration.ZERO
        val proof = TranscriptProof.StoredRecording(recording.id)
        begun(job)
        speech().transcribe(recordedSides(recording), job.doneUpTo, keepLines = false) { report ->
            report.lines.forEach {
                val line = it.copy(at = it.at + offset, sourceRecording = recording.id)
                from.transcripts.append(job.call, line, proof)
            }
            // An interrupted batch is replayed by line id. Only a fully saved batch moves the cursor.
            store.update(job.recording) { it.copy(doneUpTo = maxOf(it.doneUpTo, report.doneUpTo), attempts = 0) }
            current.value = WorkProgress(job.call, WorkStage.Transcribe, report.fraction.coerceIn(0f, 1f))
        }
        // Deleted while it was being written down: there is nothing to go on with or to announce.
        if (recording(job, from) == null) {
            store.remove { it.recording == job.recording }
            return
        }
        dropLiveLines(job.call, recording, callStart ?: recording.startedAt, from, proof)
        if (chosen.summarize) {
            store.update(job.recording) {
                it.copy(stage = WorkStage.Summarize, doneUpTo = Duration.ZERO, attempts = 0)
            }
        } else {
            store.remove { it.recording == job.recording }
            tellIfDone(job.call)
        }
    }

    private data class Span(val from: Duration, val until: Duration)

    private fun List<Span>.joined(): List<Span> = buildList {
        for (span in this@joined.sortedBy { it.from }) {
            val previous = lastOrNull()
            if (previous != null && span.from <= previous.until) {
                this[lastIndex] = previous.copy(until = maxOf(previous.until, span.until))
            } else {
                add(span)
            }
        }
    }

    /** Drops live lines only where this recording supplied timed words from the same speaker. */
    private suspend fun dropLiveLines(
        call: CallId,
        recording: Recording,
        callStart: Instant,
        from: WorkData,
        proof: TranscriptProof.StoredRecording,
    ) {
        val start = recording.startIn(callStart)
        val end = recording.endIn(callStart) ?: return
        val spans = mutableMapOf<Speaker, MutableList<Span>>()
        from.transcripts.lineBatches(call).collect { batch ->
            for (line in batch) {
                val length = line.length ?: continue
                if (line.sourceRecording != recording.id || line.isGap || line.text.isBlank()) continue
                if (length <= Duration.ZERO || line.at !in start..<end) continue
                spans.getOrPut(line.speaker) { mutableListOf() } += Span(line.at, minOf(end, line.at + length))
            }
        }
        if (spans.isEmpty()) return

        val coverage = spans.mapValues { (_, ranges) -> ranges.joined() }
        val recordings = from.recordings.forCall(call).first()
        from.transcripts.lineBatches(call).collect { batch ->
            val replaced = batch.filter { line ->
                if (!line.id.value.startsWith(LIVE_LINE) || line.correction != null) return@filter false
                val length = line.length ?: return@filter false
                if (length <= Duration.ZERO) return@filter false
                val ranges = coverage[line.speaker] ?: return@filter false
                val index = ranges.binarySearchBy(line.at) { it.from }.let { if (it >= 0) it else -it - 2 }
                val range = ranges.getOrNull(index) ?: return@filter false
                val until = line.at + length
                if (line.at >= range.until || until > range.until) return@filter false
                val last = until.minusNanos(1)
                recordings.holding(line.at, callStart)?.id == recording.id &&
                    recordings.holding(last, callStart)?.id == recording.id
            }
            if (replaced.isNotEmpty()) from.transcripts.removeSuperseded(call, replaced, proof)
        }
    }

    private suspend fun summarize(job: AfterCallJob, from: WorkData, chosen: RecordingSettings) {
        val sameCall = { other: AfterCallJob -> other.call == job.call && other.stage == WorkStage.Summarize }
        val recordings = from.recordings.forCall(job.call).first()
        // A mark of missed speech is nothing anyone said.
        val lines = from.transcripts.lines(job.call).first().filterNot { it.isGap }
        val notes = from.notes.notes(job.call).first()
        // Nothing to sum up, nowhere to put it, or the user's own summary stands there.
        if (!chosen.summarize || recordings.isEmpty() || lines.isEmpty() || notes == null || notes.summaryEdited) {
            store.remove(sameCall)
            if (notes != null) tellIfDone(job.call)
            return
        }
        current.value = WorkProgress(job.call, WorkStage.Summarize)
        begun(job)
        val summary = summarizer().summarize(lines)
        // Read again: the user may have written, or deleted, while the model worked.
        val now = from.notes.notes(job.call).first()
        val stillThere = from.transcripts.lines(job.call).first().isNotEmpty()
        if (now != null && !now.summaryEdited && stillThere) {
            val known = now.nextSteps.map { it.text.trim().lowercase() }.toSet()
            val added = summary.nextSteps
                .filterNot { it.trim().lowercase() in known }
                .map { NextStep(StepId(ids.newId()), it) }
            from.notes.apply(job.call, NotesEdit.SetGeneratedSummary(summary.points, added))
        }
        store.remove(sameCall)
        if (now != null) tellIfDone(job.call)
    }

    private fun tellIfDone(call: CallId) {
        if (store.jobs.value.none { it.call == call }) tell(WorkEvent.Ready(call))
    }

    private companion object {
        val WAITS_FOR_MODELS = setOf(
            WorkProblem.NoTranscriptionModel,
            WorkProblem.NoSummaryModel,
            WorkProblem.NotEnoughMemory,
        )
    }
}
