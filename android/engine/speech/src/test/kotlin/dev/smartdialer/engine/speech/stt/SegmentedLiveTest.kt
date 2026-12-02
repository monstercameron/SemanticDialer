@file:OptIn(ExperimentalCoroutinesApi::class)

package dev.smartdialer.engine.speech.stt

import dev.smartdialer.domain.speech.AudioChunk
import dev.smartdialer.domain.speech.AudioSide
import dev.smartdialer.domain.speech.AudioSource
import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.domain.speech.ModelCoordinator
import dev.smartdialer.domain.speech.SpeechToText
import dev.smartdialer.domain.speech.TranscriptEvent
import dev.smartdialer.domain.speech.TranscriptionProgress
import dev.smartdialer.domain.translation.Language
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.ModelKind
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.testing.platform.testAppDispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import kotlin.math.roundToInt

/** Says "said N" for speech of level N tenths, after [recognizeMillis]. */
private class FakeSegmenting(private val recognizeMillis: Long = 0, private val busyMillis: Long = 0) : RecordedModel {
    var closed = false
    var openCutters = 0
    var fed = 0L
    var recognized = 0
    var failure: Throwable? = null
    var cutterFailure: Throwable? = null

    override suspend fun findSpeech(audio: SpeechAudio): List<Span> {
        delay(busyMillis)
        return emptyList()
    }

    override suspend fun openCutter(): LiveCutter {
        cutterFailure?.let { throw it }
        openCutters++
        val cutter = SegmentCutter(LoudnessDetector())
        return object : LiveCutter {
            override suspend fun accept(samples: FloatArray): List<SpeechSegment> {
                fed += samples.size
                return cutter.accept(samples)
            }

            override suspend fun finish() = cutter.finish()

            override suspend fun close() {
                openCutters--
            }
        }
    }

    override suspend fun recognize(samples: FloatArray): Recognized {
        delay(recognizeMillis)
        failure?.let { throw it }
        recognized++
        return Recognized("said ${(samples.max() * 10).roundToInt()}")
    }

    override suspend fun close() {
        closed = true
    }
}

/** A live model that hears nothing, and notes that it was opened. */
private class QuietLive : LiveModel {
    var opened = 0

    override suspend fun open(): LiveSession {
        opened++
        return object : LiveSession {
            override suspend fun accept(samples: FloatArray): List<Heard> = emptyList()

            override suspend fun finish(): List<Heard> = emptyList()

            override suspend fun close() = Unit
        }
    }

    override suspend fun close() = Unit
}

private class SilentRecording : RecordingAudio {
    override val sampleRate = SPEECH_RATE
    override val frameCount = 5L * SPEECH_RATE

    override fun read(firstFrame: Long, into: FloatArray, count: Int) = Unit

    override fun close() = Unit
}

class SegmentedLiveTest {
    private val callActive = MutableStateFlow(false)
    private val coordinator = ModelCoordinator(callActive)
    private val live = QuietLive()
    private val loads = mutableListOf<FakeSegmenting>()

    private fun TestScope.engine(model: () -> RecordedModel, backlogSeconds: Int = 30) = OnDeviceSpeechToText(
        coordinator = coordinator,
        loadLive = { live },
        loadRecorded = { model() },
        recordings = { SilentRecording() },
        dispatchers = testAppDispatchers(testScheduler),
        maxSegmentedBacklogSamples = backlogSeconds * SPEECH_RATE,
    )

    private fun TestScope.engine(model: FakeSegmenting, backlogSeconds: Int = 30) =
        engine({ model.also { loads += it } }, backlogSeconds)

    /** One second of sound at [level] tenths. */
    private fun second(level: Int) = AudioChunk(FloatArray(SPEECH_RATE) { level / 10f }, SPEECH_RATE)

    private fun seconds(vararg levels: Int): Flow<AudioChunk> = flow {
        for (level in levels) {
            emit(second(level))
            delay(1_000)
        }
    }

