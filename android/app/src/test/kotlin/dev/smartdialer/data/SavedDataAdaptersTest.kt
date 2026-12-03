package dev.smartdialer.data

import dev.smartdialer.domain.data.NumberListImport
import dev.smartdialer.domain.export.MediaKind
import dev.smartdialer.domain.lists.ImportFailure
import dev.smartdialer.domain.lists.ImportProgress
import dev.smartdialer.domain.lists.ImportReport
import dev.smartdialer.domain.lists.ImportedList
import dev.smartdialer.domain.lists.ImportedListId
import dev.smartdialer.domain.lists.ListImportRequest
import dev.smartdialer.domain.lists.ListImportResult
import dev.smartdialer.domain.lists.ListTarget
import dev.smartdialer.domain.lists.NumberListRepository
import dev.smartdialer.domain.rules.DiallingPlan
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.NumberList
import dev.smartdialer.model.NumberListKind
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.testing.data.FakeRepositories
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Instant

private class MemoryLists : NumberListRepository {
    val saved = MutableStateFlow(emptyList<ImportedList>())
    val requests = mutableListOf<ListImportRequest>()
    var failure: ImportFailure? = null

    override fun lists(): Flow<List<ImportedList>> = saved

    override suspend fun import(request: ListImportRequest, onProgress: (ImportProgress) -> Unit): ListImportResult {
        requests += request
        failure?.let { return ListImportResult.Failed(it) }
        val old = (request.target as? ListTarget.Replace)?.let { target -> saved.value.first { it.id == target.id } }
        val kind = old?.kind ?: (request.target as ListTarget.New).kind
        val id = old?.id ?: ImportedListId(saved.value.size + 1L)
        val list = ImportedList(id, kind, request.sourceName, Instant.EPOCH, true, 3, 2, 0, 1)
        saved.value = saved.value.filterNot { it.id == id } + list
        return ListImportResult.Imported(list, ImportReport())
    }

    override suspend fun setEnabled(id: ImportedListId, enabled: Boolean) = false

    override suspend fun delete(id: ImportedListId) = false
}

class ListedRulesTest {
    private val lists = MemoryLists()
    private val rules = ListedRules(FakeRepositories().repositories.rules, { lists }, { DiallingPlan.NorthAmerica })

    @Test
    fun anImportMakesTheListAndTheNextReplacesIt() = runTest {
        val first = rules.importNumberList(NumberListKind.Spam, FileRef("content://a"), "a.csv")
        assertEquals(
            NumberList(NumberListKind.Spam, "a.csv", Instant.EPOCH, 5, 1),
            (first as NumberListImport.Imported).list,
        )
        rules.importNumberList(NumberListKind.Spam, FileRef("content://b"), "b.csv")
        assertEquals(ListTarget.Replace(ImportedListId(1)), lists.requests.last().target)
        assertEquals(DiallingPlan.NorthAmerica, lists.requests.last().home)
        assertEquals(listOf("b.csv"), rules.numberLists().first().map { it.sourceName })
    }

    @Test
    fun aFileThatCannotBeUsedChangesNothing() = runTest {
        lists.failure = ImportFailure.NotText
        assertEquals(
            NumberListImport.Unreadable,
            rules.importNumberList(NumberListKind.Spam, FileRef("content://a"), "a"),
        )
        assertTrue(rules.numberLists().first().isEmpty())
    }

    @Test
    fun listsThatCannotBeOpenedShowNothing() = runTest {
        val closed = ListedRules(FakeRepositories().repositories.rules, { null }, { null })
        assertTrue(closed.numberLists().first().isEmpty())
        assertEquals(
            NumberListImport.Unreadable,
            closed.importNumberList(NumberListKind.Spam, FileRef("content://a"), "a"),
        )
    }
}

class SpamNumbersTest {
    private val list = NumberList(NumberListKind.Spam, "spam.csv", Instant.EPOCH, 1)

    private fun marked(warn: Boolean, lists: List<NumberList> = listOf(list)) = spamCheck(
        flowOf(BlockingConfig(warnSpam = warn)),
        flowOf(lists),
    ) { it.raw.endsWith("100") }.marked(setOf(PhoneNumber("+15550100"), PhoneNumber("+15550111")))

    @Test
    fun onlyListedNumbersAreMarked() = runTest {
        assertEquals(setOf(PhoneNumber("+15550100")), marked(warn = true).first())
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun aChangedListIsCheckedAgain() = runTest {
        val lists = MutableStateFlow(listOf(list))
        var listed = "100"
        val seen = mutableListOf<Set<PhoneNumber>>()
        val check = spamCheck(flowOf(BlockingConfig()), lists) { it.raw.endsWith(listed) }
        backgroundScope.launch { check.marked(setOf(PhoneNumber("+15550111"))).collect(seen::add) }
        runCurrent()

        listed = "111"
        lists.value = listOf(list, list.copy(sourceName = "more.csv"))
        runCurrent()

        assertEquals(listOf(emptySet(), setOf(PhoneNumber("+15550111"))), seen)
    }

    @Test
    fun nothingIsMarkedWithTheWarningOffOrNoList() = runTest {
        assertTrue(marked(warn = false).first().isEmpty())
        assertTrue(marked(warn = true, lists = emptyList()).first().isEmpty())
    }
}

class AppFilesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val files by lazy { AppFiles(folder.root) }

    @Test
    fun aNewFileIsWrittenReadAndRemoved() {
        MediaKind.entries.forEach { kind ->
            val file = files.newFile(kind)
            files.write(file).use { it.write(byteArrayOf(1, 2, 3)) }
            assertEquals(3L, files.size(file))
            assertEquals(3, files.read(file)?.use { it.readBytes().size })
            assertTrue(files.delete(file))
            assertNull(files.read(file))
        }
    }

    @Test
    fun portraitsAreNamedAsThePortraitFolderNamesThem() {
        val file = files.newFile(MediaKind.Portrait)
        assertTrue(Regex("portrait/[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}\\.bin").matches(file.value))
        assertEquals(File(File(folder.root, "portraits"), file.value.removePrefix("portrait/")), files.path(file))
    }

    @Test
    fun aRecordingOpensAtItsPathInsideThePrivateFiles() {
        val file = files.newFile(MediaKind.Recording)
        assertEquals(File(folder.root, file.value), files.path(file))
    }

    @Test
    fun nothingOutsideTheAppsFoldersIsTouched() {
        val outside = folder.newFile("real-data.db")
        listOf(
            "real-data.db",
            "media/../real-data.db",
            "media/recording/../../real-data.db",
            "portrait/..",
            "content://provider/file",
            "sample:portrait/x.bin",
            "/etc/hosts",
        ).forEach { name ->
            assertNull(name, files.path(FileRef(name)))
            assertNull(name, files.read(FileRef(name)))
            // Nothing of the app's to remove, so it counts as gone.
            assertTrue(files.delete(FileRef(name)))
        }
        assertTrue(outside.exists())
        assertFalse(File(folder.root, "media").exists())
    }

    @Test
    fun theSimsCountryGivesTheDiallingPlan() {
        assertEquals(DiallingPlan.NorthAmerica, diallingPlanFor("us"))
        assertEquals("44", diallingPlanFor("gb")?.countryCode)
        assertNull(diallingPlanFor("zz"))
        assertNull(diallingPlanFor(null))
    }
}
