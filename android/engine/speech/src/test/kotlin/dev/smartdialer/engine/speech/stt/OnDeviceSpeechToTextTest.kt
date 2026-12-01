@file:OptIn(ExperimentalCoroutinesApi::class)

package dev.smartdialer.engine.speech.stt

import dev.smartdialer.domain.speech.AudioChunk
import dev.smartdialer.domain.speech.AudioSide
import dev.smartdialer.domain.speech.AudioSource
import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.domain.speech.ModelCoordinator
import dev.smartdialer.domain.speech.TranscriptEvent
import dev.smartdialer.domain.speech.TranscriptionProgress
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.ModelKind
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.testing.platform.testAppDispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Duration
import kotlin.math.abs

private class MemoryRecording(val samples: FloatArray, override val sampleRate: Int = SPEECH_RATE) : RecordingAudio {
    var closed = false
    var broken = false

    override val frameCount: Long get() = samples.size.toLong()

    override fun read(firstFrame: Long, into: FloatArray, count: Int) {
        if (broken) throw IOException("Gone.")
        samples.copyInto(into, 0, firstFrame.toInt(), firstFrame.toInt() + count)
    }

    override fun close() {
        closed = true
    }
}

/** Sound at [level] during each of the [speech] stretches, given in seconds. */
private fun recording(level: Float, length: Int, vararg speech: IntRange) = MemoryRecording(
    FloatArray(length * SPEECH_RATE) { i -> if (speech.any { i / SPEECH_RATE in it }) level else 0f },
)

/** Hears speech where the sound is loud, and in each piece a line at its start and one after 5 seconds. */
private class FakeRecorded(private val stepMillis: Long) : RecordedModel {
    var recognized = 0
    var closed = false
    var failure: Throwable? = null

    override suspend fun findSpeech(audio: SpeechAudio): List<Span> {
        val block = SPEECH_RATE / 2
        return (0 until audio.length step block.toLong())
            .filter { from -> audio.read(from, block).any { abs(it) > 0.05f } }
            .map { Span(it, it + block) }
    }

    override suspend fun openCutter(): LiveCutter = throw UnsupportedOperationException("Not used here.")

    override suspend fun recognize(samples: FloatArray): Recognized {
        delay(stepMillis)
        failure?.let { throw it }
        recognized++
        val who = if (samples.max() > 0.3f) "me" else "them"
        return Recognized("$who start $who later", listOf(" $who", " start", " $who", " later"), TIMES)
    }

    override suspend fun close() {
        closed = true
    }

    private companion object {
        val TIMES = floatArrayOf(0.2f, 0.5f, 5f, 5.5f)
    }
}

/** Reports one line for each piece, finishing it with the next one. */
private class FakeLive(private val stepMillis: Long) : LiveModel {
    val accepted = mutableListOf<Int>()
    var openStreams = 0
    var closed = false
    var failure: Throwable? = null

    override suspend fun open(): LiveSession {
        openStreams++
        return object : LiveSession {
            private var fed = 0

            override suspend fun accept(samples: FloatArray): List<Heard> {
                delay(stepMillis)
                failure?.let { throw it }
                val start = fed.toFloat() / SPEECH_RATE
                fed += samples.size
                accepted += samples.size
                val key = accepted.size.toLong()
                val before = listOfNotNull(
                    Heard(key - 1, 0f, "done ${key - 1}", true).takeIf { key > 1 },
                )
                return before + Heard(key, start, "word $key", false)
            }

            override suspend fun finish(): List<Heard> = emptyList()

            override suspend fun close() {
                openStreams--
            }
        }
    }

    override suspend fun close() {
        closed = true
    }
}

class OnDeviceSpeechToTextTest {
    private val callActive = MutableStateFlow(false)
    private val coordinator = ModelCoordinator(callActive)
    private val recorded = mutableListOf<FakeRecorded>()
    private val live = FakeLive(stepMillis = 0)

    private val mine = recording(0.5f, 70, 1..14, 20..33, 50..60)
    private val theirs = recording(0.1f, 60, 8..25, 40..45)
    private val files = mapOf("me" to mine, "them" to theirs)
    private val source = AudioSource(
        listOf(AudioSide(FileRef("me"), Speaker.Me), AudioSide(FileRef("them"), Speaker.Them)),
    )

    private fun TestScope.engine(
        stepMillis: Long = 1_000,
        liveModel: LiveModel = live,
        loadRecorded: (suspend () -> RecordedModel)? = null,
    ) = OnDeviceSpeechToText(
        coordinator = coordinator,
        loadLive = { liveModel },
        loadRecorded = loadRecorded ?: { FakeRecorded(stepMillis).also { recorded += it } },
        recordings = { files[it.value] ?: throw IOException("No such file.") },
        dispatchers = testAppDispatchers(testScheduler),
        maxBacklogSamples = 2 * SPEECH_RATE,
    )

