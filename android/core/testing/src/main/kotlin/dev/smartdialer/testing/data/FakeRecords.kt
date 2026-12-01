package dev.smartdialer.testing.data

import dev.smartdialer.domain.data.CallFilter
import dev.smartdialer.domain.data.CallLogRepository
import dev.smartdialer.domain.data.CallNotesRepository
import dev.smartdialer.domain.data.MessageFilter
import dev.smartdialer.domain.data.MessageRepository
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
import dev.smartdialer.model.LineId
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PlaceTag
import dev.smartdialer.model.Recording
import dev.smartdialer.model.RecordingId
import dev.smartdialer.model.SavedCall
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.model.VoiceMessage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/** A call history kept in memory. [contacts] says who counts as a contact. */
class FakeCallLogRepository(private val contacts: FakeContactRepository) : CallLogRepository {
    private val entries = State(emptyMap<CallId, CallEntry>())

    /** Adds a call, or replaces the one with the same id. */
    fun put(entry: CallEntry) = entries.change { it + (entry.id to entry) }

    private fun newestFirst(all: Map<CallId, CallEntry>) = all.values.sortedByDescending { it.startedAt }

    private fun CallFilter.includes(entry: CallEntry): Boolean {
        val known = entry.party as? Party.Known
        return (kinds.isEmpty() || entry.kind in kinds) &&
            (!contactsOnly || contacts.isContact(known?.person, known?.number)) &&
            (place == null || entry.place?.place == place) &&
            (person == null || entry.party.personId == person)
    }

    // Contacts are watched too, because they decide what a contacts-only list holds.
    override fun calls(filter: CallFilter, limit: Int): Flow<List<CallEntry>> =
        combine(entries.state, contacts.contacts()) { all, _ ->
            newestFirst(all).filter { filter.includes(it) }.take(limit)
        }.distinctUntilChanged()

    override fun call(id: CallId): Flow<CallEntry?> = entries.watch { it[id] }

    override fun places(): Flow<List<PlaceTag>> =
        entries.watch { all -> newestFirst(all).mapNotNull { it.place }.distinctBy { it.place } }

    override suspend fun delete(ids: Set<CallId>) = entries.change { it - ids }

    override suspend fun deleteHistory(person: PersonId) =
        entries.change { all -> all.filterValues { it.party.personId != person } }

    override suspend fun markSeen(ids: Set<CallId>) = entries.change { all ->
        all.mapValues { (id, entry) -> if (id in ids) entry.copy(seen = true) else entry }
    }
}

/** Transcripts kept in memory. [recordings] says which stored recordings words can come from. */
class FakeTranscriptRepository(private val recordings: FakeRecordingRepository = FakeRecordingRepository()) :
    TranscriptRepository {
    private val transcripts = State(emptyMap<CallId, List<TranscriptLine>>())
    internal var highlights: (CallId) -> Set<LineId> = { emptySet() }

    internal fun now(id: CallId): List<TranscriptLine> = transcripts.value[id].orEmpty()

    override fun lines(id: CallId): Flow<List<TranscriptLine>> = transcripts.watch { it[id].orEmpty() }

    override suspend fun append(id: CallId, line: TranscriptLine, proof: TranscriptProof) {
        proof.requireFor(id, recordings::callOf)
        add(id, line)
    }

    private fun add(id: CallId, line: TranscriptLine) = transcripts.change { all ->
        val lines = all[id].orEmpty()
        val old = lines.indexOfFirst { it.id == line.id }
        val next = if (old < 0) {
            lines + line
        } else {
            lines.toMutableList().also { it[old] = line.copy(correction = lines[old].correction) }
        }
        all + (id to next.sortedBy { it.at })
    }

    override suspend fun replace(id: CallId, lines: List<TranscriptLine>, proof: TranscriptProof) {
        proof.requireFor(id, recordings::callOf)
        transcripts.change { it + (id to lines.sortedBy { line -> line.at }) }
    }

    override suspend fun removeSuperseded(
        id: CallId,
        candidates: List<TranscriptLine>,
        proof: TranscriptProof.StoredRecording,
    ) {
        proof.requireFor(id, recordings::callOf)
        val obsolete = candidates.toSet()
        transcripts.change { all ->
            val marked = highlights(id)
            val lines = all[id].orEmpty().filterNot { it in obsolete && it.correction == null && it.id !in marked }
            all + (id to lines)
        }
    }

    override suspend fun correct(id: CallId, line: LineId, text: String?): Boolean {
        var found = false
        transcripts.change { all ->
            val lines = all[id].orEmpty()
            found = lines.any { it.id == line }
            if (!found) return@change all
            all + (id to lines.map { if (it.id == line) it.corrected(text) else it })
        }
        return found
    }

    override suspend fun restore(id: CallId) = transcripts.change { all ->
        val lines = all[id] ?: return@change all
        all + (id to lines.map { it.copy(correction = null) })
    }

    override suspend fun delete(id: CallId) = transcripts.change { it - id }
}

