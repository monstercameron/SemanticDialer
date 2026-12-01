package dev.smartdialer.engine.speech.stt

import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.engine.speech.models.CatalogFile
import dev.smartdialer.engine.speech.models.CatalogModel
import dev.smartdialer.engine.speech.models.IMPORT_MARKER
import dev.smartdialer.engine.speech.models.InstalledModels
import dev.smartdialer.engine.speech.models.ModelCatalog
import dev.smartdialer.model.ModelId
import dev.smartdialer.model.ModelKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch

class SttModelsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val kind = ModelKind.Transcription
    private val catalog = ModelCatalog(
        listOf(
            CatalogModel(ModelId("tiny"), kind, "Tiny", "", "", "", listOf(CatalogFile("a.bin", 3, "0".repeat(64)))),
        ),
    )

    private fun problemOf(work: () -> Unit): EngineException = assertThrows(EngineException::class.java, work)

    private fun find() = modelFolder(InstalledModels(folder.root, catalog), kind, catalog)

    @Test
    fun aModelThatWasNeverImportedIsMissing() {
        assertEquals(EngineProblem.ModelMissing(kind), problemOf { find() }.problem)
    }

    @Test
    fun aModelWhoseFilesNoLongerFitIsCorrupt() {
        val model = File(folder.root, "tiny").apply { mkdirs() }
        File(model, IMPORT_MARKER).writeText("1")
        File(model, "a.bin").writeText("ab")

        val failed = problemOf { find() }

        assertEquals(EngineProblem.LoadFailed(kind), failed.problem)
        assertTrue(failed.cause is SttFailure.CorruptModel)
        File(model, "a.bin").writeText("abc")
        assertEquals(model, find())
    }

    @Test
    fun tooLittleMemoryStopsALoad() {
        requireMemory(kind, needed = 10, available = 10)

        val failed = problemOf { requireMemory(kind, needed = 11, available = 10) }

        assertEquals(EngineProblem.LoadFailed(kind), failed.problem)
        assertTrue(failed.cause is SttFailure.OutOfMemory)
    }

    @Test
    fun aModelIsUsedAndFreedOnItsOwnThreadOnce() = runBlocking {
        val threads = mutableListOf<String>()
        fun here() {
            threads += Thread.currentThread().name.substringBefore(" @")
        }
        val model = OnOwnThread.load(kind, modelThread("model"), { here() }, { here() })

        model.run { here() }
        model.close()
        model.close()

        assertEquals(listOf("model", "model", "model"), threads)
    }

    @Test
    fun loadFailuresAreTyped() = runBlocking {
        suspend fun fail(thrown: Throwable): EngineException = try {
            OnOwnThread.load<Any>(kind, modelThread("model"), { throw thrown }, {})
            error("Loaded.")
        } catch (failed: EngineException) {
            failed
        }

        assertTrue(fail(OutOfMemoryError()).cause is SttFailure.OutOfMemory)
        assertTrue(fail(IllegalArgumentException("bad file")).cause is SttFailure.CorruptModel)
        assertTrue(fail(UnsatisfiedLinkError()).cause is UnsatisfiedLinkError)
        assertEquals(EngineProblem.LoadFailed(kind), fail(RuntimeException()).problem)
    }

    @Test
    fun aModelLoadedAfterCancellingIsFreed() = runBlocking {
        val started = CountDownLatch(1)
        val goOn = CountDownLatch(1)
        var freed = 0
        val loading = launch(Dispatchers.Default) {
            OnOwnThread.load(
                kind,
                modelThread("model"),
                create = {
                    started.countDown()
                    goOn.await()
                },
                release = { freed++ },
            )
            error("A cancelled load returned.")
        }
        started.await()
        loading.cancel()
        goOn.countDown()
        loading.cancelAndJoin()

        assertEquals(1, freed)
    }

    @Test
    fun workFailuresAreTyped() {
        fun fail(thrown: Throwable) = problemOf { engineWork { throw thrown } }

        assertEquals(EngineProblem.UnreadableAudio, fail(IOException()).problem)
        assertEquals(EngineProblem.Failed, fail(IllegalStateException()).problem)
        assertTrue(fail(OutOfMemoryError()).cause is SttFailure.OutOfMemory)
        assertThrows(CancellationException::class.java) { engineWork { throw CancellationException() } }
    }
}
