package dev.smartdialer.feature.records.notes

import androidx.compose.runtime.mutableStateMapOf
import dev.smartdialer.domain.data.CallNotesRepository
import dev.smartdialer.domain.data.NotesEdit
import dev.smartdialer.domain.data.TranscriptRepository
import dev.smartdialer.domain.platform.IdSource
import dev.smartdialer.model.CallId
import dev.smartdialer.model.LineId
import dev.smartdialer.model.NextStep
import dev.smartdialer.model.NoteId
import dev.smartdialer.model.StepId
import dev.smartdialer.model.TimedNote
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Duration

/** A piece of text on the page that is typed into. */
internal sealed interface Field {
    data class Note(val call: CallId) : Field

    data class Point(val call: CallId, val index: Int) : Field

    data class Step(val call: CallId, val id: StepId) : Field

    data class Line(val call: CallId, val id: LineId) : Field
}

/** Something just removed, which can be put back. */
internal sealed interface Removal {
    val call: CallId

    data class Moment(override val call: CallId, val note: TimedNote) : Removal

    data class Tag(override val call: CallId, val tag: String) : Removal

    data class Step(override val call: CallId, val step: NextStep) : Removal

    data class Point(override val call: CallId, val text: String) : Removal
}

/** The text a field has in what is saved, or null when what it edits is not there. */
private fun NotesShown.Call.saved(field: Field): String? = when {
    field is Field.Note && field.call == id -> notes.note
    field is Field.Point && field.call == id -> notes.summary.getOrNull(field.index)
    field is Field.Step && field.call == id -> notes.nextSteps.firstOrNull { it.id == field.id }?.text
    field is Field.Line && field.call == id -> lines.firstOrNull { it.id == field.id }?.shownText
    else -> null
}

/**
 * The changes a user makes to notes and transcripts. Typed text shows at once, from [text], and is
 * saved behind it.
 */
