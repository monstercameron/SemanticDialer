package dev.smartdialer.sample

import androidx.compose.runtime.mutableStateMapOf
import dev.smartdialer.domain.data.CallNotesRepository
import dev.smartdialer.domain.data.NotesEdit
import dev.smartdialer.domain.data.NotesFilter
import dev.smartdialer.domain.data.RecordingRepository
import dev.smartdialer.domain.data.SearchField
import dev.smartdialer.domain.data.SearchHit
import dev.smartdialer.domain.data.TranscriptProof
import dev.smartdialer.domain.data.TranscriptRepository
import dev.smartdialer.domain.data.applyTo
import dev.smartdialer.domain.data.linkSpans
import dev.smartdialer.domain.data.personId
import dev.smartdialer.domain.data.requireFor
import dev.smartdialer.domain.data.searchCall
import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallNotes
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.LineId
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Recording
import dev.smartdialer.model.RecordingId
import dev.smartdialer.model.SAMPLE_ID_PREFIX
import dev.smartdialer.model.SavedCall
import dev.smartdialer.model.TranscriptLine
import kotlinx.coroutines.flow.Flow
import java.time.Duration

/** Starts the call key of notes that AppState keeps by name, for calls without a record. */
private const val LOOSE = "loose-"

/** The transcripts of AppState's call records; those of other calls are kept in memory. */
internal class SampleTranscripts(
    private val context: SampleContext,
    private val records: SampleCallRecords,
    private val recordings: SampleRecordings,
    private val highlights: (CallId) -> Set<LineId>,
) : TranscriptRepository {
    private val others = mutableStateMapOf<CallId, List<TranscriptLine>>()

    private fun record(id: CallId) = records.find(context.calls.key(id.value))

    fun now(id: CallId): List<TranscriptLine> = record(id)?.let(records::lines) ?: others[id].orEmpty()

    /** Call it inside a write. */
    private fun save(id: CallId, lines: List<TranscriptLine>) {
        val record = record(id)
        when {
            record != null -> records.writeLines(record, lines)
            lines.isEmpty() -> others.remove(id)
            else -> others[id] = lines
        }
    }

    override fun lines(id: CallId): Flow<List<TranscriptLine>> = context.watch { now(id) }

    override suspend fun append(id: CallId, line: TranscriptLine, proof: TranscriptProof) = context.write {
        proof.requireFor(id, recordings::callOf)
        val lines = now(id)
        val old = lines.indexOfFirst { it.id == line.id }
        val next = if (old < 0) {
            lines + line
        } else {
            lines.toMutableList().also { it[old] = line.copy(correction = lines[old].correction) }
        }
        save(id, next.sortedBy { it.at })
    }

    override suspend fun replace(id: CallId, lines: List<TranscriptLine>, proof: TranscriptProof) = context.write {
        proof.requireFor(id, recordings::callOf)
        save(id, lines.sortedBy { it.at })
    }

    override suspend fun removeSuperseded(
        id: CallId,
        candidates: List<TranscriptLine>,
        proof: TranscriptProof.StoredRecording,
    ) = context.write {
        proof.requireFor(id, recordings::callOf)
        val obsolete = candidates.toSet()
        val marked = highlights(id)
        save(id, now(id).filterNot { it in obsolete && it.correction == null && it.id !in marked })
    }

    override suspend fun correct(id: CallId, line: LineId, text: String?): Boolean = context.write {
        val lines = now(id)
        val found = lines.any { it.id == line }
        if (found) {
            val next = lines.map { old ->
                if (old.id == line) old.copy(correction = text.takeIf { it != old.text }) else old
            }
            save(id, next)
        }
        found
    }

    override suspend fun restore(id: CallId) = context.write { save(id, now(id).map { it.copy(correction = null) }) }

    override suspend fun delete(id: CallId) = context.write { save(id, emptyList()) }
}

/**
 * Notes from AppState's call records and from the notes it keeps by name. Notes started for any
 * other call are kept in memory. A record cannot be removed, so deleting its notes empties and
 * hides them.
 */
