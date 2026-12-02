package dev.smartdialer.storage.db

import dev.smartdialer.domain.data.CallNotesRepository
import dev.smartdialer.domain.data.MessageFilter
import dev.smartdialer.domain.data.MessageRepository
import dev.smartdialer.domain.data.NoConsentException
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
import dev.smartdialer.domain.recording.RecordingGrant
import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallNotes
import dev.smartdialer.model.ConsentRecord
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.LineId
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.MessageOrigin
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.Recording
import dev.smartdialer.model.RecordingId
import dev.smartdialer.model.SavedCall
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.model.VoiceMessage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.time.Duration
import java.time.Instant

private val newestFirst = listOf(Order("time", descending = true), Order("id", descending = true))
private val oldestFirst = listOf(Order("time"), Order("id"))

/** The most spans of time one query asks about; SQLite limits how long a condition may be. */
internal const val SPANS_AT_ONCE = 100

private fun originCode(origin: MessageOrigin): Long = when (origin) {
    MessageOrigin.TakenHere -> 1
    MessageOrigin.Screened -> 2
    MessageOrigin.CarrierVoicemail -> 3
}

/** The tables of everything saved about calls, shared by their repositories. */
internal class RecordTables(private val core: Core) {
    private val cipher = core.cipher

    fun callKey(call: CallId): ByteArray = cipher.hash("call", call.value)

    fun personKey(person: PersonId): ByteArray = cipher.hash("person", person.value)

    private fun personKey(party: Party): ByteArray? = party.personId?.let(::personKey)

    fun fileKey(file: FileRef): ByteArray = cipher.hash("file", file.value)

    private fun belongsTo(row: Record, call: CallId) {
        require(row.blob("call_key").contentEquals(callKey(call))) { "The row belongs to another call." }
    }

    val consents: Table<SavedConsent> = Table(
        core,
        Tables.CONSENT,
        consentLayout,
        { cipher.hash("consent", it.id) },
        check = { saved, row -> belongsTo(row, saved.call) },
    )

    val notes = Table(core, Tables.NOTES, notesLayout, { callKey(it.id) })

    val lines: Table<SavedLine> = Table(
        core,
        Tables.LINE,
        lineLayout,
        { lineKey(it.call, it.line.id) },
        check = { saved, row -> belongsTo(row, saved.call) },
    )

    // A recording or message whose consent record cannot be read counts as unreadable itself.
    val recordings: Table<SavedRecording> = Table(
        core,
        Tables.RECORDING,
        recordingLayout,
        { cipher.hash("recording", it.id.value) },
        check = { saved, row ->
            belongsTo(row, saved.call)
            requireNotNull(consentAt(row.long("consent_id"), saved.consentId, saved.call)) { "No consent record." }
        },
    )

    val messages: Table<SavedMessage> = Table(
        core,
        Tables.MESSAGE,
        messageLayout,
        { cipher.hash("message", it.message.id.value) },
        check = { saved, row ->
            val id = saved.consentId
            if (id != null) {
                val call = requireNotNull(saved.message.call) { "No call." }
                requireNotNull(consentAt(row.long("consent_id"), id, call)) { "No consent record." }
            }
        },
    )

    fun lineKey(call: CallId, line: LineId): ByteArray = cipher.hash("line", call.value, line.value)

    fun messageKey(id: MessageId): ByteArray = cipher.hash("message", id.value)

    fun recordingKey(id: RecordingId): ByteArray = cipher.hash("recording", id.value)

    private fun consentAt(row: Long, id: String, call: CallId): ConsentRecord? =
        core.db.select(Tables.CONSENT, mapOf("id" to row)).singleOrNull()
            ?.let { consents.read(it) }
            ?.takeIf { it.id == id && it.call == call }
            ?.record

    /** A consent row as read, and whether it is still in use. */
    private class ConsentRow(val live: Boolean, val saved: SavedConsent)

    /** The readable consent rows named by the `consent_id` of any of [rows], read together. */
    private fun consentRows(rows: List<Record>): Map<Long, ConsentRow> =
        rows.mapNotNull { it.longOrNull("consent_id") }.distinct().chunked(ONE_OF)
            .flatMap { core.db.select(Tables.CONSENT, mapOf("id" to it)) }
            .mapNotNull { row -> consents.read(row)?.let { row.id to ConsentRow(row.long("live") == 1L, it) } }
            .toMap()