    private suspend fun problemOf(work: suspend () -> Unit): EngineException = try {
        work()
        error("It worked.")
    } catch (failed: EngineException) {
        failed
    }

    @Test
    fun speechInAnotherLanguageComesAsFinishedLinesInTheOrderSpoken() = runTest {
        val model = FakeSegmenting()

        val events = engine(model).live(seconds(0, 1, 0, 2, 2, 0, 0), Speaker.Them, Language.Spanish).toList()

        val lines = events.map { (it as TranscriptEvent.Final).line }
        assertEquals(listOf("said 1", "said 2"), lines.map { it.text })
        assertTrue(lines.all { it.speaker == Speaker.Them })
        assertEquals(lines.size, lines.map { it.id }.toSet().size)
        // A stretch is placed where its sound arrived: in the window where it began.
        assertEquals(listOf(992L, 2_976L), lines.map { it.at.toMillis() })
        assertTrue(model.closed && model.openCutters == 0)
        assertEquals(emptySet<ModelKind>(), coordinator.loaded.value)
        assertEquals(0, live.opened)
    }

    @Test
    fun englishStaysWithTheLiveModelAndOtherLanguagesDoNotLoadIt() = runTest {
        val model = FakeSegmenting()
        val engine = engine(model)

        engine.live(seconds(1, 0), Speaker.Them, Language.English).toList()
        assertEquals(1, live.opened)
        assertTrue(loads.isEmpty())

        engine.live(seconds(1, 0), Speaker.Them, Language.Spanish).toList()
        assertEquals(1, live.opened)
        assertEquals(1, loads.size)
    }

    @Test
    fun speechThatNeverPausesIsWrittenInPartsNotWithheldUntilTheEnd() = runTest {
        val model = FakeSegmenting()

        val audio = seconds(*IntArray(24) { 1 }, 0, 0)

        val events = engine(model).live(audio, Speaker.Them, Language.Spanish).toList()

        // 24 seconds of speech, cut every 4 s by the cutter's own rule, one line for each part.
        val lines = events.map { (it as TranscriptEvent.Final).line }
        assertEquals(List(6) { "said 1" }, lines.map { it.text })
        assertEquals(listOf(0L, 4_000L, 8_000L, 12_000L, 16_000L, 20_000L), lines.map { it.at.toMillis() })
    }

    @Test
    fun aSlowModelDropsTheOldestSoundAndSaysWhereAndHowLong() = runTest {
        val model = FakeSegmenting(recognizeMillis = 5_000)
        var sent = 0
        val audio = flow {
            repeat(12) {
                emit(second(if (it % 2 == 0) 1 else 0))
                sent++
                delay(1_000)
            }
        }
        val events = mutableListOf<TranscriptEvent>()
        val work = launch {
            engine(model, backlogSeconds = 2).live(audio, Speaker.Them, Language.Spanish).collect { events += it }
        }

        advanceTimeBy(12_500)
        // The sound was never held back.
        assertEquals(12, sent)
        work.join()

        val skipped = events.filterIsInstance<TranscriptEvent.Skipped>()
        assertTrue(skipped.isNotEmpty())
        assertEquals(12L * SPEECH_RATE, model.fed + skipped.sumOf { samplesAt(it.length) })
        assertEquals(skipped.map { it.at }.sorted(), skipped.map { it.at })
        // Lines stay in order, and none begins inside a gap.
        val lines = events.filterIsInstance<TranscriptEvent.Final>().map { it.line }
        assertEquals(lines.map { it.at }.sorted(), lines.map { it.at })
        assertTrue(lines.none { line -> skipped.any { line.at > it.at && line.at < it.at + it.length } })
        assertEquals(0, model.openCutters)
    }

