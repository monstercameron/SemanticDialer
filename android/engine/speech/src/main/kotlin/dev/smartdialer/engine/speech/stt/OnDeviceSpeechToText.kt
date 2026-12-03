package dev.smartdialer.engine.speech.stt

import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.domain.speech.AudioChunk
import dev.smartdialer.domain.speech.AudioSource
import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.domain.speech.ModelCoordinator
import dev.smartdialer.domain.speech.ModelSlot
import dev.smartdialer.domain.speech.SpeechToText
import dev.smartdialer.domain.speech.TranscriptEvent
import dev.smartdialer.domain.speech.TranscriptionProgress
import dev.smartdialer.domain.translation.Language
import dev.smartdialer.domain.translation.captionModel
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.LineId
import dev.smartdialer.model.ModelKind
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Duration
import java.util.UUID

/** The sound that may wait for the live recognizer: live text falls behind no further (F081). */
private const val LIVE_BACKLOG_SECONDS = 5

/**
 * The sound that may wait where live speech is written down a stretch at a time: enough for the large
 * model to load, and under 2 MB.
 */
private const val SEGMENTED_BACKLOG_SECONDS = 30

/**
 * Speech to text with the two imported models, both loaded through the [ModelCoordinator]: the live
 * one is shared by the sides of a call, and the after-call one is only ever loaded alone for
 * recordings. For live speech in a language the live model does not know, that second model also
 * has a slot that serves calls, so it may then be loaded during one, but never beside the after-call
 * work. Make one for the whole process, since its model slots stand for the loaded models.
 *
 * After-call transcription works piece by piece through all sides in order of time. A progress
 * report holds the lines that start before its `doneUpTo`, so saving those lines with that time is
 * enough to go on after the process died: the same recording is cut the same way again, only the
 * pieces reaching past that time are recognized again, and each line keeps its id.
 */
