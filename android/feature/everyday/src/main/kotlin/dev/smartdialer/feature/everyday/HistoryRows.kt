// The rows of one person's history: calls, recordings and messages in one list, newest first.

package dev.smartdialer.feature.everyday

import androidx.compose.runtime.Immutable
import dev.smartdialer.domain.data.linkRecords
import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.CallNotes
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.Recording
import dev.smartdialer.model.VoiceMessage
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** A recording of a call, as a history row tells of it. */
@Immutable
internal data class RecordingNote(val call: CallId, val length: Duration, val summary: Boolean)

@Immutable
internal sealed interface HistoryRow {
    val key: String
    val at: Instant

    /** A run of calls from the history. */
    data class Calls(
        val id: CallId,
        val kind: CallKind,
        val count: Int,
        override val at: Instant,
        val recording: RecordingNote? = null,
        /** The call whose notes this row opens. */
        val notes: CallId? = null,
        /** The message left on these calls. */
        val message: VoiceMessage? = null,
        val place: String? = null,
    ) : HistoryRow {
        override val key get() = "call:${id.value}"
    }

    /** A recording of a call that the history no longer lists. */
    data class OnlyRecording(val recording: RecordingNote, override val at: Instant, val place: String? = null) :
        HistoryRow {
        override val key get() = "recording:${recording.call.value}"
    }

    /** A message the person left. */
    data class Message(val message: VoiceMessage) : HistoryRow {
        override val at get() = message.receivedAt
        override val key get() = "message:${message.id.value}"
    }
}

@Immutable
internal data class HistorySection(val day: DayGroup, val rows: List<HistoryRow>)

/** What is known about one person's calls. [places] names the places to tag rows with. */
internal data class PersonRecords(
    val calls: List<CallEntry> = emptyList(),
    val notes: List<CallNotes> = emptyList(),
    val recordings: List<Recording> = emptyList(),
    val messages: List<VoiceMessage> = emptyList(),
    val places: Map<PlaceId, String> = emptyMap(),
)

private val CallNotes.written: Boolean
    get() = note.isNotEmpty() || summary.isNotEmpty() || nextSteps.isNotEmpty() || timedNotes.isNotEmpty()

/** The rows, newest first; calls are joined into runs by the days of [zone]. */
internal fun historyRows(records: PersonRecords, zone: ZoneId): List<HistoryRow> {
    val recorded = records.recordings.groupBy { it.call }
    val notes = records.notes.associateBy { it.id }
    // What was saved while a call was live, under the id the history has for that call.
    val links = linkRecords(records.calls, records.notes.associate { it.id to it.call })
    val savedFor = links.entries.groupBy({ it.value }, { it.key })

    fun recordingOf(call: CallId): RecordingNote? = recorded[call]?.let { found ->
        val length = found.fold(Duration.ZERO) { sum, recording -> sum + recording.duration }
        RecordingNote(call, length, notes[call]?.summary?.isNotEmpty() == true)
    }

    /** The saved ids of one entry of the history: its own, and any linked to it. */
    fun idsOf(entry: CallId): List<CallId> = (listOf(entry) + savedFor[entry].orEmpty()).distinct()

    val messages = records.messages.map { message ->
        val entry = message.call?.let { links[it] }
        if (entry == null) message else message.copy(call = entry)
    }

    val rows = mutableListOf<HistoryRow>()
    callRuns(records.calls, zone).forEach { run ->
        val ids = run.calls.flatMap { idsOf(it.id) }
        val recording = ids.firstNotNullOfOrNull { recordingOf(it) }
        val written = ids.firstOrNull { notes[it]?.written == true }
        rows += HistoryRow.Calls(
            id = run.latest.id,
            kind = run.latest.kind,
            count = run.count,
            at = run.latest.startedAt,
            recording = recording,
            notes = recording?.call ?: written,
            message = run.calls.firstNotNullOfOrNull { messageFor(it, messages) },
            place = run.latest.place?.let { records.places[it.place] },
        )
    }
    val listed = records.calls.map { it.id }.toSet()
    records.notes.filter { it.id !in listed && it.id !in links }.forEach { kept ->
        val recording = recordingOf(kept.id) ?: return@forEach
        rows += HistoryRow.OnlyRecording(
            recording,
            kept.call.startedAt,
            kept.call.place?.let { records.places[it.place] },
        )
    }
    rows += records.messages.map { HistoryRow.Message(it) }
    // A stable sort, so a call stays before the message that arrived at the same moment.
    return rows.sortedByDescending { it.at }
}

/** The sections of the list, in the order Today, Yesterday, Older. */
internal fun historySections(rows: List<HistoryRow>, now: Instant, zone: ZoneId): List<HistorySection> = rows
    .groupBy { dayGroup(it.at, now, zone) }
    .toSortedMap()
    .map { (day, found) -> HistorySection(day, found) }
