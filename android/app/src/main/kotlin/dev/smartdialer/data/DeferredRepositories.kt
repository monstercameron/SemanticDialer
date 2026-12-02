// The real repositories before the database is open: every read and write waits for it.

package dev.smartdialer.data

import dev.smartdialer.domain.data.CallLogRepository
import dev.smartdialer.domain.data.CallNotesRepository
import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.MessageFilter
import dev.smartdialer.domain.data.MessageRepository
import dev.smartdialer.domain.data.NotesEdit
import dev.smartdialer.domain.data.NotesFilter
import dev.smartdialer.domain.data.PersonPrefsRepository
import dev.smartdialer.domain.data.PlaceRepository
import dev.smartdialer.domain.data.PortraitRepository
import dev.smartdialer.domain.data.RecordingRepository
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.data.RuleRepository
import dev.smartdialer.domain.data.SearchField
import dev.smartdialer.domain.data.SettingsStore
import dev.smartdialer.domain.data.SettingsStores
import dev.smartdialer.domain.data.SoundRepository
import dev.smartdialer.domain.data.TranscriptProof
import dev.smartdialer.domain.data.TranscriptRepository
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.LineId
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.NumberListKind
import dev.smartdialer.model.PatternId
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.RecordingId
import dev.smartdialer.model.SavedCall
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.model.VibrationPattern
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch

/** A group of settings that shows [fallback] until [attach] gives it the saved store. */
private class DeferredStore<T : Any>(
    fallback: T,
    private val scope: CoroutineScope,
    private val saved: suspend () -> SettingsStore<T>,
) : SettingsStore<T> {
    private val shown = MutableStateFlow(fallback)

    override val value: StateFlow<T> = shown.asStateFlow()

    fun attach(store: SettingsStore<T>) {
        shown.value = store.value.value
        scope.launch { store.value.collect { shown.value = it } }
    }

    override suspend fun update(change: (T) -> T) {
        val store = saved()
        store.update(change)
        // A read started after this returns shows the change.
        shown.value = store.value.value
    }
}

/**
 * The real bundle over whatever [saved] gives once it has it. Contacts and the call history are the
 * phone's own and need no waiting. [attach] must be called with the saved settings.
 */
