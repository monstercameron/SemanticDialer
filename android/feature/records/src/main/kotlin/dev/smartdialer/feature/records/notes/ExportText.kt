package dev.smartdialer.feature.records.notes

import dev.smartdialer.model.ConsentRecord
import dev.smartdialer.model.Speaker
import java.time.Duration

/** The words and formats of the copied text, in the user's language. */
internal class ExportWords(
    /** "# Call with …" */
    val title: String,
    /** When the call was and how long it took, as one line. */
    val whenAndLength: String,
    val summary: String,
    val steps: String,
    val notes: String,
    val timed: String,
    val where: String,
    val transcript: String,
    val place: (String) -> String,
    val tags: (List<String>) -> String,
    val consent: (ConsentRecord) -> String,
    val timedNote: (at: Duration, text: String) -> String,
    val line: (at: Duration, speaker: Speaker, text: String) -> String,
)

/** The notes and transcript as plain text with Markdown headings, for copying and sharing. */
internal fun exportText(shown: NotesShown.Call, words: ExportWords): String {
    fun list(items: List<String>) = items.joinToString("\n") { "- $it" }
    fun section(heading: String, body: String) = if (body.isEmpty()) heading else "$heading\n$body"
    val notes = shown.notes
    val where = buildList {
        if (shown.tagging) {
            notes.call.place?.let { add(words.place(it.name)) }
            if (notes.tags.isNotEmpty()) add(words.tags(notes.tags))
        }
        notes.consent.forEach { add(words.consent(it)) }
    }
    val summary = notes.summary.filter { it.isNotBlank() }
    val steps = notes.nextSteps.joinToString("\n") { "- [${if (it.done) "x" else " "}] ${it.text}" }
    return listOfNotNull(
        words.title,
        words.whenAndLength,
        summary.takeIf { it.isNotEmpty() }?.let { section(words.summary, list(it)) },
        steps.takeIf { it.isNotEmpty() }?.let { section(words.steps, it) },
        notes.note.takeIf { it.isNotBlank() }?.let { section(words.notes, it) },
        notes.timedNotes.takeIf { it.isNotEmpty() }
            ?.let { timed -> section(words.timed, list(timed.map { words.timedNote(it.at, it.text) })) },
        where.takeIf { it.isNotEmpty() }?.let { section(words.where, list(it)) },
        shown.lines.takeIf { it.isNotEmpty() }?.let { lines ->
            section(words.transcript, lines.joinToString("\n") { words.line(it.at, it.speaker, it.shownText) })
        },
    ).joinToString("\n\n").withoutDirectionMarks()
}

/** The Unicode direction isolates, which the formatters put around text for the screen. */
private val directionMarks = 0x2066..0x2069

/** Copied text must not carry the screen's direction marks. */
internal fun String.withoutDirectionMarks(): String = filterNot { it.code in directionMarks }