internal class NotesEditor(
    scope: CoroutineScope,
    private val notes: CallNotesRepository,
    private val transcripts: TranscriptRepository,
    private val ids: IdSource,
    onFailure: () -> Unit,
) {
    // Compose state, so that a field shows each letter in the same frame it was typed.
    private val drafts = mutableStateMapOf<Field, String>()
    private var latest: NotesShown.Call? = null
    private val queue = EditQueue(scope, onFailure, ::settle)

    private val gone = MutableStateFlow<Removal?>(null)

    /** The last removal that can be undone. */
    val removed: StateFlow<Removal?> = gone.asStateFlow()

    /** What [field] shows, [saved] being what the page last read. */
    fun text(field: Field, saved: String): String = drafts[field] ?: saved

    /** Called with each reading, to drop typed text that is now saved. */
    fun read(shown: NotesShown.Call?) {
        latest = shown
        settle()
    }

    private fun settle() {
        val shown = latest ?: return
        drafts.keys.toList().forEach { field ->
            val saved = shown.saved(field)
            if (!queue.isPending(field) && (saved == null || saved == drafts[field])) drafts.remove(field)
        }
    }

    private fun apply(call: CallId, edit: NotesEdit, field: Field? = null) =
        queue.add(field) { notes.apply(call, edit) }

    private fun type(field: Field, text: String, run: suspend () -> Boolean) {
        drafts[field] = text
        queue.add(field, run)
    }

    fun setNote(call: CallId, text: String) =
        type(Field.Note(call), text) { notes.apply(call, NotesEdit.SetNote(text)) }

    fun setPoint(call: CallId, index: Int, text: String) =
        type(Field.Point(call, index), text) { notes.apply(call, NotesEdit.SetSummaryPoint(index, text)) }

    fun addPoint(call: CallId) = apply(call, NotesEdit.AddSummaryPoint())

    fun removePoint(call: CallId, index: Int, saved: String) {
        val text = text(Field.Point(call, index), saved)
        // The points after it move up, so what was typed for each no longer belongs to its place.
        forgetPoints()
        apply(call, NotesEdit.RemoveSummaryPoint(index))
        if (text.isNotBlank()) gone.value = Removal.Point(call, text)
    }

    private fun forgetPoints() = drafts.keys.filterIsInstance<Field.Point>().forEach { drafts.remove(it) }

    fun setStepText(call: CallId, id: StepId, text: String) =
        type(Field.Step(call, id), text) { notes.apply(call, NotesEdit.SetStepText(id, text)) }

    fun setStepDone(call: CallId, id: StepId, done: Boolean) = apply(call, NotesEdit.SetStepDone(id, done))

    /** Adds a step, unless [text] is blank. */
    fun addStep(call: CallId, text: String) {
        if (text.isBlank()) return
        apply(call, NotesEdit.AddStep(NextStep(StepId(ids.newId()), text.trim())))
    }

    fun removeStep(call: CallId, step: NextStep) {
        val shown = step.copy(text = text(Field.Step(call, step.id), step.text))
        apply(call, NotesEdit.RemoveStep(step.id))
        if (shown.text.isNotBlank()) gone.value = Removal.Step(call, shown)
    }

    /** Adds a note about the moment [at] this time in the call, unless [text] is blank. */
    fun addTimedNote(call: CallId, at: Duration, text: String) {
        if (text.isBlank()) return
        apply(call, NotesEdit.AddTimedNote(TimedNote(NoteId(ids.newId()), at, text.trim())))
    }

    fun removeTimedNote(call: CallId, note: TimedNote) {
        apply(call, NotesEdit.RemoveTimedNote(note.id))
        gone.value = Removal.Moment(call, note)
    }

    fun setHighlight(call: CallId, line: LineId, on: Boolean) = apply(call, NotesEdit.SetHighlight(line, on))

    fun addTag(call: CallId, tag: String) {
        if (tag.isNotBlank()) apply(call, NotesEdit.AddTag(tag))
    }

    fun removeTag(call: CallId, tag: String) {
        apply(call, NotesEdit.RemoveTag(tag))
        gone.value = Removal.Tag(call, tag)
    }

    /** Sets the user's wording of a line. The wording first written down removes the correction. */
    fun correct(call: CallId, line: LineId, text: String) =
        type(Field.Line(call, line), text) { transcripts.correct(call, line, text) }

    /** Brings back the summary and transcript as first made. */
    fun restore(call: CallId) {
        forgetPoints()
        drafts.keys.filterIsInstance<Field.Line>().forEach { drafts.remove(it) }
        queue.add { notes.apply(call, NotesEdit.RestoreSummary) }
        queue.add {
            transcripts.restore(call)
            true
        }
    }

    /** Leaves editing: summary points and next steps left blank are removed. */
    fun finishEditing(shown: NotesShown.Call) {
        val call = shown.id
        val blankPoints = shown.notes.summary.indices.filter { index ->
            text(Field.Point(call, index), shown.notes.summary[index]).isBlank()
        }
        if (blankPoints.isNotEmpty()) forgetPoints()
        // From the last, so that the ones before keep their places.
        blankPoints.reversed().forEach { apply(call, NotesEdit.RemoveSummaryPoint(it)) }
        shown.notes.nextSteps
            .filter { text(Field.Step(call, it.id), it.text).isBlank() }
            .forEach { apply(call, NotesEdit.RemoveStep(it.id)) }
    }

    /** Puts back what was last removed. A next step or summary point returns at the end. */
    fun undo() {
        val removal = gone.value ?: return
        gone.value = null
        apply(
            removal.call,
            when (removal) {
                is Removal.Moment -> NotesEdit.AddTimedNote(removal.note)
                is Removal.Tag -> NotesEdit.AddTag(removal.tag)
                is Removal.Step -> NotesEdit.AddStep(removal.step)
                is Removal.Point -> NotesEdit.AddSummaryPoint(removal.text)
            },
        )
    }

    /** Runs [action] once every change asked for so far has been written. */
    fun afterEdits(action: suspend () -> Unit) = queue.add {
        action()
        true
    }

    fun dismissUndo() {
        gone.value = null
    }
}