    private fun ConsentRow?.of(id: String, call: CallId): ConsentRow? =
        this?.takeIf { it.saved.id == id && it.saved.call == call }

    /**
     * The recordings in [rows] that can be read, with their consent records: what the table's own
     * check does, with one read of the consent records instead of two for each row.
     */
    fun recordingsIn(rows: List<Record>): List<Recording> {
        val consented = consentRows(rows)
        return rows.mapNotNull { row ->
            val saved = recordings.read(row) { saved, stored ->
                belongsTo(stored, saved.call)
                requireNotNull(consented[stored.long("consent_id")].of(saved.consentId, saved.call)) {
                    "No consent record."
                }
            } ?: return@mapNotNull null
            consented.getValue(row.long("consent_id")).takeIf { it.live }?.let { saved.with(it.saved.record) }
        }
    }

    /** The messages in [rows] that can be read, checked as [recordingsIn] checks recordings. */
    fun messagesIn(rows: List<Record>): List<VoiceMessage> {
        val consented = consentRows(rows)
        return rows.mapNotNull { row ->
            val saved = messages.read(row) { saved, stored ->
                val id = saved.consentId
                if (id != null) {
                    val call = requireNotNull(saved.message.call) { "No call." }
                    requireNotNull(consented[stored.long("consent_id")].of(id, call)) { "No consent record." }
                }
            } ?: return@mapNotNull null
            if (saved.consentId == null) return@mapNotNull saved.message
            consented.getValue(row.long("consent_id")).takeIf { it.live }
                ?.let { saved.message.copy(consent = it.saved.record) }
        }
    }

    /** [list] with each call's consent records, in the order they were given, read together. */
    fun withConsent(list: List<CallNotes>): List<CallNotes> {
        val byCall = list.map { callKey(it.id) }.chunked(ONE_OF)
            .flatMap { consents.list(mapOf("call_key" to it)) }
            .groupBy { it.call }
        return list.map { notes ->
            val records = byCall[notes.id].orEmpty().map { it.record }
            notes.copy(consent = records.sortedBy { it.at })
        }
    }

    /** The saved calls of the records that may be about one of [calls]. */
    fun savedFor(calls: List<CallEntry>): Map<CallId, SavedCall> {
        // Asked without "live", which SQLite would search instead of the items, through every row.
        val own = calls.map { callKey(it.id) }.chunked(ONE_OF)
            .flatMap { core.db.select(Tables.NOTES, mapOf("item" to it), order = emptyList()) }
            .filter { it.long("live") == 1L }
        val near = linkSpans(calls)
            .map { it.start.toEpochMilli()..it.endInclusive.toEpochMilli() }
            .chunked(SPANS_AT_ONCE)
            .flatMap {
                val where = mapOf("time" to Within(it), "live" to 1L)
                core.db.select(Tables.NOTES, where, listOf(Order("time")))
            }
        return (own + near).distinctBy { it.id }
            .mapNotNull { notes.read(it) }
            .associate { it.id to it.call }
    }

    fun consentById(id: String): ConsentRecord? = consents.find(cipher.hash("consent", id))?.record

    fun consentFor(call: CallId): List<ConsentRecord> =
        consents.list(mapOf("call_key" to callKey(call))).map { it.record }.sortedBy { it.at }

    /** Inside a write: the row of this record for this call, saved now if it was not already. */
    fun saveConsent(call: CallId, record: ConsentRecord): Pair<Long, SavedConsent> {
        val key = callKey(call)
        core.db.select(Tables.CONSENT, mapOf("call_key" to key, "live" to 1L)).forEach { row ->
            val saved = consents.read(row)
            if (saved != null && saved.record == record) return row.id to saved
        }
        val saved = SavedConsent(core.ids.newId(), call, record)
        return consents.put(saved, mapOf("call_key" to key)) to saved
    }

    /** Inside a write: removes a call's consent records once nothing else about it is saved. */
    fun forgetConsentIfUnused(call: CallId) {
        val key = callKey(call)
        val used = core.db.select(Tables.NOTES, mapOf("item" to key), limit = 1).isNotEmpty() ||
            listOf(Tables.LINE, Tables.RECORDING, Tables.MESSAGE)
                .any { core.db.select(it, mapOf("call_key" to key), limit = 1).isNotEmpty() }
        if (!used) consents.erase(mapOf("call_key" to key))
    }

