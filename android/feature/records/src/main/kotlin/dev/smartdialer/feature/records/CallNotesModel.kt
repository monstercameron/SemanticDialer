package dev.smartdialer.feature.records

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import dev.smartdialer.ui.data.CallRecord
import dev.smartdialer.ui.data.PlaceStore
import dev.smartdialer.ui.data.Regions
import dev.smartdialer.ui.data.SampleData
import dev.smartdialer.ui.data.TimedNote
import dev.smartdialer.ui.data.clock

internal enum class CopyStatus { None, Copied, Blocked }

internal enum class NotesTab(val label: String) { Notes("Notes"), Transcript("Transcript") }

private val speeds = listOf(1f, 1.5f, 2f)

/** What the Call notes page is doing right now. Changes to the call itself live in [CallRecord]. */
@Stable
internal class CallNotesState {
    var position by mutableFloatStateOf(0f)
    var playing by mutableStateOf(false)
    var speed by mutableFloatStateOf(1f)
    var query by mutableStateOf("")
    var editing by mutableStateOf(false)
    var tab by mutableStateOf(NotesTab.Notes)
    /** The time a new note is being written for, or null when the form is closed. */
    var noteAt by mutableStateOf<Int?>(null)
    var noteDraft by mutableStateOf("")
    var stepDraft by mutableStateOf("")
    var tagDraft by mutableStateOf("")
    /** The next step last sent to the calendar. */
    var calendar by mutableStateOf("")
    var copyStatus by mutableStateOf(CopyStatus.None)
    /** A transcript line waiting to be scrolled to. */
    var jump by mutableStateOf<Int?>(null)

    val find: String get() = query.trim()

    val speedLabel: String get() = (if (speed == 1.5f) "1.5" else speed.toInt().toString()) + "×"

    fun nextSpeed() {
        speed = speeds[(speeds.indexOf(speed) + 1) % speeds.size]
    }

    fun togglePlay(durationSeconds: Int) {
        if (!playing && position >= durationSeconds) position = 0f
        playing = !playing
    }

    fun seek(seconds: Float, durationSeconds: Int) {
        position = seconds.coerceIn(0f, durationSeconds.toFloat())
        if (position >= durationSeconds) playing = false
    }

    fun playFrom(seconds: Int) {
        position = seconds.toFloat()
        playing = true
    }

    /** Plays a line, shows the full transcript again and scrolls to the line. */
    fun jumpTo(index: Int, call: CallRecord) {
        playFrom(call.lines[index].atSeconds)
        query = ""
        tab = NotesTab.Transcript
        jump = index
    }

    companion object {
        val Saver: Saver<CallNotesState, Any> = listSaver(
            save = {
                listOf(
                    it.position, it.speed, it.query, it.editing, it.tab.ordinal, it.noteAt ?: -1,
                    it.noteDraft, it.stepDraft, it.tagDraft, it.calendar, it.copyStatus.ordinal,
                )
            },
            restore = { saved ->
                CallNotesState().apply {
                    position = saved[0] as Float
                    speed = saved[1] as Float
                    query = saved[2] as String
                    editing = saved[3] as Boolean
                    tab = NotesTab.entries[saved[4] as Int]
                    noteAt = (saved[5] as Int).takeIf { at -> at >= 0 }
                    noteDraft = saved[6] as String
                    stepDraft = saved[7] as String
                    tagDraft = saved[8] as String
                    calendar = saved[9] as String
                    copyStatus = CopyStatus.entries[saved[10] as Int]
                }
            },
        )
    }
}

internal fun CallRecord.addTimedNote(atSeconds: Int, text: String) {
    val after = timedNotes.indexOfFirst { it.atSeconds > atSeconds }
    timedNotes.add(if (after < 0) timedNotes.size else after, TimedNote(atSeconds, text))
}

internal fun CallRecord.toggleHighlight(index: Int) {
    if (highlights.remove(index)) return
    val after = highlights.indexOfFirst { it > index }
    highlights.add(if (after < 0) highlights.size else after, index)
}

/** Keeps a correction only while it differs from what was first written down. */
internal fun CallRecord.correct(index: Int, text: String) {
    if (text == lines[index].text) fixes.remove(index) else fixes[index] = text
}

/** How many places outside the transcript contain [find]. */
internal fun CallRecord.matchesInNotes(find: String): Int =
    (summary + steps.map { it.text } + note + timedNotes.map { it.text })
        .count { it.contains(find, ignoreCase = true) }

/** The consent text split into what happened and the time in the call, when it names one. */
internal fun consentParts(consent: String): Pair<String, String?> {
    val match = Regex("""^(.*) at (\d+:\d{2})$""").find(consent) ?: return consent to null
    return match.groupValues[1] to match.groupValues[2]
}

/** Both sides' regions. The other side is only a guess from the number. */
internal fun regionLines(call: CallRecord, places: PlaceStore): Pair<String, String> {
    val you = Regions.name(places.byId(call.placeId)?.regionCode)
    val guess = Regions.guessFromNumber(SampleData.numberOf(call.name))
    val them = Regions.name(guess) + if (guess != null) " (guess from number)" else ""
    return "You: $you" to "Them: $them"
}

/** The notes and transcript as plain text for the clipboard. */
internal fun asText(call: CallRecord, places: PlaceStore): String {
    fun list(items: List<String>) = items.joinToString("\n") { "- $it" }
    val where = buildList {
        if (places.tagging) {
            places.byId(call.placeId)?.let { add("Place: ${it.name}") }
            if (call.tags.isNotEmpty()) add("Tags: ${call.tags.joinToString(", ")}")
        }
        if (call.consent.isNotBlank()) add("Consent: ${call.consent}")
    }
    val summary = call.summary.filter { it.isNotBlank() }
    return listOfNotNull(
        "# Call with ${call.name}",
        "${call.whenText}, ${clock(call.seconds)}",
        "## Summary\n${list(summary)}",
        "## Next steps\n" + call.steps.joinToString("\n") { "- [${if (it.done) "x" else " "}] ${it.text}" },
        call.note.takeIf { it.isNotBlank() }?.let { "## Notes\n$it" },
        call.timedNotes.takeIf { it.isNotEmpty() }
            ?.let { notes -> "## Timed notes\n" + list(notes.map { "${clock(it.atSeconds)} ${it.text}" }) },
        where.takeIf { it.isNotEmpty() }?.let { "## Where and consent\n${list(it)}" },
        "## Transcript\n" + call.lines.indices.joinToString("\n") {
            val line = call.lines[it]
            "${clock(line.atSeconds)} ${call.speaker(line.fromMe)}: ${call.lineText(it)}"
        },
    ).joinToString("\n\n")
}
