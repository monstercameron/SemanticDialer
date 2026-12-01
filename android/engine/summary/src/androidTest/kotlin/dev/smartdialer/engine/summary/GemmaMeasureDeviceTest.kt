package dev.smartdialer.engine.summary

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.domain.speech.ModelCoordinator
import dev.smartdialer.model.LineId
import dev.smartdialer.model.ModelKind
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Duration
import kotlin.concurrent.thread
import kotlin.time.Duration.Companion.minutes

private const val TAG = "EngineMeasure"

/**
 * Measures the real summary model on the CPU: load time, speed, memory, long calls and stopping.
 * Everything is logged with the tag `EngineMeasure`. Run one test at a time (`-e class ...#name`),
 * so that the peak memory is its own. Skipped unless the model is on the device (see
 * GemmaSummaryDeviceTest). An emulator's speed says nothing about a phone's.
 */
@RunWith(AndroidJUnit4::class)
class GemmaMeasureDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val callActive = MutableStateFlow(false)
    private val coordinator = ModelCoordinator(callActive)

    private fun summarizer(limits: SummaryLimits = SummaryLimits(), useGpu: Boolean = false): TranscriptSummarizer {
        val folder = listOfNotNull(
            InstrumentationRegistry.getArguments().getString("smartdialerGemmaDir")?.let(::File),
            context.getExternalFilesDir(null),
            context.filesDir,
        ).firstOrNull { File(it, GEMMA_FILE).canRead() }
        assumeTrue("Skipped: $GEMMA_FILE is not on the device.", folder != null)
        return gemmaSummarizer(context, coordinator, { folder }, { useGpu }, limits)
    }

    @Test
    fun aShortCall() = runBlocking { measure("short call", summarizer(), shortCall()) }

    @Test
    fun aShortCallAskingForTheGpu() = runBlocking { measure("GPU asked", summarizer(useGpu = true), shortCall()) }

    /** A small context makes a call of a few minutes need several parts and a merge. */
    @Test
    fun aCallInSeveralParts() = runBlocking {
        val limits = SummaryLimits(contextTokens = 2_048, outputTokens = 512)
        val lines = longCall(2_500)
        val parts = chunk(cleanTranscript(lines), partBudget(limits)).size
        assertTrue("$parts parts", parts >= 3)
        measure("$parts parts", summarizer(limits), lines)
    }

    /** One part filled to the estimate's limit must still fit the model's real context. */
    @Test
    fun aCallThatFillsTheContext() = runBlocking {
        val limits = SummaryLimits()
        var tokens = partBudget(limits)
        while (chunk(cleanTranscript(longCall(tokens)), partBudget(limits)).size > 1) tokens -= 50
        measure("full context, about $tokens estimated tokens", summarizer(limits), longCall(tokens))
    }

    /** As above with numbers throughout, which cost the model the most tokens. */
    @Test
    fun aCallFullOfNumbersFits() = runBlocking {
        val limits = SummaryLimits()
        fun numbers(count: Int) = List(count) {
            line(it, if (it % 2 == 0) Speaker.Them else Speaker.Me, "Order ${482_913 + it} costs ${1_207 + it}.45.")
        }
        var count = 400
        while (chunk(cleanTranscript(numbers(count)), partBudget(limits)).size > 1) count -= 5
        measure("numbers, $count lines", summarizer(limits), numbers(count), mustSummarize = false)
    }

    @Test
    fun stoppingAndACallComingIn() = runBlocking {
        val summarizer = summarizer()
        val memory = MemoryWatch("stopping")
        withTimeout(15.minutes) {
            val writing = CompletableDeferred<Unit>()
            val job = async(Dispatchers.Default) {
                summarizer.summarizeWithDetails(shortCall()) {
                    if (it.stage == SummaryStage.Reading && it.fraction > 0f) writing.complete(Unit)
                }
            }
            writing.await()
            val cancelled = System.nanoTime()
            job.cancelAndJoin()
            log("Cancelled while writing: stopped and released after ${since(cancelled)} ms")
            assertEquals(emptySet<ModelKind>(), coordinator.loaded.value)

            supervisorScope {
                val again = CompletableDeferred<Unit>()
                val interrupted = async(Dispatchers.Default) {
                    summarizer.summarizeWithDetails(shortCall()) {
                        if (it.stage == SummaryStage.Reading && it.fraction > 0f) again.complete(Unit)
                    }
                }
                again.await()
                val called = System.nanoTime()
                callActive.value = true
                val failed = runCatching { interrupted.await() }.exceptionOrNull()
                log("Call came in while writing: $failed after ${since(called)} ms")
                assertEquals(EngineProblem.Interrupted, (failed as? EngineException)?.problem)
                assertEquals(emptySet<ModelKind>(), coordinator.loaded.value)
                callActive.value = false
            }
            // The model loads and works again afterwards.
            assertFalse(summarizer.summarizeWithDetails(shortCall()).quoted)
        }
        memory.close()
    }

    private suspend fun measure(
        name: String,
        summarizer: TranscriptSummarizer,
        lines: List<TranscriptLine>,
        mustSummarize: Boolean = true,
    ) {
        val memory = MemoryWatch(name)
        val start = System.nanoTime()
        var loaded = 0L
        var firstText = 0L
        var part = 0
        val result = withTimeout(25.minutes) {
            summarizer.summarizeWithDetails(lines) {
                if (it.stage == SummaryStage.Reading) {
                    if (loaded == 0L) loaded = since(start)
                    if (it.part != part) {
                        part = it.part
                        log("$name: part ${it.part} of ${it.parts} started at ${since(start)} ms")
                    } else if (firstText == 0L && it.fraction > 0f) {
                        firstText = since(start)
                    }
                } else if (it.stage != SummaryStage.Loading) {
                    log("$name: ${it.stage} at ${since(start)} ms")
                }
            }
        }
        val total = since(start)
        memory.close()
        val spoken = cleanTranscript(lines)
        log(
            "$name: ${spoken.size} lines, about ${spoken.sumOf { it.tokens() }} estimated tokens; load $loaded ms, " +
                "first words after $firstText ms, total $total ms; quoted ${result.quoted}, " +
                "dropped ${result.dropped}",
        )
        result.summary.points.forEach { log("$name point: $it") }
        result.summary.nextSteps.forEach { log("$name next step: $it") }
        if (mustSummarize) {
            assertFalse("The model's answer was not usable: $result", result.quoted)
            assertTrue(result.summary.points.isNotEmpty())
        }
        assertTrue(coordinator.loaded.value.isEmpty())
    }

    private fun line(index: Int, speaker: Speaker, text: String) =
        TranscriptLine(LineId("measure-$index"), Duration.ofSeconds(index * 5L), speaker, text)

    private fun shortCall() = listOf(
        Speaker.Them to "Hi, this is Dana from the furniture shop about your blue sofa.",
        Speaker.Me to "Hi Dana. Is it still coming this week?",
        Speaker.Them to "I am sorry, the delivery is delayed. We can bring it next Tuesday afternoon.",
        Speaker.Me to "Next Tuesday afternoon is fine. Please email me a new invoice.",
        Speaker.Them to "I will email the new invoice today.",
    ).mapIndexed { i, (speaker, text) -> line(i, speaker, text) }

    /** A made-up call about one flat after another, at least [tokens] estimated tokens long. */
    private fun longCall(tokens: Int): List<TranscriptLine> {
        val topics = listOf("kitchen", "bathroom", "balcony", "parking space", "heating", "front door", "garden")
        val days = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday")
        val lines = mutableListOf<TranscriptLine>()
        var used = 0
        var round = 0
        while (used < tokens) {
            val topic = topics[round % topics.size]
            val day = days[round % days.size]
            val said = listOf(
                Speaker.Them to "Now about the $topic in the flat, the owner wants to repair it before you move in.",
                Speaker.Me to "That is good. What is wrong with the $topic at the moment?",
                Speaker.Them to "It was damaged by the last tenant and a worker has to look at it on $day.",
                Speaker.Me to "Please send me a message when the $topic is finished.",
                Speaker.Them to "I will send you a message about the $topic after $day.",
            )
            for ((speaker, text) in said) {
                val next = line(lines.size, speaker, text)
                used += cleanTranscript(listOf(next)).single().tokens()
                if (used > tokens && lines.isNotEmpty()) return lines
                lines += next
            }
            round++
        }
        return lines
    }

    private fun since(start: Long) = (System.nanoTime() - start) / 1_000_000

    /** Watches the process's memory until closed, and logs the most it held. */
    private inner class MemoryWatch(private val name: String) {
        private val before = status("VmRSS")
        private var anonymous = 0L

        @Volatile
        private var watching = true
        private val watcher = thread {
            while (watching) {
                anonymous = maxOf(anonymous, status("RssAnon"))
                Thread.sleep(100)
            }
        }

        fun close() {
            watching = false
            watcher.join()
            log(
                "$name memory: resident $before MB before, peak ${status("VmHWM")} MB, " +
                    "peak unshared (anonymous) $anonymous MB, ${status("VmRSS")} MB after",
            )
        }

        private fun status(key: String): Long = File("/proc/self/status").readLines()
            .first { it.startsWith("$key:") }.split(Regex("\\s+"))[1].toLong() / 1024
    }

    private fun log(message: String) {
        Log.i(TAG, message)
    }
}
