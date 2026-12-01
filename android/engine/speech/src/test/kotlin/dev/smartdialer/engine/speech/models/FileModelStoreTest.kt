package dev.smartdialer.engine.speech.models

import dev.smartdialer.domain.speech.DeleteResult
import dev.smartdialer.domain.speech.ImportProgress
import dev.smartdialer.domain.speech.ImportRejection
import dev.smartdialer.domain.speech.ImportResult
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.ModelId
import dev.smartdialer.model.ModelKind
import dev.smartdialer.testing.platform.TestTimeSource
import dev.smartdialer.testing.platform.testAppDispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

private fun bytes(size: Int, seed: Int) = ByteArray(size) { (it * 31 + seed).toByte() }

private fun entry(name: String, content: ByteArray) =
    CatalogFile(name, content.size.toLong(), MessageDigest.getInstance("SHA-256").digest(content).toHex())

private fun pick(name: String, content: ByteArray, size: Long? = content.size.toLong()) =
    PickedFile(name, size) { ByteArrayInputStream(content) }

@OptIn(ExperimentalCoroutinesApi::class)
class FileModelStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val weights = bytes(1_000, 1)
    private val tokens = bytes(70, 2)
    private val voiceBytes = bytes(300, 3)

    private val transcription = CatalogModel(
        ModelId("words-1"),
        ModelKind.Transcription,
        "Words",
        "https://example.invalid/words",
        "MIT",
        "Someone",
        listOf(entry("weights.onnx", weights), entry("tokens.txt", tokens)),
    )
    private val voice = transcription.copy(
        id = ModelId("voice-1"),
        kind = ModelKind.Voice,
        files = listOf(entry("voice.bin", voiceBytes)),
    )
    private val catalog = ModelCatalog(listOf(transcription, voice))

    /** What the picker offers; each test sets it. */
    private var offered = listOf(pick("weights.onnx", weights), pick("tokens.txt", tokens))
    private var listing: (() -> Nothing)? = null
    private var free = 1_000_000L
    private val reserved = mutableListOf<Long>()
    private val loaded = mutableSetOf<ModelKind>()
    private val sources = listOf(FileRef("content://pick"))

    private val root: File by lazy { File(folder.root, "models") }

    private fun TestScope.store() = FileModelStore(
        root = root,
        picked = {
            listing?.invoke()
            offered
        },
        space = object : StorageSpace {
            override fun availableBytes(directory: File) = free

            override fun reserve(directory: File, bytes: Long) {
                reserved += bytes
            }
        },
        time = TestTimeSource(testScheduler),
        dispatchers = testAppDispatchers(testScheduler),
        inUse = { loaded },
        catalog = catalog,
        chunkBytes = 64,
    )

    private suspend fun FileModelStore.take(
        kind: ModelKind = ModelKind.Transcription,
        onProgress: (ImportProgress) -> Unit = {},
    ) = import(sources, kind, onProgress)

    private suspend fun FileModelStore.reason(kind: ModelKind = ModelKind.Transcription) =
        (take(kind) as ImportResult.Rejected).reason

    private fun entries() = root.list().orEmpty().sorted()

    @Test
    fun aCompleteModelIsCopiedAndListed() = runTest {
        val store = store()
        val reports = mutableListOf<ImportProgress>()
        val result = store.take { reports += it } as ImportResult.Imported

        assertFalse(result.replaced)
        assertEquals(ModelId("words-1"), result.model.id)
        assertEquals(1_070L, result.model.sizeBytes)
        assertEquals(transcription.sha256, result.model.sha256)
        assertEquals(TestTimeSource.DEFAULT_START, result.model.importedAt)
        assertEquals(listOf(result.model), store.models().first())
        assertEquals(listOf("words-1"), entries())
        val installed = InstalledModels(root, catalog)
        val copy = installed.directory(ModelKind.Transcription)!!
        assertArrayEquals(weights, File(copy, "weights.onnx").readBytes())
        assertArrayEquals(tokens, File(copy, "tokens.txt").readBytes())
        assertNull(installed.directory(ModelKind.Voice))
        assertEquals(listOf(1_070L), reserved)
        assertEquals(ImportProgress(0, 1_070), reports.first())
        assertEquals(ImportProgress(1_070, 1_070), reports.last())
        assertEquals(reports.map { it.bytesDone }.sorted(), reports.map { it.bytesDone })
    }

    @Test
    fun theListFollowsImportsAndDeletes() = runTest {
        val store = store()
        val seen = mutableListOf<List<ModelId>>()
        val watching = launch(UnconfinedTestDispatcher(testScheduler)) {
            store.models().take(3).toList().forEach { list -> seen += list.map { it.id } }
        }
        advanceUntilIdle()
        store.take()
        advanceUntilIdle()
        assertEquals(DeleteResult.Deleted, store.delete(transcription.id))
        advanceUntilIdle()
        watching.join()
        assertEquals(listOf(emptyList(), listOf(transcription.id), emptyList()), seen)
    }

    @Test
    fun anImportedModelIsStillThereAfterARestart() = runTest {
        val model = (store().take() as ImportResult.Imported).model
        assertEquals(listOf(model), store().models().first())
    }

    @Test
    fun unknownFilesAreRefused() = runTest {
        offered = listOf(pick("model.gguf", weights))
        assertEquals(ImportRejection.UnknownFiles, store().reason())
        offered = emptyList()
        assertEquals(ImportRejection.UnknownFiles, store().reason())
        // A kind the catalog has no model for.
        assertEquals(ImportRejection.UnknownFiles, store().reason(ModelKind.Summary))
        assertEquals(emptyList<String>(), entries())
    }

    @Test
    fun otherPickedFilesAreNeverCopied() = runTest {
        offered += PickedFile("espeak-data", 5) { error("Must not be opened.") }
        val store = store()
        assertTrue(store.take() is ImportResult.Imported)
        assertEquals(
            listOf(IMPORT_MARKER, "tokens.txt", "weights.onnx"),
            File(root, "words-1").list()!!.sorted(),
        )
    }

    @Test
    fun missingFilesAreNamed() = runTest {
        offered = listOf(pick("tokens.txt", tokens))
        assertEquals(ImportRejection.MissingFiles(listOf("weights.onnx")), store().reason())
        assertEquals(emptyList<String>(), entries())
    }

    @Test
    fun aWrongSizeIsRefusedBeforeAnythingIsCopied() = runTest {
        offered = listOf(
            PickedFile("weights.onnx", 1_000) { error("Must not be opened.") },
            pick("tokens.txt", bytes(71, 2)),
        )
        assertEquals(ImportRejection.DamagedFile("tokens.txt"), store().reason())
        assertEquals(emptyList<String>(), entries())
    }

    @Test
    fun aWrongChecksumIsRefused() = runTest {
        val changed = weights.copyOf().also { it[999]++ }
        offered = listOf(pick("weights.onnx", changed), pick("tokens.txt", tokens))
        assertEquals(ImportRejection.DamagedFile("weights.onnx"), store().reason())
        assertEquals(emptyList<String>(), entries())
        assertEquals(emptyList<Any>(), store().models().first())
    }

    @Test
    fun aSizeThatWasNotToldIsCheckedWhileCopying() = runTest {
        for (wrong in listOf(weights.copyOf(999), weights.copyOf(1_001), ByteArray(0))) {
            offered = listOf(pick("weights.onnx", wrong, size = null), pick("tokens.txt", tokens))
            assertEquals(ImportRejection.DamagedFile("weights.onnx"), store().reason())
        }
        offered = listOf(pick("weights.onnx", weights, size = null), pick("tokens.txt", tokens, size = null))
        assertTrue(store().take() is ImportResult.Imported)
    }

    @Test
    fun anEndlessFileIsStoppedAtItsExpectedSize() = runTest {
        var read = 0L
        val endless = object : InputStream() {
            override fun read() = 0.also { read++ }

            override fun read(target: ByteArray, offset: Int, length: Int) = length.also { read += length }
        }
        offered = listOf(PickedFile("weights.onnx", null) { endless }, pick("tokens.txt", tokens))
        assertEquals(ImportRejection.DamagedFile("weights.onnx"), store().reason())
        assertTrue(read <= 1_000 + 64)
    }

    @Test
    fun amongFilesOfOneNameTheRightOneIsFound() = runTest {
        offered = listOf(
            pick("tokens.txt", bytes(70, 9)),
            pick("weights.onnx", weights),
            pick("tokens.txt", tokens),
        )
        assertTrue(store().take() is ImportResult.Imported)
        assertArrayEquals(tokens, File(root, "words-1/tokens.txt").readBytes())
    }

    @Test
    fun aFullPhoneRefusesTheImport() = runTest {
        free = 1_069
        assertEquals(ImportRejection.NotEnoughSpace(1_070, 1_069), store().reason())
        assertEquals(emptyList<String>(), entries())
        free = 1_070
        assertTrue(store().take() is ImportResult.Imported)
    }

    @Test
    fun filesThatCannotBeReadAreReported() = runTest {
        listing = { throw IOException("gone") }
        assertEquals(ImportRejection.Unreadable, store().reason())
        listing = { throw SecurityException("no access") }
        assertEquals(ImportRejection.Unreadable, store().reason())
        listing = null
        offered = listOf(
            pick("weights.onnx", weights),
            PickedFile("tokens.txt", 70) { throw IOException("gone") },
        )
        assertEquals(ImportRejection.Unreadable, store().reason())
        assertEquals(emptyList<String>(), entries())
    }

    @Test
    fun runningOutOfRoomWhileCopyingIsReportedAsSuch() = runTest {
        offered = listOf(
            pick("weights.onnx", weights),
            PickedFile("tokens.txt", 70) {
                free = 10
                throw IOException("No space left on device")
            },
        )
        assertEquals(ImportRejection.NotEnoughSpace(1_070, 10), store().reason())
        assertEquals(emptyList<String>(), entries())
    }

    @Test
    fun importingAgainReplacesTheModel() = runTest {
        val store = store()
        store.take()
        testScheduler.advanceTimeBy(1_000)
        val again = store.take() as ImportResult.Imported
        assertTrue(again.replaced)
        assertEquals(TestTimeSource.DEFAULT_START.plusSeconds(1), again.model.importedAt)
        assertEquals(listOf(again.model), store.models().first())
        assertEquals(listOf("words-1"), entries())
    }

    @Test
    fun aRefusedReplacementKeepsTheEarlierCopy() = runTest {
        val store = store()
        val first = (store.take() as ImportResult.Imported).model
        offered = listOf(pick("weights.onnx", bytes(1_000, 8)), pick("tokens.txt", tokens))
        assertEquals(ImportRejection.DamagedFile("weights.onnx"), store.reason())
        assertEquals(listOf(first), store.models().first())
        assertArrayEquals(weights, File(root, "words-1/weights.onnx").readBytes())
        assertEquals(listOf("words-1"), entries())
    }

    @Test
    fun aCancelledImportLeavesNothing() = runTest {
        val store = store()
        var reports = 0
        var finished = false
        val work = launch {
            store.take { if (++reports == 3) cancel() }
            finished = true
        }
        work.join()
        assertTrue(work.isCancelled)
        assertFalse(finished)
        assertEquals(3, reports)
        assertEquals(emptyList<String>(), entries())
        assertEquals(emptyList<Any>(), store.models().first())
        assertTrue(store.take() is ImportResult.Imported)
    }

    @Test
    fun cancellingAReplacementKeepsTheEarlierCopy() = runTest {
        val store = store()
        val first = (store.take() as ImportResult.Imported).model
        // Cancelled after the last byte, just before the swap.
        val work = launch { store.take { if (it.bytesDone == it.bytesTotal) cancel() } }
        work.join()
        assertTrue(work.isCancelled)
        assertEquals(listOf(first), store.models().first())
        assertEquals(listOf("words-1"), entries())
    }

    @Test
    fun aLoadedModelIsNeitherReplacedNorDeleted() = runTest {
        val store = store()
        store.take()
        loaded += ModelKind.Transcription
        assertEquals(ImportRejection.InUse, store.reason())
        assertEquals(DeleteResult.InUse, store.delete(transcription.id))
        assertEquals(1, store.models().first().size)
        // Another kind is not affected.
        offered = listOf(pick("voice.bin", voiceBytes))
        assertTrue(store.take(ModelKind.Voice) is ImportResult.Imported)
    }

    @Test
    fun aModelLoadedDuringItsReplacementIsKept() = runTest {
        val store = store()
        store.take()
        val result = store.take { loaded += ModelKind.Transcription }
        assertEquals(ImportResult.Rejected(ImportRejection.InUse), result)
        assertEquals(listOf("words-1"), entries())
    }

    @Test
    fun deletingRemovesOnlyThatModel() = runTest {
        val store = store()
        store.take()
        offered = listOf(pick("voice.bin", voiceBytes))
        store.take(ModelKind.Voice)
        assertEquals(DeleteResult.Deleted, store.delete(transcription.id))
        assertEquals(DeleteResult.NotFound, store.delete(transcription.id))
        assertEquals(DeleteResult.NotFound, store.delete(ModelId("../voice-1")))
        assertEquals(listOf("voice-1"), entries())
        assertEquals(listOf(voice.id), store.models().first().map { it.id })
    }

    @Test
    fun leftoversOfAnInterruptedRunAreCleared() = runTest {
        for (name in listOf("words-1~partial", "words-1~deleted", "voice-1~partial")) {
            File(root, name).mkdirs()
            File(root, "$name/weights.onnx").writeBytes(weights)
        }
        assertEquals(emptyList<Any>(), store().models().first())
        assertEquals(emptyList<String>(), entries())
    }

    @Test
    fun aReplacementStoppedHalfwayBringsTheEarlierCopyBack() = runTest {
        val model = (store().take() as ImportResult.Imported).model
        // The process stopped after the earlier copy was moved aside.
        File(root, "words-1").renameTo(File(root, "words-1~old"))
        assertEquals(listOf(model), store().models().first())
        assertEquals(listOf("words-1"), entries())
        // The process stopped after the new copy was in place.
        File(root, "words-1~old").mkdirs()
        assertEquals(listOf(model), store().models().first())
        assertEquals(listOf("words-1"), entries())
    }

    @Test
    fun anIncompleteFolderIsNotAModel() = runTest {
        store().take()
        File(root, "words-1/tokens.txt").writeBytes(tokens.copyOf(69))
        assertEquals(emptyList<Any>(), store().models().first())
        assertNull(InstalledModels(root, catalog).directory(ModelKind.Transcription))
        File(root, "words-1/tokens.txt").writeBytes(tokens)
        File(root, "words-1/$IMPORT_MARKER").delete()
        assertEquals(emptyList<Any>(), store().models().first())
    }
}