    /**
     * Inside a write: refuses a file that a recording, message or tone already owns, or one still
     * waiting to be removed, which would take the new item's audio with it.
     */
    fun requireUnused(file: FileRef) {
        val key = fileKey(file)
        val owned = listOf(Tables.RECORDING, Tables.MESSAGE, Tables.TONE)
            .any { core.db.select(it, mapOf("file_key" to key), limit = 1).isNotEmpty() }
        val going = core.db.select(Tables.FILE_DELETE, mapOf("item" to key), limit = 1).isNotEmpty()
        if (owned || going) throw FileInUseException()
    }

    fun notesColumns(notes: CallNotes): Map<String, Any?> = mapOf(
        "person_key" to personKey(notes.call.party),
        "time" to notes.call.startedAt.toEpochMilli(),
    )

    fun messageColumns(message: VoiceMessage, consentRow: Long?): Map<String, Any?> = mapOf(
        "call_key" to message.call?.let(::callKey),
        "person_key" to personKey(message.party),
        "origin" to originCode(message.origin),
        "time" to message.receivedAt.toEpochMilli(),
        "consent_id" to consentRow,
        "file_key" to message.audio?.let(::fileKey),
    )
}

internal class RealNotesRepository(
    private val core: Core,
    private val tables: RecordTables,
    private val text: TextSearch,
) : CallNotesRepository {
    private val saved get() = tables.notes

    override fun notes(id: CallId): Flow<CallNotes?> = core.watch(Tables.NOTES, Tables.CONSENT) {
        saved.find(tables.callKey(id))?.let { it.copy(consent = tables.consentFor(it.id)) }
    }

    override fun list(filter: NotesFilter, limit: Int): Flow<List<CallNotes>> =
        core.watch(Tables.NOTES, Tables.CONSENT) {
            val where = buildMap<String, Any?> {
                filter.person?.let { put("person_key", tables.personKey(it)) }
                filter.since?.let { put("time", Within(listOf(it.toEpochMilli()..Long.MAX_VALUE))) }
            }
            saved.collect(where, newestFirst, limit) { rows ->
                tables.withConsent(rows.mapNotNull { saved.read(it) })
            }
        }

    override fun savedFor(calls: List<CallEntry>): Flow<Map<CallId, SavedCall>> =
        core.watch(Tables.NOTES) { tables.savedFor(calls) }

    override suspend fun create(id: CallId, call: SavedCall) = core.write {
        val key = tables.callKey(id)
        if (saved.find(key) == null) {
            val notes = CallNotes(id, call)
            saved.put(notes, tables.notesColumns(notes))
        }
    }

    override suspend fun apply(id: CallId, edit: NotesEdit): Boolean = core.write {
        val next = saved.find(tables.callKey(id))?.let { edit.applyTo(it) }
        if (next != null) {
            saved.put(next, tables.notesColumns(next))
        }
        next != null
    }

    override suspend fun delete(id: CallId) = core.write {
        saved.erase(mapOf("item" to tables.callKey(id)))
        tables.forgetConsentIfUnused(id)
    }

    override suspend fun search(text: String, limit: Int, fields: List<SearchField>): List<SearchHit> =
        this.text.calls(text, limit, fields)
}