private fun TranscriptLine.corrected(wording: String?) = copy(correction = wording.takeIf { it != text })

/** Call notes kept in memory. Search reads the lines in [transcripts]. */
class FakeCallNotesRepository(private val transcripts: FakeTranscriptRepository) : CallNotesRepository {
    private val saved = State(emptyMap<CallId, CallNotes>())

    init {
        transcripts.highlights = { saved.value[it]?.highlights.orEmpty() }
    }

    /** Adds whole notes, consent records included, or replaces those of the same call. */
    fun put(notes: CallNotes) = saved.change { it + (notes.id to notes) }

    private fun newestFirst(all: Map<CallId, CallNotes>) = all.values.sortedByDescending { it.call.startedAt }

    override fun notes(id: CallId): Flow<CallNotes?> = saved.watch { it[id] }

    override fun list(filter: NotesFilter, limit: Int): Flow<List<CallNotes>> = saved.watch { all ->
        newestFirst(all)
            .filter { filter.person == null || it.call.party.personId == filter.person }
            .filter { notes -> filter.since?.let { notes.call.startedAt >= it } != false }
            .take(limit)
    }

    override fun savedFor(calls: List<CallEntry>): Flow<Map<CallId, SavedCall>> = saved.watch { all ->
        val ids = calls.map { it.id }.toSet()
        val spans = linkSpans(calls)
        all.values
            .filter { notes -> notes.id in ids || spans.any { notes.call.startedAt in it } }
            .associate { it.id to it.call }
    }

    override suspend fun create(id: CallId, call: SavedCall) =
        saved.change { if (id in it) it else it + (id to CallNotes(id, call)) }

    override suspend fun apply(id: CallId, edit: NotesEdit): Boolean {
        var made = false
        saved.change { all ->
            val next = all[id]?.let { edit.applyTo(it) }
            made = next != null
            if (next == null) all else all + (id to next)
        }
        return made
    }

    override suspend fun delete(id: CallId) = saved.change { it - id }

    override suspend fun search(text: String, limit: Int, fields: List<SearchField>): List<SearchHit> =
        newestFirst(saved.value).asSequence()
            .mapNotNull { searchCall(it, transcripts.now(it.id), text, fields) }
            .take(limit)
            .toList()
}

/** Recording metadata kept in memory. */
class FakeRecordingRepository : RecordingRepository {
    private val saved = State(emptyMap<RecordingId, Recording>())

    /** Adds a recording, as the recording package would. */
    fun put(recording: Recording) = saved.change { it + (recording.id to recording) }

    internal fun callOf(id: RecordingId): CallId? = saved.value[id]?.call

    override fun recordings(limit: Int): Flow<List<Recording>> =
        saved.watch { all -> all.values.sortedByDescending { it.startedAt }.take(limit) }

    override fun forCall(call: CallId): Flow<List<Recording>> = forCalls(setOf(call))

    override fun forCalls(calls: Set<CallId>): Flow<List<Recording>> =
        saved.watch { all -> all.values.filter { it.call in calls }.sortedBy { it.startedAt } }

    override suspend fun delete(id: RecordingId) = saved.change { it - id }
}

/** Voice messages kept in memory. */
class FakeMessageRepository : MessageRepository {
    private val saved = State(emptyMap<MessageId, VoiceMessage>())

    /** Adds a message, as taking one would. */
    fun put(message: VoiceMessage) = saved.change { it + (message.id to message) }

    override fun messages(filter: MessageFilter, limit: Int): Flow<List<VoiceMessage>> = saved.watch { all ->
        all.values
            .filter { filter.origins.isEmpty() || it.origin in filter.origins }
            .filter { filter.person == null || it.party.personId == filter.person }
            .sortedByDescending { it.receivedAt }
            .take(limit)
    }

    override fun message(id: MessageId): Flow<VoiceMessage?> = saved.watch { it[id] }

    override suspend fun markRead(id: MessageId) = saved.change { all ->
        val message = all[id] ?: return@change all
        all + (id to message.copy(unread = false))
    }

    override suspend fun delete(id: MessageId) = saved.change { it - id }
}