    private suspend fun problemOf(work: suspend () -> Unit): EngineException = try {
        work()
        error("It worked.")
    } catch (failed: EngineException) {
        failed
    }

    @Test
    fun writesBothSidesInOrderWithTheirSpeakers() = runTest {
        val reports = mutableListOf<TranscriptionProgress>()

        val lines = engine().transcribe(source, onProgress = reports::add)

        assertEquals(lines.map { it.at }.sorted(), lines.map { it.at })
        assertTrue(lines.all { it.text.startsWith(if (it.speaker == Speaker.Me) "me" else "them") })
        assertEquals(setOf(Speaker.Me, Speaker.Them), lines.map { it.speaker }.toSet())
        assertEquals(lines.size, lines.map { it.id }.toSet().size)
        assertEquals(lines, reports.flatMap { it.lines })
        assertEquals(1f, reports.last().fraction)
        assertEquals(Duration.ofSeconds(70), reports.last().doneUpTo)
        reports.zipWithNext { one, next ->
            assertTrue(one.fraction <= next.fraction && one.doneUpTo <= next.doneUpTo)
        }
        for (report in reports) {
            assertTrue(report.lines.all { it.at < report.doneUpTo })
        }
        assertTrue(mine.closed && theirs.closed && recorded.single().closed)
        assertEquals(emptySet<ModelKind>(), coordinator.loaded.value)
    }

    @Test
    fun resumingAfterAnyReportGivesTheSameTranscript() = runTest {
        val reports = mutableListOf<TranscriptionProgress>()
        val whole = engine().transcribe(source, onProgress = reports::add)
        val pieces = recorded.single().recognized
        assertEquals(pieces, reports.size)

        val saved = mutableListOf<TranscriptLine>()
        for (report in reports) {
            saved += report.lines
            val later = mutableListOf<TranscriptionProgress>()
            val rest = engine().transcribe(source, report.doneUpTo, later::add)

            assertEquals(whole, saved + rest)
            assertTrue(later.all { it.doneUpTo >= report.doneUpTo })
        }
        // Resuming late recognizes fewer pieces, and resuming at the end loads nothing.
        assertTrue(recorded[recorded.size - 2].recognized < pieces)
        assertEquals(reports.size, recorded.size)
    }

    @Test
    fun resumingAtTheEndReportsThatItIsDone() = runTest {
        val reports = mutableListOf<TranscriptionProgress>()

        val lines = engine().transcribe(source, Duration.ofSeconds(90), reports::add)

        assertEquals(emptyList<TranscriptLine>(), lines)
        assertEquals(listOf(TranscriptionProgress(1f, Duration.ofSeconds(70), emptyList())), reports)
        assertTrue(recorded.isEmpty())
    }

    @Test
    fun silenceGivesNoLinesButFinishes() = runTest {
        val quiet = AudioSource(listOf(AudioSide(FileRef("quiet"), Speaker.Them)))
        val engine = OnDeviceSpeechToText(
            coordinator,
            { live },
            { FakeRecorded(0) },
            { recording(0f, 10) },
            testAppDispatchers(testScheduler),
        )
        val reports = mutableListOf<TranscriptionProgress>()

        assertEquals(emptyList<TranscriptLine>(), engine.transcribe(quiet, onProgress = reports::add))
        assertEquals(1f, reports.single().fraction)
    }

    @Test
    fun aCallInterruptsAndTheWorkGoesOnLater() = runTest {
        val engine = engine()
        val reports = mutableListOf<TranscriptionProgress>()
        var interrupted: EngineProblem? = null
        launch { interrupted = problemOf { engine.transcribe(source, onProgress = reports::add) }.problem }
        advanceTimeBy(2_500)

        callActive.value = true
        runCurrent()
        advanceTimeBy(2_000)

        assertEquals(EngineProblem.Interrupted, interrupted)
        assertTrue(recorded.single().closed && mine.closed)
        assertEquals(2, reports.size)
        callActive.value = false
        val rest = engine.transcribe(source, reports.last().doneUpTo)
        val whole = engine.transcribe(source)
        assertEquals(whole, reports.flatMap { it.lines } + rest)
    }

    @Test
    fun cancellingFreesTheModelAndTheFiles() = runTest {
        val engine = engine()
        val work = launch { engine.transcribe(source) }
        advanceTimeBy(1_500)

        work.cancel()
        work.join()

        assertTrue(recorded.single().closed && mine.closed && theirs.closed)
        assertEquals(1, recorded.single().recognized)
        assertEquals(emptySet<ModelKind>(), coordinator.loaded.value)
    }

    @Test
    fun unreadableSoundFailsWithoutLoadingAModel() = runTest {
        val missing = AudioSource(listOf(source.sides[0], AudioSide(FileRef("gone"), Speaker.Them)))

        val failed = problemOf { engine().transcribe(missing) }

        assertEquals(EngineProblem.UnreadableAudio, failed.problem)
        assertTrue(recorded.isEmpty() && mine.closed)
    }

