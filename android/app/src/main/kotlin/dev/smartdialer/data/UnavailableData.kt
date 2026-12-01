// The real data when it cannot be read, such as after a lost key. Each of these is plainly empty: nothing here
// shows, or ever falls back to, sample data. A read finds nothing; a write that would have to keep
// something throws, so that nothing is lost silently; a removal has nothing to remove. Screens
// must look at the feature registry before offering a change.

package dev.smartdialer.data

import dev.smartdialer.domain.data.CallNotesRepository
import dev.smartdialer.domain.data.MessageFilter
import dev.smartdialer.domain.data.MessageRepository
import dev.smartdialer.domain.data.NotesEdit
import dev.smartdialer.domain.data.NotesFilter
import dev.smartdialer.domain.data.NumberListImport
import dev.smartdialer.domain.data.PersonPrefsRepository
import dev.smartdialer.domain.data.PlaceRepository
import dev.smartdialer.domain.data.PortraitRepository
import dev.smartdialer.domain.data.RecordingRepository
import dev.smartdialer.domain.data.RuleRepository
import dev.smartdialer.domain.data.SearchField
import dev.smartdialer.domain.data.SearchHit
import dev.smartdialer.domain.data.SettingsStore
import dev.smartdialer.domain.data.SettingsStores
import dev.smartdialer.domain.data.SoundRepository
import dev.smartdialer.domain.data.TranscriptProof
import dev.smartdialer.domain.data.TranscriptRepository
import dev.smartdialer.domain.data.defaultPortrait
import dev.smartdialer.model.AppearanceSettings
import dev.smartdialer.model.BackupSettings
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallNotes
import dev.smartdialer.model.ConsentAction
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.GestureSettings
import dev.smartdialer.model.LineId
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.NumberList
import dev.smartdialer.model.NumberListKind
import dev.smartdialer.model.PatternId
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.PlaceSettings
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.Recording
import dev.smartdialer.model.RecordingId
import dev.smartdialer.model.RecordingRuleSettings
import dev.smartdialer.model.RecordingSettings
import dev.smartdialer.model.ReplySettings
import dev.smartdialer.model.RingSettings
import dev.smartdialer.model.SavedCall
import dev.smartdialer.model.ScreeningSettings
import dev.smartdialer.model.SoundCatalog
import dev.smartdialer.model.SpamCallerAction
import dev.smartdialer.model.TakeMessageSettings
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.model.UnknownCallerAction
import dev.smartdialer.model.VibrationPattern
import dev.smartdialer.model.VoiceMessage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf

/** A change to real data that the app cannot keep yet. Nothing was changed. */
class DataUnavailableException(what: String) : UnsupportedOperationException("The app cannot keep real $what.")

private fun unavailable(what: String): Nothing = throw DataUnavailableException(what)

internal object UnavailableNotes : CallNotesRepository {
    override fun notes(id: CallId): Flow<CallNotes?> = flowOf(null)

    override fun list(filter: NotesFilter, limit: Int): Flow<List<CallNotes>> = flowOf(emptyList())

    override fun savedFor(calls: List<CallEntry>): Flow<Map<CallId, SavedCall>> = flowOf(emptyMap())

    override suspend fun create(id: CallId, call: SavedCall) = unavailable("call notes")

    // No call has notes, so no edit can be made.
    override suspend fun apply(id: CallId, edit: NotesEdit) = false

    override suspend fun delete(id: CallId) = Unit

    override suspend fun search(text: String, limit: Int, fields: List<SearchField>) = emptyList<SearchHit>()
}

internal object UnavailableTranscripts : TranscriptRepository {
    override fun lines(id: CallId): Flow<List<TranscriptLine>> = flowOf(emptyList())

    override suspend fun append(id: CallId, line: TranscriptLine, proof: TranscriptProof) = unavailable("transcripts")

    override suspend fun replace(id: CallId, lines: List<TranscriptLine>, proof: TranscriptProof) =
        unavailable("transcripts")

    override suspend fun removeSuperseded(
        id: CallId,
        candidates: List<TranscriptLine>,
        proof: TranscriptProof.StoredRecording,
    ) = unavailable("transcripts")

    override suspend fun correct(id: CallId, line: LineId, text: String?) = false

    override suspend fun restore(id: CallId) = Unit

    override suspend fun delete(id: CallId) = Unit
}

internal object UnavailableRecordings : RecordingRepository {
    override fun recordings(limit: Int): Flow<List<Recording>> = flowOf(emptyList())

