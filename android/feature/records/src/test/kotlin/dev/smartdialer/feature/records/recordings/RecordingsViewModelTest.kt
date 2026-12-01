package dev.smartdialer.feature.records.recordings

import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.data.CallNotesRepository
import dev.smartdialer.domain.data.RecordingRepository
import dev.smartdialer.domain.data.SearchField
import dev.smartdialer.feature.records.MainDispatcherRule
import dev.smartdialer.feature.records.addCall
import dev.smartdialer.feature.records.common.valueOrNull
import dev.smartdialer.feature.records.line
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.PlaceTag
import dev.smartdialer.testing.data.FakeRepositories
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RecordingsViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val data = FakeRepositories()
    private val tagging = MutableStateFlow(true)

    private fun TestScope.model(
        calls: RecordedCalls = RecordedCalls(data.recordings, data.notes, data.callLog),
    ): RecordingsViewModel {
        val model = RecordingsViewModel(calls, tagging, flowOf(CapabilityState.Available))
        backgroundScope.launch { model.state.collect {} }
        runCurrent()
        return model
    }

    private fun TestScope.search(model: RecordingsViewModel, text: String) {
        model.search(text)
        advanceTimeBy(SEARCH_PAUSE_MILLIS + 1)
        runCurrent()
    }

    private val RecordingsViewModel.rows: List<RecordingRow> get() = state.value.load.valueOrNull.orEmpty()

    private val RecordingsViewModel.ids: List<String> get() = rows.map { it.call.value }

    @Test
    fun listsRecordedCallsNewestFirst() = runTest(main.dispatcher) {
        data.addCall("older", daysAgo = 2) { it.copy(summary = listOf("", "Lunch moved")) }
        data.addCall("newer")
        data.addCall("typed-only", recorded = false) { it.copy(note = "Not recorded") }

        val model = model()

        assertEquals(listOf("newer", "older"), model.ids)
        assertEquals("Lunch moved", model.rows[1].line)
    }

    @Test
    fun searchLooksThroughNotesAndTranscripts() = runTest(main.dispatcher) {
        data.addCall("spoken", lines = listOf(line("spoken", 3, "The parcel is behind the planter")))
        data.addCall("typed", recorded = false, daysAgo = 1) { it.copy(note = "Planter needs water") }
        data.addCall("other", daysAgo = 2)
        val model = model()

        search(model, "planter")

        assertEquals(listOf("spoken", "typed"), model.ids)
        assertEquals("The parcel is behind the planter", model.rows[0].line)
        assertEquals(true, model.rows[0].matched)
        assertEquals("planter", model.state.value.query)
    }

    @Test
    fun nothingIsReadForTextThatIsStillBeingTyped() = runTest(main.dispatcher) {
        var lists = 0
        val searched = mutableListOf<String>()
        val recordings = object : RecordingRepository by data.recordings {
            override fun recordings(limit: Int) = data.recordings.recordings(limit).also { lists++ }
        }
        val notes = object : CallNotesRepository by data.notes {
            override suspend fun search(text: String, limit: Int, fields: List<SearchField>) =
                data.notes.search(text, limit, fields).also { searched.add(text) }
        }
        val model = model(RecordedCalls(recordings, notes, data.callLog))
        lists = 0

        listOf("p", "pa", "par").forEach {
            model.search(it)
            advanceTimeBy(SEARCH_PAUSE_MILLIS / 2)
            runCurrent()
        }
        assertEquals(0, lists)
        advanceTimeBy(SEARCH_PAUSE_MILLIS)
        runCurrent()

        assertEquals(1, lists)
        assertEquals(listOf("par"), searched)
    }

    @Test
    fun searchFindsAnUnnamedCallByItsNumber() = runTest(main.dispatcher) {
        data.addCall("unnamed", name = null)
        val model = model()

        search(model, "50101")

        assertEquals(listOf("unnamed"), model.ids)
    }

    @Test
    fun placesAndTagsAreLeftOutWhenTaggingIsOff() = runTest(main.dispatcher) {
        data.addCall("one") {
            it.copy(
                call = it.call.copy(place = PlaceTag(PlaceId("office"), "Office")),
                tags = listOf("Budget"),
            )
        }
        val model = model()
        assertEquals("Office", model.rows.single().place)
        search(model, "budget")
        assertEquals(listOf("one"), model.ids)

        tagging.value = false
        advanceTimeBy(SEARCH_PAUSE_MILLIS + 1)
        runCurrent()
        assertEquals(emptyList<String>(), model.ids)

        search(model, "")
        assertNull(model.rows.single().place)
    }

    @Test
    fun aNewCallAppearsInTheResultsOfASearch() = runTest(main.dispatcher) {
        val model = model()
        search(model, "Ada")
        assertEquals(emptyList<String>(), model.ids)

        data.addCall("one")
        advanceTimeBy(SEARCH_PAUSE_MILLIS + 1)
        runCurrent()

        assertEquals(listOf("one"), model.ids)
    }

    @Test
    fun aLongTextIsCutBeforeItsMatch() {
        val text = "a".repeat(60) + " needle and more"

        val cut = snippet(text, "needle")

        assertEquals(true, cut.cut)
        assertEquals("a".repeat(29) + " needle and more", cut.text)
        assertEquals(Snippet("a needle", cut = false), snippet("a\nneedle", "needle"))
    }

    @Test
    fun theCutNeverSplitsACharacter() {
        val text = "😀".repeat(40) + "xneedle"

        assertEquals(false, snippet(text, "needle").text.first().isLowSurrogate())
    }
}