    @Test
    fun soundThatStopsBeingReadableIsReported() = runTest {
        theirs.broken = true

        assertEquals(EngineProblem.UnreadableAudio, problemOf { engine().transcribe(source) }.problem)
        assertTrue(recorded.single().closed)
    }

    @Test
    fun aMissingModelAndAFailingOneAreReported() = runTest {
        val missing = EngineProblem.ModelMissing(ModelKind.Transcription)
        val none = engine(loadRecorded = { throw EngineException(missing) })
        assertEquals(missing, problemOf { none.transcribe(source) }.problem)

        val model = FakeRecorded(0).apply { failure = OutOfMemoryError() }
        val failed = problemOf { engine(loadRecorded = { model }).transcribe(source) }

        assertEquals(EngineProblem.Failed, failed.problem)
        assertTrue(failed.cause is SttFailure.OutOfMemory)
        assertTrue(model.closed)
    }

    private fun second(rate: Int = SPEECH_RATE) = AudioChunk(FloatArray(rate), rate)

    @Test
    fun liveSoundBecomesPartialAndFinalLines() = runTest {
        val audio = flow {
            repeat(3) {
                emit(second())
                delay(1_000)
            }
        }

        val events = engine().live(audio, Speaker.Them).toList()

        val partials = events.filterIsInstance<TranscriptEvent.Partial>().map { it.line }
        val finals = events.filterIsInstance<TranscriptEvent.Final>().map { it.line }
        assertEquals(listOf("word 1", "word 2", "word 3"), partials.map { it.text })
        // The last line was still unfinished when the sound ended.
        assertEquals(listOf("done 1", "done 2", "word 3"), finals.map { it.text })
        assertEquals(partials.map { it.id to it.at }, finals.map { it.id to it.at })
        assertEquals(listOf(0L, 1L, 2L), partials.map { it.at.seconds })
        assertTrue(finals.all { it.speaker == Speaker.Them })
        assertEquals(0, live.openStreams)
        assertTrue(live.closed)
    }

    @Test
    fun liveSoundOfOtherRatesReachesTheModelAtSixteenKilohertz() = runTest {
        val audio = flow {
            emit(second(48_000))
            emit(second(48_000))
            emit(second(8_000))
        }

        engine().live(audio, Speaker.Me).collect()

        assertTrue(live.accepted.sum() <= 3 * SPEECH_RATE)
        // Anything not heard was skipped, since this sound arrived all at once.
        assertTrue(live.accepted.sum() >= SPEECH_RATE)
    }

    @Test
    fun aSlowModelSkipsSoundAndNeverHoldsItBack() = runTest {
        val slow = FakeLive(stepMillis = 5_000)
        var sent = 0
        val audio = flow {
            repeat(10) {
                emit(second())
                sent++
                delay(1_000)
            }
        }
        val events = mutableListOf<TranscriptEvent>()
        val work = launch { engine(liveModel = slow).live(audio, Speaker.Them).collect { events += it } }

        advanceTimeBy(10_500)
        assertEquals(10, sent)
        work.join()

        val skipped = events.filterIsInstance<TranscriptEvent.Skipped>()
        assertTrue(skipped.isNotEmpty())
        val heard = slow.accepted.sum() / SPEECH_RATE.toLong()
        assertEquals(10, heard + skipped.sumOf { it.length.seconds })
        // A line after a gap still starts where its sound arrived.
        val last = events.filterIsInstance<TranscriptEvent.Partial>().last().line
        assertEquals(Duration.ofSeconds(9), last.at)
        assertEquals(Duration.ofSeconds(1), skipped.first().at)
    }

    @Test
    fun bothSidesShareTheLiveModelAndStoppingFreesIt() = runTest {
        val engine = engine()
        val endless = flow {
            while (true) {
                emit(second())
                delay(1_000)
            }
        }
        val me = launch { engine.live(endless, Speaker.Me).collect() }
        val them = launch { engine.live(endless, Speaker.Them).collect() }
        advanceTimeBy(2_500)
        assertEquals(2, live.openStreams)

        me.cancel()
        me.join()
        assertTrue(!live.closed)
        them.cancel()
        them.join()

        assertEquals(0, live.openStreams)
        assertTrue(live.closed)
        assertEquals(emptySet<ModelKind>(), coordinator.loaded.value)
    }

    @Test
    fun stoppingEarlyFreesTheStream() = runTest {
        val audio = flow {
            repeat(5) {
                emit(second())
                delay(1_000)
            }
        }

        engine().live(audio, Speaker.Me).take(1).collect()
        runCurrent()

        assertEquals(0, live.openStreams)
        assertTrue(live.closed)
    }

    @Test
    fun liveFailuresAreReported() = runTest {
        live.failure = IllegalStateException()

        val failed = problemOf { engine().live(flow { emit(second()) }, Speaker.Me).collect() }

        assertEquals(EngineProblem.Failed, failed.problem)
        assertEquals(0, live.openStreams)
        assertTrue(live.closed)
    }
}
