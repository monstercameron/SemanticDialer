package dev.smartdialer.feature.records.notes

import dev.smartdialer.domain.data.CallNotesRepository
import dev.smartdialer.domain.data.NotesEdit
import dev.smartdialer.feature.records.MainDispatcherRule
import dev.smartdialer.feature.records.addCall
import dev.smartdialer.feature.records.line
import dev.smartdialer.feature.records.seconds
import dev.smartdialer.model.CallId
import dev.smartdialer.model.LineId
import dev.smartdialer.model.NextStep
import dev.smartdialer.model.StepId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Every change a user can make to a call's notes and transcript. */
@OptIn(ExperimentalCoroutinesApi::class)
class NotesEditorTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val fixture = NotesModelFixture()
    private val data = fixture.data
    private val id = CallId("one")

    private suspend fun TestScope.model(notes: CallNotesRepository = data.notes): CallNotesViewModel {
        data.addCall("one", lines = listOf(line("one", 2, "Hello"), line("one", 9, "Goodbye"))) {
            it.copy(
                summary = listOf("First", "Second"),
                originalSummary = listOf("First", "Second"),
                nextSteps = listOf(NextStep(StepId("s1"), "Print")),
            )
        }
        return with(fixture) { model("one", notes = notes) }
    }

    @Test
    fun typedTextShowsAtOnceAndOnlyTheNewestWaitsToBeSaved() = runTest(main.dispatcher) {
        val written = mutableListOf<String>()
        val slow = object : CallNotesRepository by data.notes {
            override suspend fun apply(id: CallId, edit: NotesEdit): Boolean {
                delay(100)
                if (edit is NotesEdit.SetNote) written += edit.text
                return data.notes.apply(id, edit)
            }
        }
        val model = model(slow)

        model.editor.setNote(id, "H")
        // The first letter is being written while the others are typed.
        runCurrent()
        listOf("He", "Hel", "Hell", "Hello").forEach { model.editor.setNote(id, it) }
        assertEquals("Hello", model.editor.text(Field.Note(id), model.call.notes.note))
        advanceUntilIdle()

        assertEquals(listOf("H", "Hello"), written)
        assertEquals("Hello", model.call.notes.note)
        // Saved text is no longer held here, so a change made elsewhere shows.
        data.notes.apply(id, NotesEdit.SetNote("From elsewhere"))
        runCurrent()
        assertEquals("From elsewhere", model.editor.text(Field.Note(id), model.call.notes.note))
    }

    @Test
    fun summaryPointsCanBeEditedRemovedAndBroughtBack() = runTest(main.dispatcher) {
        val model = model()

        model.editor.setPoint(id, 1, "Second, changed")
        model.editor.removePoint(id, 0, "First")
        runCurrent()
        assertEquals(listOf("Second, changed"), model.call.notes.summary)
        assertTrue(model.call.edited)
        assertEquals(Removal.Point(id, "First"), model.editor.removed.value)

        model.editor.undo()
        runCurrent()

        assertEquals(listOf("Second, changed", "First"), model.call.notes.summary)
        assertNull(model.editor.removed.value)
    }

    @Test
    fun stepsCanBeAddedTickedRemovedAndBroughtBack() = runTest(main.dispatcher) {
        val model = model()

        model.editor.addStep(id, "  Call the desk ")
        model.editor.addStep(id, "   ")
        model.editor.setStepDone(id, StepId("s1"), true)
        runCurrent()
        assertEquals(listOf("Print", "Call the desk"), model.call.notes.nextSteps.map { it.text })
        assertTrue(model.call.notes.nextSteps.first().done)

        model.editor.removeStep(id, model.call.notes.nextSteps.first())
        runCurrent()
        assertEquals(1, model.call.notes.nextSteps.size)
        model.editor.undo()
        runCurrent()
        assertTrue(model.call.notes.nextSteps.last().done)
    }

    @Test
    fun timedNotesStayInOrderAndCanBeBroughtBack() = runTest(main.dispatcher) {
        val model = model()

        model.editor.addTimedNote(id, seconds(50), "Later")
        model.editor.addTimedNote(id, seconds(10), "Sooner")
        runCurrent()
        assertEquals(listOf("Sooner", "Later"), model.call.notes.timedNotes.map { it.text })

        model.editor.removeTimedNote(id, model.call.notes.timedNotes.first())
        runCurrent()
        assertEquals(listOf("Later"), model.call.notes.timedNotes.map { it.text })
        model.editor.undo()
        runCurrent()

        assertEquals(listOf("Sooner", "Later"), model.call.notes.timedNotes.map { it.text })
    }

    @Test
    fun linesCanBeHighlightedAndTagsKept() = runTest(main.dispatcher) {
        val model = model()

        model.editor.setHighlight(id, LineId("one-9"), true)
        model.editor.addTag(id, " Work ")
        model.editor.addTag(id, "Work")
        runCurrent()
        assertEquals(setOf(LineId("one-9")), model.call.notes.highlights)
        assertEquals(listOf("Work"), model.call.notes.tags)

        model.editor.removeTag(id, "Work")
        runCurrent()
        assertEquals(emptyList<String>(), model.call.notes.tags)
        model.editor.undo()
        runCurrent()
        assertEquals(listOf("Work"), model.call.notes.tags)
    }

    @Test
    fun correctionsAndTheSummaryCanBeRestored() = runTest(main.dispatcher) {
        val model = model()

        model.editor.correct(id, LineId("one-2"), "Hallo")
        model.editor.setPoint(id, 0, "Changed")
        runCurrent()
        assertEquals("Hallo", model.call.lines.first().shownText)
        assertEquals("Hello", model.call.lines.first().text)

        model.editor.restore(id)
        runCurrent()

        assertEquals("Hello", model.call.lines.first().shownText)
        assertEquals(listOf("First", "Second"), model.call.notes.summary)
        assertTrue(!model.call.edited)
    }

    @Test
    fun finishingRemovesWhatWasLeftBlank() = runTest(main.dispatcher) {
        val model = model()
        model.editor.addPoint(id)
        model.editor.setPoint(id, 0, " ")
        model.editor.setStepText(id, StepId("s1"), "")
        runCurrent()

        model.editor.finishEditing(model.call)
        runCurrent()

        assertEquals(listOf("Second"), model.call.notes.summary)
        assertEquals(emptyList<NextStep>(), model.call.notes.nextSteps)
    }
}