internal class DeferredRepositories(
    contacts: ContactRepository,
    callLog: CallLogRepository,
    private val scope: CoroutineScope,
    private val saved: suspend () -> Repositories,
) {
    private val initial = unavailableSettings()

    private fun <T : Any> store(of: SettingsStores.() -> SettingsStore<T>) =
        DeferredStore(initial.of().value.value, scope) { saved().settings.of() }

    private val appearance = store { appearance }
    private val ring = store { ring }
    private val gestures = store { gestures }
    private val screening = store { screening }
    private val takeMessage = store { takeMessage }
    private val replies = store { replies }
    private val recording = store { recording }
    private val recordingRules = store { recordingRules }
    private val places = store { places }
    private val backup = store { backup }

    fun attach(settings: SettingsStores) {
        appearance.attach(settings.appearance)
        ring.attach(settings.ring)
        gestures.attach(settings.gestures)
        screening.attach(settings.screening)
        takeMessage.attach(settings.takeMessage)
        replies.attach(settings.replies)
        recording.attach(settings.recording)
        recordingRules.attach(settings.recordingRules)
        places.attach(settings.places)
        backup.attach(settings.backup)
    }

    val repositories = Repositories(
        origin = DataOrigin.Real,
        contacts = contacts,
        callLog = callLog,
        notes = Notes(),
        transcripts = Transcripts(),
        recordings = Recordings(),
        messages = Messages(),
        personPrefs = PersonChoices(),
        rules = Rules(),
        places = Places(),
        portraits = Portraits(),
        sounds = Sounds(),
        settings = SettingsStores(
            appearance = appearance,
            ring = ring,
            gestures = gestures,
            screening = screening,
            takeMessage = takeMessage,
            replies = replies,
            recording = recording,
            recordingRules = recordingRules,
            places = places,
            backup = backup,
        ),
    )

    private fun <T> later(read: Repositories.() -> Flow<T>): Flow<T> = flow { emitAll(saved().read()) }

    private inner class Notes : CallNotesRepository {
        override fun notes(id: CallId) = later { notes.notes(id) }

        override fun list(filter: NotesFilter, limit: Int) = later { notes.list(filter, limit) }

        override fun savedFor(calls: List<CallEntry>) = later { notes.savedFor(calls) }

        override suspend fun create(id: CallId, call: SavedCall) = saved().notes.create(id, call)

        override suspend fun apply(id: CallId, edit: NotesEdit) = saved().notes.apply(id, edit)

        override suspend fun delete(id: CallId) = saved().notes.delete(id)

        override suspend fun search(text: String, limit: Int, fields: List<SearchField>) =
            saved().notes.search(text, limit, fields)
    }

    private inner class Transcripts : TranscriptRepository {
        override fun lines(id: CallId) = later { transcripts.lines(id) }

        override fun lineBatches(id: CallId) = later { transcripts.lineBatches(id) }

        override suspend fun append(id: CallId, line: TranscriptLine, proof: TranscriptProof) =
            saved().transcripts.append(id, line, proof)

        override suspend fun replace(id: CallId, lines: List<TranscriptLine>, proof: TranscriptProof) =
            saved().transcripts.replace(id, lines, proof)

        override suspend fun removeSuperseded(
            id: CallId,
            candidates: List<TranscriptLine>,
            proof: TranscriptProof.StoredRecording,
        ) = saved().transcripts.removeSuperseded(id, candidates, proof)

        override suspend fun correct(id: CallId, line: LineId, text: String?) =
            saved().transcripts.correct(id, line, text)

        override suspend fun restore(id: CallId) = saved().transcripts.restore(id)

        override suspend fun delete(id: CallId) = saved().transcripts.delete(id)
    }

    private inner class Recordings : RecordingRepository {
        override fun recordings(limit: Int) = later { recordings.recordings(limit) }

        override fun forCall(call: CallId) = later { recordings.forCall(call) }

        override fun forCalls(calls: Set<CallId>) = later { recordings.forCalls(calls) }

        override suspend fun delete(id: RecordingId) = saved().recordings.delete(id)
    }

    private inner class Messages : MessageRepository {
        override fun messages(filter: MessageFilter, limit: Int) = later { messages.messages(filter, limit) }

        override fun message(id: MessageId) = later { messages.message(id) }

        override suspend fun markRead(id: MessageId) = saved().messages.markRead(id)

        override suspend fun delete(id: MessageId) = saved().messages.delete(id)
    }

    private inner class PersonChoices : PersonPrefsRepository {
        override fun prefs(id: PersonId) = later { personPrefs.prefs(id) }

        override fun changed() = later { personPrefs.changed() }

        override suspend fun update(id: PersonId, change: (PersonPrefs) -> PersonPrefs) =
            saved().personPrefs.update(id, change)

        override suspend fun searchNotes(text: String, limit: Int) = saved().personPrefs.searchNotes(text, limit)
    }

    private inner class Rules : RuleRepository {
        override fun rules() = later { rules.rules() }

        override suspend fun save(config: BlockingConfig) = saved().rules.save(config)

        override suspend fun update(change: (BlockingConfig) -> BlockingConfig) = saved().rules.update(change)

        override fun numberLists() = later { rules.numberLists() }

        override suspend fun importNumberList(kind: NumberListKind, file: FileRef, sourceName: String) =
            saved().rules.importNumberList(kind, file, sourceName)
    }

    private inner class Places : PlaceRepository {
        override fun places() = later { places.places() }

        override fun place(id: PlaceId) = later { places.place(id) }

        override suspend fun save(place: Place) = saved().places.save(place)

        override suspend fun delete(id: PlaceId) = saved().places.delete(id)
    }

    private inner class Portraits : PortraitRepository {
        override fun portrait(id: PersonId) = later { portraits.portrait(id) }

        override fun saved() = later { portraits.saved() }

        override suspend fun save(portrait: Portrait) = this@DeferredRepositories.saved().portraits.save(portrait)

        override suspend fun reset(id: PersonId) = this@DeferredRepositories.saved().portraits.reset(id)
    }

    private inner class Sounds : SoundRepository {
        override fun catalog() = later { sounds.catalog() }

        override suspend fun save(pattern: VibrationPattern) = saved().sounds.save(pattern)

        override suspend fun deletePattern(id: PatternId) = saved().sounds.deletePattern(id)
    }
}
