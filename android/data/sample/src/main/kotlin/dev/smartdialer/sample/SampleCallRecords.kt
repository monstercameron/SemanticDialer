/*
 * AppState's call records seen as model types, and model changes written back into them. A record
 * keeps display text and positions where the model has times and ids, so what it cannot hold is
 * kept here, in memory.
 */
package dev.smartdialer.sample

import androidx.compose.runtime.mutableStateMapOf
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallNotes
import dev.smartdialer.model.ConsentRecord
import dev.smartdialer.model.LineId
import dev.smartdialer.model.NextStep
import dev.smartdialer.model.NoteId
import dev.smartdialer.model.NoticeOccasion
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.SAMPLE_ID_PREFIX
import dev.smartdialer.model.SavedCall
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.StepId
import dev.smartdialer.model.TimedNote
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.ui.data.CallRecord
import java.time.Duration
import java.time.format.DateTimeFormatter
import java.util.IdentityHashMap
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import dev.smartdialer.ui.data.NextStep as UiNextStep
import dev.smartdialer.ui.data.TimedNote as UiTimedNote
import dev.smartdialer.ui.data.TranscriptLine as UiTranscriptLine

/**
 * What belongs to one object in AppState, found by identity. Those objects never change, so a tag
 * stays true; an edit made by a screen makes a new object, which gets a new tag.
 */
private class Tags<K : Any, V : Any> {
    private val tags = IdentityHashMap<K, V>()

    @Synchronized
    fun of(item: K, make: () -> V): V = tags.getOrPut(item, make)

    @Synchronized
    fun set(item: K, tag: V) {
        tags[item] = tag
    }
}

private data class LineTag(val id: LineId, val at: Duration, val speaker: Speaker)

private data class TimedTag(val id: NoteId, val at: Duration)

/** The parts of a record that make up its [SavedCall]. */
private data class RecordCall(
    val name: String,
    val number: String,
    val whenText: String,
    val seconds: Int,
    val place: String?,
)

private fun CallRecord.callParts() = RecordCall(name, number, whenText, seconds, placeId)

private val consentText = Regex("""^(.*) at (\d+):(\d{2})$""")
private val whenFormat = DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.US)

/** The consent sentence AppState keeps, read back as a record of what happened. */
internal fun consentFrom(text: String): ConsentRecord? {
    val (outcome, minutes, seconds) = consentText.find(text)?.destructured ?: return null
    val at = Duration.ofMinutes(minutes.toLong()).plusSeconds(seconds.toLong())
    fun notice(occasion: NoticeOccasion) = ConsentRecord.NoticeGiven(at, occasion)
    return when {
        outcome.startsWith("Recorded with no notice") -> ConsentRecord.NoNotice(at)
        outcome.startsWith("Notice given before taking") -> notice(NoticeOccasion.TakingMessage)
        outcome.startsWith("Notice given while screening") -> notice(NoticeOccasion.Screening)
        outcome.startsWith("Notice given") -> notice(NoticeOccasion.Recording)
        else -> null
    }
}

internal class SampleCallRecords(private val context: SampleContext) {
    private val days = SampleDays(context.time)
    private val lineTags = Tags<UiTranscriptLine, LineTag>()
    private val stepTags = Tags<UiNextStep, StepId>()
    private val timedTags = Tags<UiTimedNote, TimedTag>()
    private val made = AtomicInteger()
    private val savedCalls = Overlay<String, RecordCall, SavedCall>()

    /** Highlights of lines that a record's transcript does not have. */
    private val otherHighlights = mutableStateMapOf<String, Set<LineId>>()

    val all: List<CallRecord> get() = context.app.calls.calls

    /** The record with this key. Unlike `CallStore.byId`, never another one in its place. */
    fun find(key: String): CallRecord? = all.firstOrNull { it.id == key }

    fun savedCall(record: CallRecord): SavedCall = savedCalls.find(record.id, record.callParts()) ?: SavedCall(
        party = Party.Known(PhoneNumber(record.number), context.personId(record.name)),
        startedAt = days.parse(record.whenText),
        duration = Duration.ofSeconds(record.seconds.toLong()),
        name = record.name.takeIf { it != record.number },
        place = record.placeId?.let(context::placeTag),
    )

    private fun lineTag(record: CallRecord, index: Int): LineTag {
        val line = record.lines[index]
        return lineTags.of(line) {
            LineTag(
                LineId("${SAMPLE_ID_PREFIX}line-${record.id}-$index"),
                Duration.ofSeconds(line.atSeconds.toLong()),
                if (line.fromMe) Speaker.Me else Speaker.Them,
            )
        }
    }

    fun lines(record: CallRecord): List<TranscriptLine> = record.lines.indices.map {
        val tag = lineTag(record, it)
        TranscriptLine(tag.id, tag.at, tag.speaker, record.lines[it].text, record.fixes[it])
    }

    private fun stepId(record: CallRecord, step: UiNextStep): StepId =
        stepTags.of(step) { StepId("${SAMPLE_ID_PREFIX}step-${record.id}-${made.incrementAndGet()}") }

    private fun timedTag(record: CallRecord, note: UiTimedNote): TimedTag = timedTags.of(note) {
        TimedTag(
            NoteId("${SAMPLE_ID_PREFIX}note-${record.id}-${made.incrementAndGet()}"),
            Duration.ofSeconds(note.atSeconds.toLong()),
        )
    }

    private fun highlights(record: CallRecord): Set<LineId> =
        record.highlights.filter { it in record.lines.indices }.map { lineTag(record, it).id }.toSet() +
            otherHighlights[record.id].orEmpty()

