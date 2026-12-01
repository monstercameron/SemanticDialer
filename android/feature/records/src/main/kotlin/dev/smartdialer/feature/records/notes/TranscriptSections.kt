// A call's transcript divided by the recordings it was written down from. A call can have several,
// with gaps between them, and one can be deleted while its words stay.

package dev.smartdialer.feature.records.notes

import dev.smartdialer.model.LineId
import dev.smartdialer.model.Recording
import dev.smartdialer.model.RecordingId
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.model.endIn
import dev.smartdialer.model.holding
import dev.smartdialer.model.startIn
import java.time.Duration
import java.time.Instant

/** Lines of one stretch of a call: those of one recording, or those that no saved sound holds. */
internal data class TranscriptSection(
    /** Which recording, counted from 1 as the list of recordings does, or null for none. */
    val number: Int?,
    /** The time in the call at which the recording begins, or null without one. */
    val from: Duration?,
    /** The time at which it ends, or null without one or while it is being made. */
    val to: Duration?,
    /** The lines in time order; empty for a recording that has no words. */
    val lines: List<TranscriptLine>,
)

/**
 * [lines], in time order, cut where the recording they come from changes, with a section also for
 * each recording that has none. [recordings] are those of the call that began at [callStart],
 * oldest first. Every line and every recording is in the result, in the order of the call.
 */
internal fun transcriptSections(
    recordings: List<Recording>,
    lines: List<TranscriptLine>,
    callStart: Instant,
): List<TranscriptSection> {
    val runs = mutableListOf<Pair<RecordingId?, MutableList<TranscriptLine>>>()
    for (line in lines) {
        val holder = recordings.holding(line.at, callStart)?.id
        val last = runs.lastOrNull()
        if (last != null && last.first == holder) last.second += line else runs += holder to mutableListOf(line)
    }

    fun section(id: RecordingId?, held: List<TranscriptLine>): TranscriptSection {
        val at = recordings.indexOfFirst { it.id == id }
        val recording = recordings.getOrNull(at)
        return TranscriptSection(
            number = recording?.let { at + 1 },
            from = recording?.startIn(callStart),
            to = recording?.endIn(callStart),
            lines = held,
        )
    }
    val spoken = runs.map { (id, held) -> section(id, held) }
    val heard = runs.mapNotNull { it.first }.toSet()
    val silent = recordings.filter { it.id !in heard }.map { section(it.id, emptyList()) }
    return (spoken + silent).sortedBy { it.lines.firstOrNull()?.at ?: it.from }
}

/** One row of the transcript list. */
internal sealed interface TranscriptItem {
    /** Unique in the list. */
    val key: String

    data class Heading(val section: TranscriptSection, override val key: String) : TranscriptItem

    /** Under the heading of a recording that has no words. */
    data class Silent(override val key: String) : TranscriptItem

    /** A line, the [index]th of the [count] shown together. */
    data class Line(val line: TranscriptLine, val index: Int, val count: Int) : TranscriptItem {
        override val key: String get() = "line-" + line.id.value
    }
}

/**
 * The rows that show the lines of [shown] named in [visible]. A divided transcript has a heading
 * before each section; while [searching], a section without a match is left out. A call without any
 * words has no rows.
 */
internal fun transcriptRows(shown: NotesShown.Call, visible: List<LineId>, searching: Boolean): List<TranscriptItem> {
    if (shown.lines.isEmpty()) return emptyList()
    val wanted = visible.toHashSet()
    return shown.sections.flatMapIndexed { at, section ->
        val lines = section.lines.filter { it.id in wanted }
        if (lines.isEmpty() && (searching || !shown.divided)) return@flatMapIndexed emptyList()
        buildList {
            if (shown.divided) add(TranscriptItem.Heading(section, "recording-$at"))
            lines.forEachIndexed { index, line -> add(TranscriptItem.Line(line, index, lines.size)) }
            if (section.lines.isEmpty()) add(TranscriptItem.Silent("silent-$at"))
        }
    }
}