internal class RealTranscriptRepository(private val core: Core, private val tables: RecordTables) :
    TranscriptRepository {
    private val saved get() = tables.lines

    private fun of(call: CallId) = mapOf("call_key" to tables.callKey(call))

    private fun save(call: CallId, line: TranscriptLine) {
        saved.put(SavedLine(call, line), of(call))
    }

    private fun recordingCall(id: RecordingId): CallId? = tables.recordings.find(tables.recordingKey(id))?.call

    /** One write of heard words, all or nothing, allowed from its start until it is saved. */
    private suspend fun writeWords(call: CallId, proof: TranscriptProof, block: () -> Unit) {
        val live = proof as? TranscriptProof.LiveCall
        core.writePermitted(whileGranted(live?.grant)) {
            proof.requireFor(call, ::recordingCall)
            // Words heard live are saved with the record of why they may be.
            if (live != null) tables.saveConsent(call, live.grant.consent)
            block()
        }
    }

    // Oldest row first, so a stable sort keeps lines of the same moment as they arrived.
    override fun lines(id: CallId): Flow<List<TranscriptLine>> = core.watch(Tables.LINE) {
        saved.list(of(id)).map { it.line }.sortedBy { it.at }
    }

    override fun lineBatches(id: CallId): Flow<List<TranscriptLine>> = flow {
        var before = Long.MAX_VALUE
        while (true) {
            val (last, batch) = core.read {
                val rows = core.db.select(
                    Tables.LINE,
                    of(id) + mapOf("live" to 1L, "id" to Before(before, before)),
                    listOf(Order("id", descending = true)),
                    limit = 200,
                )
                rows.lastOrNull()?.id to rows.mapNotNull { saved.read(it)?.line }
            }
            if (last == null) break
            before = last
            if (batch.isNotEmpty()) emit(batch)
        }
    }

    override suspend fun append(id: CallId, line: TranscriptLine, proof: TranscriptProof) = writeWords(id, proof) {
        val old = saved.find(tables.lineKey(id, line.id))?.line
        save(id, if (old == null) line else line.copy(correction = old.correction))
    }

    override suspend fun replace(id: CallId, lines: List<TranscriptLine>, proof: TranscriptProof) =
        writeWords(id, proof) {
            saved.clear(of(id))
            lines.sortedBy { it.at }.forEach { save(id, it) }
        }

    override suspend fun removeSuperseded(
        id: CallId,
        candidates: List<TranscriptLine>,
        proof: TranscriptProof.StoredRecording,
    ) = writeWords(id, proof) {
        val notes = core.db.select(Tables.NOTES, mapOf("item" to tables.callKey(id), "live" to 1L)).singleOrNull()
        // An unreadable note can still have highlights.
        val highlights = if (notes == null) {
            emptySet()
        } else {
            (tables.notes.read(notes) ?: return@writeWords).highlights
        }
        candidates.forEach { candidate ->
            if (candidate.correction != null || candidate.id in highlights) return@forEach
            val (row, current) = saved.current(tables.lineKey(id, candidate.id)) ?: return@forEach
            if (current.line == candidate) core.db.delete(Tables.LINE, mapOf("id" to row.id))
        }
    }

    override suspend fun correct(id: CallId, line: LineId, text: String?): Boolean = core.write {
        val old = saved.find(tables.lineKey(id, line))?.line
        if (old != null) {
            save(id, old.copy(correction = text.takeIf { it != old.text }))
        }
        old != null
    }

    override suspend fun restore(id: CallId) = core.write {
        saved.list(of(id)).filter { it.line.correction != null }
            .forEach { save(id, it.line.copy(correction = null)) }
    }

    override suspend fun delete(id: CallId) = core.write {
        saved.erase(of(id))
        tables.forgetConsentIfUnused(id)
    }
}

