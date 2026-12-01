package dev.smartdialer.domain.speech

import dev.smartdialer.model.ModelKind
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ModelCoordinatorTest {
    private val log = mutableListOf<String>()
    private val callActive = MutableStateFlow(false)
    private val coordinator = ModelCoordinator(callActive)

    private fun slot(kind: ModelKind) = ModelSlot<LoadedModel>(kind) {
        log += "load $kind"
        object : LoadedModel {
            override suspend fun close() {
                delay(5)
                log += "close $kind"
            }
        }
    }

    private val transcription = slot(ModelKind.Transcription)
    private val summary = slot(ModelKind.Summary)
    private val live = slot(ModelKind.LiveTranscription)
    private val voice = slot(ModelKind.Voice)

    /** Starts work that holds [slot] until the returned signal completes. */
    private fun TestScope.hold(slot: ModelSlot<LoadedModel>): CompletableDeferred<Unit> {
        val done = CompletableDeferred<Unit>()
        launch { coordinator.use(slot) { done.await() } }
        runCurrent()
        return done
    }

    private suspend fun problemOf(work: suspend () -> Unit): EngineProblem? = try {
        work()
        null
    } catch (failed: EngineException) {
        failed.problem
    }

    @Test
    fun largeModelsTakeTurns() = runTest {
        val first = hold(transcription)
        val second = hold(summary)
        assertEquals(listOf("load Transcription"), log)
        assertEquals(setOf(ModelKind.Transcription), coordinator.loaded.value)
        first.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("load Transcription", "close Transcription", "load Summary"), log)
        second.complete(Unit)
        advanceUntilIdle()
        assertEquals("close Summary", log.last())
        assertEquals(emptySet<ModelKind>(), coordinator.loaded.value)
    }

    @Test
    fun largeWorkWaitsForTheCallToEnd() = runTest {
        callActive.value = true
        val work = async { coordinator.use(summary) { "done" } }
        advanceUntilIdle()
        assertEquals(emptyList<String>(), log)
        callActive.value = false
        assertEquals("done", work.await())
        assertEquals(listOf("load Summary", "close Summary"), log)
    }

    @Test
    fun aCallInterruptsLargeWorkAndClosesItsModel() = runTest {
        val work = async { problemOf { coordinator.use(summary) { awaitCancellation() } } }
        runCurrent()
        callActive.value = true
        assertEquals(EngineProblem.Interrupted, work.await())
        assertEquals(listOf("load Summary", "close Summary"), log)
    }

    @Test
    fun aLiveModelLoadsOnlyAfterTheLargeOneIsClosed() = runTest {
        val large = async { problemOf { coordinator.use(transcription) { awaitCancellation() } } }
        runCurrent()
        val done = hold(live)
        advanceUntilIdle()
        assertEquals(EngineProblem.Interrupted, large.await())
        assertEquals(listOf("load Transcription", "close Transcription", "load LiveTranscription"), log)
        done.complete(Unit)
    }

    @Test
    fun liveModelsAreSharedAndClosedByTheLastUser() = runTest {
        val one = hold(live)
        val two = hold(live)
        val speaking = hold(voice)
        assertEquals(listOf("load LiveTranscription", "load Voice"), log)
        one.complete(Unit)
        advanceUntilIdle()
        assertEquals(2, log.size)
        two.complete(Unit)
        speaking.complete(Unit)
        advanceUntilIdle()
        assertEquals(setOf("close LiveTranscription", "close Voice"), log.drop(2).toSet())
        assertEquals("ok", coordinator.use(summary) { "ok" })
    }

    @Test
    fun cancellingClosesTheModelAndFreesTheTurn() = runTest {
        val running = launch { coordinator.use(summary) { awaitCancellation() } }
        val speaking = hold(voice)
        speaking.complete(Unit)
        advanceUntilIdle()
        running.cancelAndJoin()
        val listening = launch { coordinator.use(live) { awaitCancellation() } }
        runCurrent()
        listening.cancelAndJoin()
        val again = launch { coordinator.use(transcription) { awaitCancellation() } }
        runCurrent()
        again.cancelAndJoin()
        assertEquals(log.count { it.startsWith("load") }, log.count { it.startsWith("close") })
        assertEquals(emptySet<ModelKind>(), coordinator.loaded.value)
    }

    @Test
    fun failuresCloseTheModelAndFreeTheTurn() = runTest {
        val broken = ModelSlot<LoadedModel>(ModelKind.Summary) {
            throw EngineException(EngineProblem.ModelMissing(ModelKind.Summary))
        }
        assertEquals(
            EngineProblem.ModelMissing(ModelKind.Summary),
            problemOf { coordinator.use(broken) {} },
        )
        assertEquals(
            EngineProblem.Failed,
            problemOf { coordinator.use(summary) { throw EngineException(EngineProblem.Failed) } },
        )
        assertEquals(
            EngineProblem.Failed,
            problemOf { coordinator.use(voice) { throw EngineException(EngineProblem.Failed) } },
        )
        coordinator.use(transcription) {}
        assertEquals(log.count { it.startsWith("load") }, log.count { it.startsWith("close") })
    }
}
