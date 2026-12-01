package dev.smartdialer.feature.settings.data

import dev.smartdialer.domain.speech.DeleteResult
import dev.smartdialer.domain.speech.ImportRejection
import dev.smartdialer.feature.settings.MainDispatcherRule
import dev.smartdialer.feature.settings.watch
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.ModelKind
import dev.smartdialer.model.NumberListKind
import dev.smartdialer.testing.data.FakeRuleRepository
import dev.smartdialer.testing.platform.TestTimeSource
import dev.smartdialer.testing.speech.InMemoryModelStore
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.time.Instant

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class DataViewModelsTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val file = FileRef("content://picked")
    private var inUse = emptySet<ModelKind>()
    private val store = InMemoryModelStore({ Instant.EPOCH }, stepMillis = 100, inUse = { inUse })

    private fun TestScope.models() = ModelsViewModel(store).also { watch(it.state) }

    private fun ModelsViewModel.row(kind: ModelKind = ModelKind.Voice) = state.value.rows!!.getValue(kind)

    @Test
    fun anImportShowsItsProgressAndThenTheModel() = runTest {
        val model = models()

        model.import(ModelKind.Voice, listOf(file))
        advanceTimeBy(201)
        runCurrent()
        assertEquals(0.5f, model.row().progress)
        advanceUntilIdle()

        assertNull(model.row().progress)
        assertNotNull(model.row().model)
        assertNull(model.row(ModelKind.Summary).model)
        assertEquals(ModelKind.Voice to ModelEvent.Imported, model.state.value.event)
    }

    @Test
    fun aRejectedImportSaysWhy() = runTest {
        store.rejection = ImportRejection.DamagedFile("a.onnx")
        val model = models()

        model.import(ModelKind.Voice, listOf(file))
        advanceUntilIdle()

        assertEquals(ModelProblem.Rejected(ImportRejection.DamagedFile("a.onnx")), model.row().problem)
        assertNull(model.row().model)
    }

    @Test
    fun aStoppedImportKeepsNothing() = runTest {
        val model = models()
        model.import(ModelKind.Voice, listOf(file))
        advanceTimeBy(150)

        model.cancel(ModelKind.Voice)
        advanceUntilIdle()

        assertNull(model.row().progress)
        assertNull(model.row().model)
        assertNull(model.row().problem)
    }

    @Test
    fun anImportStartedRightAfterStoppingOneShowsItsOwnProgress() = runTest {
        val model = models()
        model.import(ModelKind.Voice, listOf(file))
        advanceTimeBy(150)

        model.cancel(ModelKind.Voice)
        model.import(ModelKind.Voice, listOf(file))
        advanceTimeBy(201)
        runCurrent()

        assertEquals(0.5f, model.row().progress)
        advanceUntilIdle()
        assertNotNull(model.row().model)
    }

    @Test
    fun nothingPickedImportsNothing() = runTest {
        val model = models()

        model.import(ModelKind.Voice, emptyList())

        assertNull(model.row().progress)
    }

    @Test
    fun aModelInUseIsNotDeleted() = runTest {
        val model = models()
        model.import(ModelKind.Voice, listOf(file))
        advanceUntilIdle()
        inUse = setOf(ModelKind.Voice)

        model.delete(ModelKind.Voice)
        advanceUntilIdle()
        assertEquals(ModelProblem.NotDeleted(DeleteResult.InUse), model.row().problem)

        inUse = emptySet()
        model.delete(ModelKind.Voice)
        advanceUntilIdle()
        assertNull(model.row().model)
        assertNull(model.row().problem)
    }

    @Test
    fun withoutAStoreThereAreNoRows() = runTest {
        val model = ModelsViewModel(null)
        watch(model.state)

        assertNull(model.state.value.rows)
    }

    @Test
    fun aListIsImportedThroughTheRuleRepository() = runTest {
        val time = TestTimeSource(testScheduler)
        val rules = FakeRuleRepository { time.now().minus(Duration.ofDays(12)) }
        rules.addFile(file, entries = 40, rejected = 2)
        val model = NumberListsViewModel(rules, time)
        watch(model.state)

        model.import(NumberListKind.Spam, file) { "list.csv" }

        val imported = model.state.value.lists.getValue(NumberListKind.Spam)
        assertEquals("list.csv", imported.list.sourceName)
        assertEquals(40, imported.list.entries)
        assertEquals(12, imported.daysAgo)
        assertEquals(ListImportStatus.Imported, model.state.value.status[NumberListKind.Spam])
    }

    @Test
    fun aDoNotCallRegistryIsImportedBesideTheSpamList() = runTest {
        val time = TestTimeSource(testScheduler)
        val rules = FakeRuleRepository { time.now() }
        rules.addFile(file, entries = 3, rejected = 0)
        val model = NumberListsViewModel(rules, time)
        watch(model.state)

        model.import(NumberListKind.Spam, file) { "spam.csv" }
        model.import(NumberListKind.DoNotCall, file) { "registry.csv" }

        val lists = model.state.value.lists
        assertEquals("spam.csv", lists.getValue(NumberListKind.Spam).list.sourceName)
        assertEquals("registry.csv", lists.getValue(NumberListKind.DoNotCall).list.sourceName)
    }

    @Test
    fun anUnreadableListChangesNothing() = runTest {
        val model = NumberListsViewModel(FakeRuleRepository(), TestTimeSource(testScheduler))
        watch(model.state)

        model.import(NumberListKind.Spam, file) { "list.csv" }
        model.import(NumberListKind.CallerNames, file) { throw SecurityException() }
        assertEquals(ListImportStatus.Unreadable, model.state.value.status[NumberListKind.Spam])
        assertEquals(ListImportStatus.Unreadable, model.state.value.status[NumberListKind.CallerNames])
        assertEquals(emptyMap<NumberListKind, ImportedList>(), model.state.value.lists)

        model.simulate(NumberListKind.Spam)
        assertEquals(ListImportStatus.Simulated, model.state.value.status[NumberListKind.Spam])
    }
}