internal class RealRecordingRepository(private val core: Core, private val tables: RecordTables) :
    RecordingRepository,
    RecordingWriter {
    private val saved get() = tables.recordings

    private fun watchList(block: () -> List<Recording>): Flow<List<Recording>> =
        core.watch(Tables.RECORDING, Tables.CONSENT, block = block)

    override fun recordings(limit: Int): Flow<List<Recording>> =
        watchList { saved.collect(order = newestFirst, limit = limit, open = tables::recordingsIn) }

    private fun of(keys: Any): List<Recording> =
        saved.collect(mapOf("call_key" to keys), oldestFirst, open = tables::recordingsIn)

    override fun forCall(call: CallId): Flow<List<Recording>> = watchList { of(tables.callKey(call)) }

    override fun forCalls(calls: Set<CallId>): Flow<List<Recording>> = watchList {
        calls.map(tables::callKey).chunked(ONE_OF).flatMap(::of).sortedBy { it.startedAt }
    }

    override suspend fun delete(id: RecordingId) {
        core.write {
            val key = tables.recordingKey(id)
            val recording = saved.find(key)
            saved.erase(mapOf("item" to key))
            if (recording != null) {
                core.deleteLater(recording.audio)
                // The call's last recording takes the call's transcript with it. That is decided here, in
                // the same write, so that no cut-short delete leaves the words behind and a recording added
                // or removed meanwhile cannot change the answer.
                val callKey = tables.callKey(recording.call)
                if (of(callKey).isEmpty()) tables.lines.erase(mapOf("call_key" to callKey))
                tables.forgetConsentIfUnused(recording.call)
            }
        }
        core.removeFiles()
    }

    override fun consent(call: CallId): Flow<List<ConsentRecord>> =
        core.watch(Tables.CONSENT) { tables.consentFor(call) }

    override fun savedCall(id: RecordingId): Flow<SavedCall?> = core.watch(Tables.RECORDING, Tables.CONSENT) {
        saved.find(tables.recordingKey(id))?.saved
    }

    override suspend fun recordConsent(grant: RecordingGrant) {
        refuseSample(grant.call.value)
        requireKeeping(grant)
        core.write { tables.saveConsent(grant.call, grant.consent) }
    }

    override suspend fun startRecording(
        grant: RecordingGrant,
        call: SavedCall,
        audio: FileRef,
        startedAt: Instant,
    ): Recording {
        refuseSample(grant.call.value, audio.value)
        refuseSample(call)
        return core.writePermitted(whileGranted(grant)) {
            requireActive(grant)
            tables.requireUnused(audio)
            val (row, consent) = tables.saveConsent(grant.call, grant.consent)
            val recording = SavedRecording(
                id = RecordingId(core.ids.newId()),
                call = grant.call,
                startedAt = startedAt,
                duration = Duration.ZERO,
                audio = audio,
                complete = false,
                consentId = consent.id,
                saved = call,
            )
            saved.put(
                recording,
                mapOf(
                    "call_key" to tables.callKey(grant.call),
                    "time" to startedAt.toEpochMilli(),
                    "consent_id" to row,
                    "file_key" to tables.fileKey(audio),
                ),
            )
            recording.with(consent.record)
        }
    }

    // It takes no grant, because capturing ends when the permission does, so this comes after a
    // withdrawal. It can therefore do no more than close an open entry, once, with its length.
    override suspend fun finishRecording(id: RecordingId, duration: Duration): Boolean {
        refuseSample(id.value)
        require(!duration.isNegative) { "A length cannot be negative." }
        return core.write {
            // A length is written only when a recording ends, so none means that it never did.
            val open = saved.find(tables.recordingKey(id))?.takeIf { !it.complete && it.duration.isZero }
            if (open != null) saved.put(open.copy(duration = duration, complete = true))
            open != null
        }
    }

    override suspend fun interruptRecording(id: RecordingId, duration: Duration): Boolean {
        refuseSample(id.value)
        require(!duration.isNegative) { "A length cannot be negative." }
        return core.write {
            val old = saved.find(tables.recordingKey(id))
            if (old != null) saved.put(old.copy(duration = duration, complete = false))
            old != null
        }
    }
}