    @Test
    fun aCallAndAfterCallWorkNeverHoldTheModelTogether() = runTest {
        val busy = mutableListOf<FakeSegmenting>()
        // How many models were still open when each one was loaded.
        val openBefore = mutableListOf<Int>()
        val engine = engine({
            // Slow to find speech, so that it is still working when the call's captions arrive.
            FakeSegmenting(busyMillis = 20_000).also {
                openBefore += busy.count { other -> !other.closed }
                busy += it
            }
        })
        val source = AudioSource(listOf(AudioSide(FileRef("them"), Speaker.Them)))
        var interrupted: EngineProblem? = null
        launch { interrupted = problemOf { engine.transcribe(source) }.problem }
        runCurrent()
        assertEquals(1, busy.size)

        val endless = flow {
            while (true) {
                emit(second(1))
                delay(1_000)
            }
        }
        val captions = launch { engine.live(endless, Speaker.Them, Language.Spanish).collect() }
        runCurrent()
        // The recording's model was closed before the captions' was loaded.
        assertEquals(EngineProblem.Interrupted, interrupted)
        assertTrue(busy[0].closed)
        assertEquals(2, busy.size)
        assertEquals(setOf(ModelKind.Transcription), coordinator.loaded.value)

        // More recording work waits for the call's captions to end.
        val later = launch { engine.transcribe(source) }
        advanceTimeBy(30_000)
        assertEquals(2, busy.size)

        captions.cancel()
        captions.join()
        advanceTimeBy(30_000)
        later.join()
        assertEquals(3, busy.size)
        assertTrue(busy.all { it.closed })
        assertEquals(emptySet<ModelKind>(), coordinator.loaded.value)
        // Never two at once.
        assertEquals(listOf(0, 0, 0), openBefore)
    }

    @Test
    fun stoppingFreesTheModelAndTheDetector() = runTest {
        val model = FakeSegmenting()
        val work = launch {
            engine(model).live(
                flow {
                    while (true) {
                        emit(second(1))
                        delay(1_000)
                    }
                },
                Speaker.Them,
                Language.Spanish,
            ).collect()
        }
        advanceTimeBy(3_500)
        assertEquals(1, model.openCutters)

        work.cancel()
        work.join()

        assertTrue(model.closed)
        assertEquals(0, model.openCutters)
        assertEquals(emptySet<ModelKind>(), coordinator.loaded.value)
    }

    @Test
    fun aMissingModelAHardToLoadOneAndAFailingOneAreReportedAndFreed() = runTest {
        val missing = EngineProblem.ModelMissing(ModelKind.Transcription)
        val none = engine({ throw EngineException(missing) })
        assertEquals(missing, problemOf { none.live(seconds(1, 0), Speaker.Them, Language.Spanish).collect() }.problem)

        val model = FakeSegmenting().apply { failure = OutOfMemoryError() }
        val failed = problemOf { engine(model).live(seconds(1, 0, 0), Speaker.Them, Language.Spanish).collect() }
        assertEquals(EngineProblem.Failed, failed.problem)
        assertTrue(failed.cause is SttFailure.OutOfMemory)
        assertTrue(model.closed)
        assertEquals(0, model.openCutters)

        val broken = FakeSegmenting().apply { cutterFailure = IllegalStateException("No detector.") }
        val cut = problemOf { engine(broken).live(seconds(1, 0), Speaker.Them, Language.Spanish).collect() }
        assertEquals(EngineProblem.Failed, cut.problem)
        assertTrue(broken.closed)
        assertEquals(emptySet<ModelKind>(), coordinator.loaded.value)
    }

    @Test
    fun aLanguageNobodyWritesIsRefusedByTheEngineSeam() = runTest {
        val plain = object : SpeechToText {
            override fun live(audio: Flow<AudioChunk>, speaker: Speaker): Flow<TranscriptEvent> = flow {}

            override suspend fun transcribe(
                audio: AudioSource,
                resumeAt: Duration,
                keepLines: Boolean,
                onProgress: suspend (TranscriptionProgress) -> Unit,
            ) = emptyList<TranscriptLine>()
        }
        plain.live(seconds(), Speaker.Them, Language.English).toList()
        val refused = problemOf { plain.live(seconds(), Speaker.Them, Language.Spanish).toList() }
        assertEquals(EngineProblem.ModelMissing(ModelKind.Transcription), refused.problem)
    }
}
