package dev.smartdialer.domain.data

import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallNotes
import dev.smartdialer.model.LineId
import dev.smartdialer.model.NextStep
import dev.smartdialer.model.NoteId
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.SavedCall
import dev.smartdialer.model.StepId
import dev.smartdialer.model.TimedNote
import dev.smartdialer.model.TranscriptLine
import kotlinx.coroutines.flow.Flow
import java.time.Duration
import java.time.Instant

/** One small change to a call's notes. [applyTo] says exactly what each does. */
sealed interface NotesEdit {
    /** Replaces the saved copy of the call, such as its length once it has ended. */
    data class SetCall(val call: SavedCall) : NotesEdit

    /** Replaces the user's own note. */
    data class SetNote(val text: String) : NotesEdit

    /** Adds a summary point at the end; it may be empty while being typed. */
    data class AddSummaryPoint(val text: String = "") : NotesEdit

    /** Rewrites the summary point at [index]. */
    data class SetSummaryPoint(val index: Int, val text: String) : NotesEdit

    /** Removes the summary point at [index]. */
    data class RemoveSummaryPoint(val index: Int) : NotesEdit

    /**
     * Puts in a newly made summary; the summary also becomes the original. The made [nextSteps] are
     * added to the steps the notes have when this is applied, which is in the write itself, so that a
     * step edited, finished or removed while the summary was made stays as it is. One that is
     * there already, by id or by its words, is not added again.
     */
    data class SetGeneratedSummary(val points: List<String>, val nextSteps: List<NextStep> = emptyList()) : NotesEdit

    /** Brings back the summary as first made. Transcript corrections have their own restore. */
    data object RestoreSummary : NotesEdit

    /** Adds a next step at the end. Its id must be new. */
    data class AddStep(val step: NextStep) : NotesEdit

    /** Rewrites a next step. */
    data class SetStepText(val id: StepId, val text: String) : NotesEdit

    /** Ticks or unticks a next step. */
    data class SetStepDone(val id: StepId, val done: Boolean) : NotesEdit

    /** Removes a next step. */
    data class RemoveStep(val id: StepId) : NotesEdit

    /** Adds a note about a moment, kept in time order. Its id must be new. */
    data class AddTimedNote(val note: TimedNote) : NotesEdit

    /** Removes a note about a moment. */
    data class RemoveTimedNote(val id: NoteId) : NotesEdit

    /** Highlights a transcript line, or removes its highlight. */
    data class SetHighlight(val line: LineId, val on: Boolean) : NotesEdit

    /** Adds a tag, trimmed. A blank tag or one already there changes nothing. */
    data class AddTag(val tag: String) : NotesEdit

    /** Removes a tag. */
    data class RemoveTag(val tag: String) : NotesEdit
}

/**
 * The notes after this edit, or null when it cannot be made: what it changes is not there, or what
 * it adds has an id already in use.
 */
fun NotesEdit.applyTo(notes: CallNotes): CallNotes? = when (this) {
    is NotesEdit.SetCall -> notes.copy(call = call)

    is NotesEdit.SetNote -> notes.copy(note = text)

    is NotesEdit.AddSummaryPoint -> notes.copy(summary = notes.summary + text)

    is NotesEdit.SetSummaryPoint -> notes.takeIf { index in it.summary.indices }
        ?.copy(summary = notes.summary.mapIndexed { i, point -> if (i == index) text else point })

    is NotesEdit.RemoveSummaryPoint -> notes.takeIf { index in it.summary.indices }
        ?.copy(summary = notes.summary.filterIndexed { i, _ -> i != index })

    is NotesEdit.SetGeneratedSummary -> {
        val ids = notes.nextSteps.mapTo(HashSet()) { it.id }
        val words = notes.nextSteps.mapTo(HashSet()) { it.text.trim().lowercase() }
        val added = nextSteps.filter { it.id !in ids && words.add(it.text.trim().lowercase()) }
        notes.copy(summary = points, originalSummary = points, nextSteps = notes.nextSteps + added)
    }

    NotesEdit.RestoreSummary -> notes.copy(summary = notes.originalSummary)

    is NotesEdit.AddStep -> notes.takeIf { it.nextSteps.none { old -> old.id == step.id } }
        ?.copy(nextSteps = notes.nextSteps + step)

    is NotesEdit.SetStepText -> notes.changeStep(id) { it.copy(text = text) }

    is NotesEdit.SetStepDone -> notes.changeStep(id) { it.copy(done = done) }

    is NotesEdit.RemoveStep -> notes.takeIf { it.nextSteps.any { step -> step.id == id } }
        ?.copy(nextSteps = notes.nextSteps.filterNot { it.id == id })

    is NotesEdit.AddTimedNote -> notes.takeIf { it.timedNotes.none { old -> old.id == note.id } }
        // A stable sort, so notes for the same moment stay in the order they were written.
        ?.copy(timedNotes = (notes.timedNotes + note).sortedBy { it.at })

    is NotesEdit.RemoveTimedNote -> notes.takeIf { it.timedNotes.any { note -> note.id == id } }
        ?.copy(timedNotes = notes.timedNotes.filterNot { it.id == id })

    is NotesEdit.SetHighlight ->
        notes.copy(highlights = if (on) notes.highlights + line else notes.highlights - line)

    is NotesEdit.AddTag -> {
        val added = tag.trim()
        if (added.isEmpty() || added in notes.tags) notes else notes.copy(tags = notes.tags + added)
    }

    is NotesEdit.RemoveTag -> notes.copy(tags = notes.tags - tag)
}