    override fun forCall(call: CallId): Flow<List<Recording>> = flowOf(emptyList())

    override fun forCalls(calls: Set<CallId>): Flow<List<Recording>> = flowOf(emptyList())

    override suspend fun delete(id: RecordingId) = Unit
}

internal object UnavailableMessages : MessageRepository {
    override fun messages(filter: MessageFilter, limit: Int): Flow<List<VoiceMessage>> = flowOf(emptyList())

    override fun message(id: MessageId): Flow<VoiceMessage?> = flowOf(null)

    override suspend fun markRead(id: MessageId) = Unit

    override suspend fun delete(id: MessageId) = Unit
}

internal object UnavailablePersonPrefs : PersonPrefsRepository {
    override fun prefs(id: PersonId): Flow<PersonPrefs> = flowOf(PersonPrefs(id))

    override fun changed(): Flow<Map<PersonId, PersonPrefs>> = flowOf(emptyMap())

    override suspend fun update(id: PersonId, change: (PersonPrefs) -> PersonPrefs) =
        unavailable("choices about people")

    override suspend fun searchNotes(text: String, limit: Int) = emptyList<PersonPrefs>()
}

internal object UnavailableRules : RuleRepository {
    // Nothing is blocked or warned about, so nothing says it is.
    private val none = BlockingConfig(warnSpam = false, blockSpam = false)

    override fun rules(): Flow<BlockingConfig> = flowOf(none)

    override suspend fun save(config: BlockingConfig) = unavailable("blocking rules")

    override suspend fun update(change: (BlockingConfig) -> BlockingConfig) = unavailable("blocking rules")

    override fun numberLists(): Flow<List<NumberList>> = flowOf(emptyList())

    override suspend fun importNumberList(kind: NumberListKind, file: FileRef, sourceName: String) =
        NumberListImport.Unreadable
}

internal object UnavailablePlaces : PlaceRepository {
    override fun places(): Flow<List<Place>> = flowOf(emptyList())

    override fun place(id: PlaceId): Flow<Place?> = flowOf(null)

    override suspend fun save(place: Place) = unavailable("places")

    override suspend fun delete(id: PlaceId) = Unit
}

internal object UnavailablePortraits : PortraitRepository {
    override fun portrait(id: PersonId): Flow<Portrait> = flowOf(defaultPortrait(id))

    override fun saved(): Flow<Map<PersonId, Portrait>> = flowOf(emptyMap())

    override suspend fun save(portrait: Portrait) = unavailable("portraits")

    override suspend fun reset(id: PersonId) = Unit
}

internal object UnavailableSounds : SoundRepository {
    override fun catalog(): Flow<SoundCatalog> = flowOf(SoundCatalog())

    override suspend fun save(pattern: VibrationPattern) = unavailable("vibration melodies")

    override suspend fun deletePattern(id: PatternId) = Unit
}

private class UnavailableStore<T : Any>(private val what: String, initial: T) : SettingsStore<T> {
    override val value: StateFlow<T> = MutableStateFlow(initial).asStateFlow()

    override suspend fun update(change: (T) -> T) = unavailable(what)
}

/**
 * Settings that show every behaviour the app does not have yet as off. In particular the location
 * rules say "do not record" for every outcome, as their contract requires of a store that cannot
 * read them.
 */
internal fun unavailableSettings() = SettingsStores(
    appearance = UnavailableStore("appearance settings", AppearanceSettings()),
    ring = UnavailableStore("ringing settings", RingSettings()),
    gestures = UnavailableStore(
        "gesture settings",
        GestureSettings(flipToSilence = false, pocketProtection = false),
    ),
    screening = UnavailableStore(
        "screening settings",
        ScreeningSettings(
            unknownCallers = UnknownCallerAction.Ring,
            spamCallers = SpamCallerAction.Ring,
            liveTranscript = false,
        ),
    ),
    takeMessage = UnavailableStore("message settings", TakeMessageSettings(onMissed = false, onDeclined = false)),
    replies = UnavailableStore("text replies", ReplySettings()),
    recording = UnavailableStore(
        "recording settings",
        RecordingSettings(unknownNumbers = false, transcribe = false, summarize = false),
    ),
    recordingRules = UnavailableStore(
        "recording rules",
        RecordingRuleSettings(oneParty = ConsentAction.Off, everyone = ConsentAction.Off, unknown = ConsentAction.Off),
    ),
    places = UnavailableStore("place settings", PlaceSettings(tagging = false)),
    backup = UnavailableStore("backup settings", BackupSettings(includeRecordings = false)),
)