internal class SampleNotes(
    private val context: SampleContext,
    private val records: SampleCallRecords,
    private val transcripts: SampleTranscripts,
    private val contacts: SampleContacts,
) : CallNotesRepository {
    private val loose get() = context.app.calls.looseNotes
    private val others = mutableStateMapOf<CallId, CallNotes>()
    private val hidden = mutableStateMapOf<String, Boolean>()

    /** What was added to notes kept by name, which hold only the user's own note. */
    private val looseExtras = mutableStateMapOf<String, CallNotes>()
    private val started = context.time.now()

    private fun looseName(id: CallId): String? {
        val key = context.calls.key(id.value)
        return if (key.startsWith(LOOSE)) key.removePrefix(LOOSE).takeIf { it in loose } else null
    }

    private fun looseNotes(name: String): CallNotes {
        val id = CallId(context.calls.id(LOOSE + name))
        val extra = looseExtras[name] ?: CallNotes(id, looseCall(name))
        return extra.copy(id = id, note = loose[name].orEmpty())
    }

    /** AppState does not say when such a note was written, so it is dated when the app started. */
    private fun looseCall(name: String): SavedCall {
        val person = context.personId(name)
        val number = contacts.numberOf(person) ?: PhoneNumber(name).takeIf { name.any(Char::isDigit) }
        val party = number?.let { Party.Known(it, person) } ?: Party.Hidden
        return SavedCall(party, started, Duration.ZERO, name.takeIf { it != number?.raw })
    }

    internal fun current(id: CallId): CallNotes? {
        others[id]?.let { return it }
        val key = context.calls.key(id.value)
        val record = records.find(key)
        if (record != null) return if (key in hidden) null else records.notes(record)
        return looseName(id)?.let(::looseNotes)
    }

    private fun all(): List<CallNotes> {
        val recorded = records.all.filter { it.id !in hidden }.map(records::notes)
        return (others.values + recorded + loose.keys.map(::looseNotes)).sortedByDescending { it.call.startedAt }
    }

    override fun notes(id: CallId): Flow<CallNotes?> = context.watch { current(id) }

    override fun list(filter: NotesFilter, limit: Int): Flow<List<CallNotes>> = context.watch {
        all()
            .filter { filter.person == null || it.call.party.personId == filter.person }
            .filter { notes -> filter.since?.let { notes.call.startedAt >= it } != false }
            .take(limit)
    }

    override fun savedFor(calls: List<CallEntry>): Flow<Map<CallId, SavedCall>> = context.watch {
        val ids = calls.map { it.id }.toSet()
        val spans = linkSpans(calls)
        all()
            .filter { notes -> notes.id in ids || spans.any { notes.call.startedAt in it } }
            .associate { it.id to it.call }
    }

    override suspend fun create(id: CallId, call: SavedCall) = context.write {
        if (current(id) == null) {
            val key = context.calls.key(id.value)
            val record = records.find(key)
            if (record == null) {
                others[id] = CallNotes(id, call)
            } else {
                hidden.remove(key)
                records.write(record, CallNotes(id, call))
            }
        }
    }

    override suspend fun apply(id: CallId, edit: NotesEdit): Boolean = context.write {
        val old = current(id)
        val next = old?.let { edit.applyTo(it) }
        if (old != null && next != null) save(id, old, next)
        next != null
    }

    private fun save(id: CallId, old: CallNotes, next: CallNotes) {
        val record = records.find(context.calls.key(id.value))
        val name = looseName(id)
        when {
            id in others -> others[id] = next

            record != null -> records.write(record, next)

            name != null -> {
                if (next.note != old.note) loose[name] = next.note
                looseExtras[name] = next
            }
        }
    }

    override suspend fun delete(id: CallId) = context.write {
        val key = context.calls.key(id.value)
        val record = records.find(key)
        val name = looseName(id)
        if (others.remove(id) == null) {
            if (record != null) {
                records.clearNotes(record)
                hidden[key] = true
            } else if (name != null) {
                loose.remove(name)
                looseExtras.remove(name)
            }
        }
    }

    override suspend fun search(text: String, limit: Int, fields: List<SearchField>): List<SearchHit> = context.read {
        all().asSequence()
            .mapNotNull { searchCall(it, transcripts.now(it.id), text, fields) }
            .take(limit)
            .toList()
    }
}

/**
 * One recording for each call record that says why recording was allowed. AppState has no other
 * list of recordings, so removing one is kept in memory.
 */
internal class SampleRecordings(private val context: SampleContext, private val records: SampleCallRecords) :
    RecordingRepository {
    private val added = mutableStateMapOf<RecordingId, Recording>()
    private val removed = mutableStateMapOf<RecordingId, Boolean>()

    /** Adds a recording, or replaces the one with the same id, as the recording package would. */
    fun put(recording: Recording) {
        added[recording.id] = recording
        removed.remove(recording.id)
    }

    private fun all(): List<Recording> {
        val recorded = records.all.mapNotNull { record ->
            val consent = record.consent ?: return@mapNotNull null
            val call = records.savedCall(record)
            Recording(
                id = RecordingId("${SAMPLE_ID_PREFIX}recording-${record.id}"),
                call = CallId(context.calls.id(record.id)),
                startedAt = call.startedAt,
                duration = call.duration,
                audio = FileRef("${SAMPLE_ID_PREFIX}audio-${record.id}"),
                consent = consent,
            )
        }
        return (recorded.filter { it.id !in added } + added.values).filter { it.id !in removed }
    }

    /** The call a recording belongs to, or null when there is no such recording. */
    fun callOf(id: RecordingId): CallId? = all().firstOrNull { it.id == id }?.call

    override fun recordings(limit: Int): Flow<List<Recording>> =
        context.watch { all().sortedByDescending { it.startedAt }.take(limit) }

    override fun forCall(call: CallId): Flow<List<Recording>> = forCalls(setOf(call))

    override fun forCalls(calls: Set<CallId>): Flow<List<Recording>> =
        context.watch { all().filter { it.call in calls }.sortedBy { it.startedAt } }

    override suspend fun delete(id: RecordingId) = context.write {
        added.remove(id)
        removed[id] = true
    }
}
