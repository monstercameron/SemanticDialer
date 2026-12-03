package dev.smartdialer.feature.records.notes

import androidx.annotation.StringRes
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import dev.smartdialer.feature.records.R
import dev.smartdialer.model.LineId
import dev.smartdialer.model.TranscriptLine
import java.time.Duration

internal enum class NotesTab(@param:StringRes val label: Int) {
    Notes(R.string.records_notes_tab_notes),
    Transcript(R.string.records_notes_tab_transcript),
}

/**
 * How the Call notes page is being used: what is searched, which tab shows, what is being written
 * before it is saved. What is saved lives with the call.
 */
@Stable
internal class CallNotesViewState {
    var query by mutableStateOf("")
    var searchOpen by mutableStateOf(false)
    var editing by mutableStateOf(false)
    var tab by mutableStateOf(NotesTab.Notes)

    /** The time in the call a new note is being written for, or null when the form is closed. */
    var noteAt by mutableStateOf<Duration?>(null)
    var noteDraft by mutableStateOf("")
    var stepDraft by mutableStateOf("")
    var tagDraft by mutableStateOf("")

    /** A transcript line waiting to be scrolled to. */
    var jump by mutableStateOf<LineId?>(null)

    val find: String get() = query.trim()

    /** Shows the full transcript again and asks for it to be scrolled to [line]. */
    fun showLine(line: LineId) {
        query = ""
        searchOpen = false
        tab = NotesTab.Transcript
        jump = line
    }

    companion object {
        val Saver: Saver<CallNotesViewState, Any> = listSaver(
            save = {
                listOf(
                    it.query,
                    it.editing,
                    it.tab.ordinal,
                    it.noteAt?.toMillis() ?: -1L,
                    it.noteDraft,
                    it.stepDraft,
                    it.tagDraft,
                    it.searchOpen,
                )
            },
            restore = { saved ->
                CallNotesViewState().apply {
                    query = saved[0] as String
                    editing = saved[1] as Boolean
                    tab = NotesTab.entries[saved[2] as Int]
                    noteAt = (saved[3] as Long).takeIf { millis -> millis >= 0 }?.let(Duration::ofMillis)
                    noteDraft = saved[4] as String
                    stepDraft = saved[5] as String
                    tagDraft = saved[6] as String
                    searchOpen = saved.getOrNull(7) as? Boolean ?: false
                }
            },
        )
    }
}

/** The lines containing [find], all of them when it is empty. [shown] is a line's wording. */
internal fun matchingLines(
    lines: List<TranscriptLine>,
    find: String,
    shown: (TranscriptLine) -> String = { it.shownText },
): List<LineId> = lines.mapNotNull { line ->
    line.id.takeIf { find.isEmpty() || shown(line).contains(find, ignoreCase = true) }
}

/** How many places outside the transcript contain [find]. */
internal fun matchesInNotes(shown: NotesShown.Call, find: String): Int = with(shown.notes) {
    (summary + nextSteps.map { it.text } + note + timedNotes.map { it.text })
        .count { it.contains(find, ignoreCase = true) }
}