private fun CallNotes.changeStep(id: StepId, change: (NextStep) -> NextStep): CallNotes? =
    takeIf { nextSteps.any { it.id == id } }
        ?.copy(nextSteps = nextSteps.map { if (it.id == id) change(it) else it })

/** Which calls' notes to list. Every part that is set must hold. */
data class NotesFilter(
    /** Notes of calls with this [person][personId]. */
    val person: PersonId? = null,
    /** Notes of calls that began at this moment or later. */
    val since: Instant? = null,
)

/** A part of a call's record that a search can look in. */
enum class SearchField { Name, Summary, NextStep, Note, TimedNote, Transcript, Tag, Place }

/** The first place the searched text appears in one call's record. */
data class SearchHit(
    val call: CallId,
    /** The saved copy of the call, to name and date the result. */
    val saved: SavedCall,
    val field: SearchField,
    /** The whole text that matched; the UI cuts it to size. */
    val text: String,
    /** The moment in the call, for a timed note or a transcript line. */
    val at: Duration? = null,
    /** The matching transcript line. */
    val line: LineId? = null,
)

/**
 * The first match of [text] in one call, ignoring case, trying [fields] in the order given, or
 * null. Spaces around [text] are ignored and blank text matches nothing. A transcript line is
 * searched in its shown wording.
 */
fun searchCall(
    notes: CallNotes,
    lines: List<TranscriptLine>,
    text: String,
    fields: List<SearchField> = SearchField.entries,
): SearchHit? {
    val wanted = text.trim()
    if (wanted.isEmpty()) return null

    fun hit(field: SearchField, found: String, at: Duration? = null, line: LineId? = null) =
        if (found.contains(wanted, ignoreCase = true)) {
            SearchHit(notes.id, notes.call, field, found, at, line)
        } else {
            null
        }

    fun first(field: SearchField, texts: List<String>) = texts.firstNotNullOfOrNull { hit(field, it) }

    return fields.firstNotNullOfOrNull { field ->
        when (field) {
            SearchField.Name -> first(field, listOfNotNull(notes.call.name))
            SearchField.Summary -> first(field, notes.summary)
            SearchField.NextStep -> first(field, notes.nextSteps.map { it.text })
            SearchField.Note -> hit(field, notes.note)
            SearchField.TimedNote -> notes.timedNotes.firstNotNullOfOrNull { hit(field, it.text, it.at) }
            SearchField.Transcript -> lines.firstNotNullOfOrNull { hit(field, it.shownText, it.at, it.id) }
            SearchField.Tag -> first(field, notes.tags)
            SearchField.Place -> first(field, listOfNotNull(notes.call.place?.name))
        }
    }
}

/** What is written about calls. */
interface CallNotesRepository {
    /** One call's notes, or null when it has none. */
    fun notes(id: CallId): Flow<CallNotes?>

    /** The matching calls' notes, the most recent call first. */
    fun list(filter: NotesFilter = NotesFilter(), limit: Int): Flow<List<CallNotes>>

    /**
     * The saved copy of the call of every record that [linkRecords] could match with one of
     * [calls]: those under one of their ids, and those dated within their [linkSpans]. Nothing
     * about other calls is read, so a list asks for what it shows and no more.
     */
    fun savedFor(calls: List<CallEntry>): Flow<Map<CallId, SavedCall>>

    /** Starts empty notes for a call. Notes that already exist are left as they are. */
    suspend fun create(id: CallId, call: SavedCall)

    /**
     * Makes one change, without losing a change made at the same time. Returns false, changing
     * nothing, when the call has no notes or the edit [cannot be made][applyTo].
     */
    suspend fun apply(id: CallId, edit: NotesEdit): Boolean

    /** Removes a call's notes. Its transcript and recordings are removed through their own repositories. */
    suspend fun delete(id: CallId)

    /**
     * Searches the notes and transcript of every call that has notes, as [searchCall] does: at most
     * one hit for each call, the most recent call first.
     */
    suspend fun search(text: String, limit: Int, fields: List<SearchField> = SearchField.entries): List<SearchHit>
}