    private fun setHighlights(record: CallRecord, wanted: Set<LineId>) {
        val ids = record.lines.indices.map { lineTag(record, it).id }
        val indices = ids.indices.filter { ids[it] in wanted }
        if (record.highlights.toList() != indices) {
            record.highlights.clear()
            record.highlights.addAll(indices)
        }
        val others = wanted - ids.toSet()
        if (others.isEmpty()) otherHighlights.remove(record.id) else otherHighlights[record.id] = others
    }

    fun notes(record: CallRecord) = CallNotes(
        id = CallId(context.calls.id(record.id)),
        call = savedCall(record),
        summary = record.summary.toList(),
        originalSummary = record.originalSummary.toList(),
        nextSteps = record.steps.map { NextStep(stepId(record, it), it.text, it.done) },
        note = record.note,
        timedNotes = record.timedNotes.map {
            val tag = timedTag(record, it)
            TimedNote(tag.id, tag.at, it.text)
        },
        highlights = highlights(record),
        tags = record.tags.toList(),
        consent = listOfNotNull(consentFrom(record.consent)),
    )

    /** Puts a new record in the old one's place, for the parts a record cannot change. */
    private fun replace(
        old: CallRecord,
        call: RecordCall = old.callParts(),
        lines: List<UiTranscriptLine> = old.lines,
        originalSummary: List<String> = old.originalSummary,
    ): CallRecord {
        val next = CallRecord(
            id = old.id,
            name = call.name,
            whenText = call.whenText,
            seconds = call.seconds,
            summary = old.summary.toList(),
            steps = emptyList(),
            lines = lines,
            placeId = call.place,
            consent = old.consent,
            tags = old.tags.toList(),
            number = call.number,
            originalSummary = originalSummary,
        )
        next.steps.addAll(old.steps)
        next.note = old.note
        next.timedNotes.addAll(old.timedNotes)
        next.highlights.addAll(old.highlights)
        next.fixes.putAll(old.fixes)
        context.app.calls.restore(next)
        return next
    }

    private fun partsOf(record: CallRecord, call: SavedCall): RecordCall {
        val known = call.party as? Party.Known
        return RecordCall(
            name = call.name ?: record.name,
            number = known?.number?.raw ?: record.number,
            whenText = if (call.startedAt == savedCall(record).startedAt) {
                record.whenText
            } else {
                whenFormat.format(call.startedAt.atZone(context.time.zone()))
            },
            seconds = call.duration.seconds.toInt(),
            place = call.place?.let { context.placeKey(it.place) },
        )
    }

    /** Writes [next] into the record. The consent record is not changed from here. */
    fun write(record: CallRecord, next: CallNotes) {
        val old = notes(record)
        var target = record
        if (next.call != old.call || next.originalSummary != old.originalSummary) {
            val parts = if (next.call != old.call) partsOf(record, next.call) else record.callParts()
            target = replace(record, call = parts, originalSummary = next.originalSummary)
            if (next.call != old.call) savedCalls.remember(record.id, parts, next.call)
        }
        if (target.summary.toList() != next.summary) {
            target.summary.clear()
            target.summary.addAll(next.summary)
        }
        val steps = target.steps.associateBy { stepId(target, it) }
        target.steps.becomes(
            next.nextSteps.map { step ->
                steps[step.id]?.takeIf { it.text == step.text && it.done == step.done }
                    ?: UiNextStep(step.text, step.done).also { stepTags.set(it, step.id) }
            },
        )
        target.note = next.note
        val timed = target.timedNotes.associateBy { timedTag(target, it).id }
        target.timedNotes.becomes(
            next.timedNotes.map { note ->
                timed[note.id]?.takeIf { timedTag(target, it).at == note.at && it.text == note.text }
                    ?: UiTimedNote(note.at.seconds.toInt(), note.text)
                        .also { timedTags.set(it, TimedTag(note.id, note.at)) }
            },
        )
        if (target.tags.toList() != next.tags) {
            target.tags.clear()
            target.tags.addAll(next.tags)
        }
        setHighlights(target, next.highlights)
    }

    /** Puts [next] in place of the record's transcript. */
    fun writeLines(record: CallRecord, next: List<TranscriptLine>) {
        val marked = highlights(record)
        val old = lines(record).withIndex().associate { (index, line) -> line.id to (record.lines[index] to line) }
        val lines = next.map { line ->
            old[line.id]?.takeIf { it.second.copy(correction = line.correction) == line }?.first
                ?: UiTranscriptLine(line.at.seconds.toInt(), line.speaker != Speaker.Them, line.text)
                    .also { lineTags.set(it, LineTag(line.id, line.at, line.speaker)) }
        }
        val same = lines.size == record.lines.size && lines.indices.all { lines[it] === record.lines[it] }
        val target = if (same) record else replace(record, lines = lines)
        // Corrections are kept by position, so all of them are placed again.
        val corrections = next.withIndex()
            .mapNotNull { (index, line) -> line.correction?.let { index to it } }
            .toMap()
        if (target.fixes.toMap() != corrections) {
            target.fixes.clear()
            target.fixes.putAll(corrections)
        }
        setHighlights(target, marked)
    }

    /** Empties everything written about the call. Its transcript and consent stay. */
    fun clearNotes(record: CallRecord) {
        otherHighlights.remove(record.id)
        val target = replace(record, originalSummary = emptyList())
        target.summary.clear()
        target.steps.clear()
        target.note = ""
        target.timedNotes.clear()
        target.highlights.clear()
        target.tags.clear()
    }
}