internal class RealMessageRepository(private val core: Core, private val tables: RecordTables) :
    MessageRepository,
    MessageWriter {
    private val saved get() = tables.messages

    private fun model(message: SavedMessage): VoiceMessage? {
        val id = message.consentId ?: return message.message
        val consent = tables.consentById(id) ?: return null
        return message.message.copy(consent = consent)
    }

    override fun messages(filter: MessageFilter, limit: Int): Flow<List<VoiceMessage>> =
        core.watch(Tables.MESSAGE, Tables.CONSENT) {
            val where = buildMap<String, Any?> {
                if (filter.origins.isNotEmpty()) put("origin", filter.origins.map(::originCode))
                filter.person?.let { put("person_key", tables.personKey(it)) }
            }
            saved.collect(where, newestFirst, limit, tables::messagesIn)
        }

    override fun message(id: MessageId): Flow<VoiceMessage?> = core.watch(Tables.MESSAGE, Tables.CONSENT) {
        saved.find(tables.messageKey(id))?.let(::model)
    }

    override suspend fun markRead(id: MessageId) = core.write {
        val old = saved.find(tables.messageKey(id))
        if (old != null) saved.put(old.copy(message = old.message.copy(unread = false)))
        Unit
    }

    override suspend fun delete(id: MessageId) {
        core.write {
            val key = tables.messageKey(id)
            val old = saved.find(key)?.message
            saved.erase(mapOf("item" to key))
            old?.audio?.let(core::deleteLater)
            old?.call?.let(tables::forgetConsentIfUnused)
        }
        core.removeFiles()
    }

    override suspend fun addMessage(message: VoiceMessage, grant: RecordingGrant?): Boolean {
        refuseSample(message.id.value, message.call?.value, message.audio?.value, grant?.call?.value)
        refuseSample(message.party)
        requireConsent(message, grant)
        return core.writePermitted(whileGranted(grant)) {
            grant?.let(::requireActive)
            val key = tables.messageKey(message.id)
            if (saved.find(key) != null) return@writePermitted false
            message.audio?.let(tables::requireUnused)
            val consent = grant?.let { tables.saveConsent(it.call, it.consent) }
            saved.put(
                SavedMessage(message.copy(consent = null), consent?.second?.id),
                tables.messageColumns(message, consent?.first),
            )
            true
        }
    }

    override suspend fun finishMessage(id: MessageId, duration: Duration): Boolean {
        refuseSample(id.value)
        require(!duration.isNegative) { "A length cannot be negative." }
        return core.write {
            val old = saved.find(tables.messageKey(id))
            if (old != null) saved.put(old.copy(message = old.message.copy(duration = duration)))
            old != null
        }
    }

    override suspend fun attachMessageAudio(id: MessageId, audio: FileRef, grant: RecordingGrant): Boolean {
        refuseSample(id.value, audio.value, grant.call.value)
        return core.writePermitted(whileGranted(grant)) {
            requireActive(grant)
            val old = saved.find(tables.messageKey(id))
            if (old == null || old.message.audio != null) return@writePermitted false
            // The same permission an app-taken message needs for words heard on the call.
            requireWordsAllowed(old, grant)
            tables.requireUnused(audio)
            saved.put(
                old.copy(message = old.message.copy(audio = audio)),
                mapOf("file_key" to tables.fileKey(audio)),
            )
            true
        }
    }

    override suspend fun detachMessageAudio(id: MessageId): Boolean {
        refuseSample(id.value)
        val removed = core.write {
            val old = saved.find(tables.messageKey(id))
            val audio = old?.message?.audio
            if (old == null || audio == null || old.message.origin == MessageOrigin.CarrierVoicemail) {
                return@write false
            }
            saved.put(old.copy(message = old.message.copy(audio = null)), mapOf("file_key" to null))
            core.deleteLater(audio)
            true
        }
        core.removeFiles()
        return removed
    }

    private fun requireConsent(message: VoiceMessage, grant: RecordingGrant?) {
        val carrier = message.origin == MessageOrigin.CarrierVoicemail
        if (grant == null) {
            if (message.consent != null) throw NoConsentException("A consent record comes only from a grant.")
            if (!carrier && (message.audio != null || message.transcript != null)) {
                throw NoConsentException("A message taken here needs permission for its audio and words.")
            }
        } else {
            val fits = !carrier &&
                message.call == grant.call &&
                // The assistant always gives the notice (DECISIONS.md).
                grant.consent is ConsentRecord.NoticeGiven &&
                (message.consent == null || message.consent == grant.consent)
            if (!fits) throw NoConsentException("The permission does not fit this message.")
        }
    }

    override suspend fun setMessageTranscript(id: MessageId, transcript: String, grant: RecordingGrant?): Boolean {
        refuseSample(id.value, grant?.call?.value)
        return core.writePermitted(whileGranted(grant)) {
            val old = saved.find(tables.messageKey(id))
            if (old == null) return@writePermitted false
            requireWordsAllowed(old, grant)
            saved.put(old.copy(message = old.message.copy(transcript = transcript)))
            true
        }
    }

    private fun requireWordsAllowed(old: SavedMessage, grant: RecordingGrant?) {
        val carrier = old.message.origin == MessageOrigin.CarrierVoicemail
        if (grant == null) {
            // Afterwards, words come only from audio that was stored with permission.
            if (old.message.audio == null || (old.consentId == null && !carrier)) {
                throw NoConsentException("This message has no stored audio that words may come from.")
            }
        } else {
            requireActive(grant)
            if (carrier || old.consentId == null || old.message.call != grant.call) {
                throw NoConsentException("The permission does not fit this message.")
            }
        }
    }
}

private const val WITHDRAWN = "Permission to record was withdrawn."

private fun requireActive(grant: RecordingGrant) {
    if (!grant.isActive) throw NoConsentException(WITHDRAWN)
    requireKeeping(grant)
}

/**
 * How a write allowed by [grant] is committed: only while it still stands, with a withdrawal held
 * off until the commit is done. Without a grant there is nothing to ask.
 */
private fun whileGranted(grant: RecordingGrant?): (commit: () -> Unit) -> Unit = { commit ->
    if (grant == null) {
        commit()
    } else if (!grant.commitWhileActive(commit)) {
        throw NoConsentException(WITHDRAWN)
    }
}

private fun requireKeeping(grant: RecordingGrant) {
    if (!grant.keeps) throw NoConsentException("This permission is not for keeping anything.")
}