internal class OnDeviceSpeechToText(
    private val coordinator: ModelCoordinator,
    loadLive: suspend () -> LiveModel,
    loadRecorded: suspend () -> RecordedModel,
    private val recordings: RecordingOpener,
    private val dispatchers: AppDispatchers,
    private val maxBacklogSamples: Int = LIVE_BACKLOG_SECONDS * SPEECH_RATE,
    private val rules: ChunkRules = ChunkRules(),
    private val maxSegmentedBacklogSamples: Int = SEGMENTED_BACKLOG_SECONDS * SPEECH_RATE,
    private val preferSegmentedLive: Boolean = false,
) : SpeechToText {
    private val liveSlot = ModelSlot(ModelKind.LiveTranscription, loadLive)
    private val recordedSlot = ModelSlot(ModelKind.Transcription, loadRecorded)
    private val segmentedSlot = ModelSlot(ModelKind.Transcription, servesCall = true, loadRecorded)

    override fun live(audio: Flow<AudioChunk>, speaker: Speaker): Flow<TranscriptEvent> =
        if (preferSegmentedLive) {
            segmented(audio, speaker)
        } else {
            channelFlow {
                val backlog = LiveBacklog(maxBacklogSamples)
                // Listening starts at once and goes on while the model loads and works.
                launch(start = CoroutineStart.UNDISPATCHED) { listen(audio, backlog) }
                coordinator.use(liveSlot) { model -> write(model, backlog, speaker) }
            }.flowOn(dispatchers.compute)
        }

    override fun live(audio: Flow<AudioChunk>, speaker: Speaker, language: Language): Flow<TranscriptEvent> =
        if (!preferSegmentedLive && language.captionModel == ModelKind.LiveTranscription) {
            live(audio, speaker)
        } else {
            segmented(audio, speaker)
        }

    /** The model tells the language by itself, so it is not told which one was chosen. */
    private fun segmented(audio: Flow<AudioChunk>, speaker: Speaker): Flow<TranscriptEvent> = channelFlow {
        val backlog = LiveBacklog(maxSegmentedBacklogSamples)
        launch(start = CoroutineStart.UNDISPATCHED) { listen(audio, backlog) }
        coordinator.use(segmentedSlot) { model -> writeSegments(model, backlog, speaker) { send(it) } }
    }.flowOn(dispatchers.compute)

    private suspend fun listen(audio: Flow<AudioChunk>, backlog: LiveBacklog) {
        var resampler: StreamingResampler? = null
        audio.collect { chunk ->
            val current = resampler?.takeIf { it.sourceRate == chunk.sampleRate } ?: engineWork {
                resampler?.let { backlog.offer(it.finish()) }
                StreamingResampler(chunk.sampleRate).also { resampler = it }
            }
            backlog.offer(current.accept(chunk.samples))
        }
        resampler?.let { backlog.offer(it.finish()) }
        backlog.end()
    }

    private suspend fun ProducerScope<TranscriptEvent>.write(
        model: LiveModel,
        backlog: LiveBacklog,
        speaker: Speaker,
    ) {
        val timeline = LiveTimeline()
        val lines = LiveLines("live-${UUID.randomUUID()}", speaker, timeline)
        val session = engineWork { model.open() }
        try {
            while (true) {
                val piece = backlog.take() ?: break
                if (piece.skippedBefore > 0) {
                    val at = timeline.skip(piece.skippedBefore)
                    send(TranscriptEvent.Skipped(timeOf(at), timeOf(piece.skippedBefore)))
                }
                // Counted first, so that a line starting in this piece finds its place.
                timeline.fed(piece.samples.size)
                val heard = engineWork { session.accept(piece.samples) }
                lines.events(heard).forEach { send(it) }
            }
            val last = engineWork { session.finish() }
            (lines.events(last) + lines.finish()).forEach { send(it) }
        } finally {
            withContext(NonCancellable) { session.close() }
        }
    }

    override suspend fun transcribe(
        audio: AudioSource,
        resumeAt: Duration,
        keepLines: Boolean,
        onProgress: suspend (TranscriptionProgress) -> Unit,
    ): List<TranscriptLine> {
        require(!resumeAt.isNegative) { "A recording cannot be resumed before its start." }
        val rawRecordings = mutableListOf<RecordingAudio>()
        val sides = mutableListOf<SpeechAudio>()
        try {
            // Unreadable sound is found before a large model is loaded for it.
            withContext(dispatchers.io) {
                audio.sides.forEach { rawRecordings += openRaw(it.file) }
                val themIndex = audio.sides.indexOfFirst { it.speaker == Speaker.Them }
                val callerRaw = rawRecordings.getOrNull(themIndex)
                audio.sides.forEachIndexed { idx, side ->
                    val raw = rawRecordings[idx]
                    val effective = if (side.speaker == Speaker.Me && callerRaw != null && raw.sampleRate == callerRaw.sampleRate) {
                        EchoSuppressedRecordingAudio(raw, callerRaw)
                    } else {
                        raw
                    }
                    sides += SpeechAudio(effective)
                }
            }
            val length = sides.maxOfOrNull { it.length } ?: 0
            val resume = samplesAt(resumeAt)
            if (resume >= length) {
                onProgress(TranscriptionProgress(1f, timeOf(length), emptyList()))
                return emptyList()
            }
            return coordinator.use(recordedSlot) { model ->
                recognizeAll(model, audio, sides, length, resume, keepLines, onProgress)
            }
        } finally {
            withContext(NonCancellable + dispatchers.io) {
                if (sides.isNotEmpty()) {
                    sides.forEach { runCatching { it.close() } }
                } else {
                    rawRecordings.forEach { runCatching { it.close() } }
                }
            }
        }
    }

    private fun openRaw(file: FileRef): RecordingAudio = try {
        recordings.open(file)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failed: Exception) {
        throw EngineException(EngineProblem.UnreadableAudio, failed)
    }

    /** One piece of one side. */
    private data class Work(val side: Int, val chunk: Span)

    private suspend fun recognizeAll(
        model: RecordedModel,
        audio: AudioSource,
        sides: List<SpeechAudio>,
        length: Long,
        resume: Long,
        keepLines: Boolean,
        onProgress: suspend (TranscriptionProgress) -> Unit,
    ): List<TranscriptLine> {
        val plan = sides.flatMapIndexed { side, sound ->
            val speech = engineWork { model.findSpeech(sound) }
            val chunks = withContext(dispatchers.io) {
                engineWork {
                    planChunks(speech, sound.length, rules) { from, to ->
                        from + quietestPoint(sound.read(from, (to - from).toInt()))
                    }
                }
            }
            chunks.map { Work(side, it) }
        }
        // The plan covers the whole recording, so that resuming cuts it as before.
        val left = plan.filter { it.chunk.end > resume }.sortedWith(compareBy({ it.chunk.start }, { it.side }))

        val done = mutableListOf<TranscriptLine>()
        // Lines that something not yet recognized may still come before.
        var held = emptyList<TranscriptLine>()
        // Recent caller lines kept so transcript-level bleed filtering catches speakerphone echoes.
        val recentThem = ArrayDeque<TranscriptLine>()
        if (left.isEmpty()) onProgress(TranscriptionProgress(1f, timeOf(length), emptyList()))
        left.forEachIndexed { index, work ->
            currentCoroutineContext().ensureActive()
            val samples = withContext(dispatchers.io) {
                engineWork { sides[work.side].read(work.chunk.start, work.chunk.length.toInt()) }
            }
            val heard = engineWork { model.recognize(samples) }
            val side = audio.sides[work.side]
            held += splitLines(heard, work.chunk).mapIndexedNotNull { number, line ->
                if (line.at < resume) return@mapIndexedNotNull null
                val id = LineId("stt-${work.side}-${work.chunk.start}-$number-${side.file.value}")
                TranscriptLine(
                    id,
                    timeOf(line.at),
                    side.speaker,
                    line.text,
                    length = line.until?.let { timeOf(it - line.at) },
                )
            }
            val upTo = left.getOrNull(index + 1)?.let { maxOf(it.chunk.start, resume) } ?: length
            val (ready, later) = held.partition { it.at < timeOf(upTo) }
            held = later
            val cleaned = filterBleedDuplicates(
                ready.sortedBy { it.at },
                recentThem + later.filter { it.speaker == Speaker.Them },
            )
            cleaned.filter { it.speaker == Speaker.Them }.forEach {
                recentThem.addLast(it)
                while (recentThem.size > 12) recentThem.removeFirst()
            }
            if (keepLines) done += cleaned
            onProgress(TranscriptionProgress(upTo.toFloat() / length, timeOf(upTo), cleaned))
        }
        return done
    }
}
