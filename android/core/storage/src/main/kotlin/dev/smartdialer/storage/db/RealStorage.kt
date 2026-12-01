package dev.smartdialer.storage.db

import dev.smartdialer.domain.data.CallLogRepository
import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.domain.platform.IdSource
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.model.SoundCatalog
import dev.smartdialer.storage.export.TransferSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.security.SecureRandom

/** What the database needs from the rest of the app. */
class StorageParts(
    val dispatchers: AppDispatchers,
    val time: TimeSource,
    val ids: IdSource,
    /** Removes the audio of deleted recordings, messages and tones. */
    val media: MediaFiles,
    /** Opens the number lists the user imports. */
    val importing: ImportSource,
    /** The app's own tones and patterns, including those default RingSettings name. */
    val builtInSounds: SoundCatalog,
)

/** Why the database cannot be used. Nothing in it was changed. */
enum class UnavailableReason {
    /** The data key cannot be unwrapped, so what was saved cannot be read or added to. */
    KeyUnavailable,

    /** The file is damaged, was written by a newer version of the app, or cannot be opened. */
    DatabaseUnreadable,
}

sealed interface OpenResult {
    class Ready(val storage: RealStorage) : OpenResult

    /** Use [UnavailableConsentReadings]: nothing may be recorded. */
    data class Unavailable(val reason: UnavailableReason) : OpenResult
}

/**
 * The user's real data. Open it once in the process and keep it: a second one would not see the
 * first one's writes.
 */
class RealStorage private constructor(
    private val database: Database,
    cipher: ColumnCipher,
    problemLog: Problems,
    parts: StorageParts,
) : AutoCloseable {
    private val core = Core(database, cipher, problemLog, parts.dispatchers, parts.ids, parts.media)
    private val settings = RealSettings(core)
    private val choiceTables = ChoiceTables(core)
    private val recordTables = RecordTables(core)
    private val index = SearchIndex(core, { recordTables.notes }, { recordTables.lines }, { choiceTables.prefs })

    private val notes = RealNotesRepository(core, recordTables, index)
    private val transcripts = RealTranscriptRepository(core, recordTables, index)
    private val recordings = RealRecordingRepository(core, recordTables)
    private val messages = RealMessageRepository(core, recordTables)
    private val personPrefs = RealPersonPrefsRepository(core, choiceTables, index)
    private val rules = RealRuleRepository(core, choiceTables, parts.importing, parts.time)
    private val places = RealPlaceRepository(core, choiceTables, settings)
    private val portraits = RealPortraitRepository(core, choiceTables)
    private val sounds =
        RealSoundRepository(core, choiceTables, recordTables, settings, index, parts.builtInSounds)

    val recordingWriter: RecordingWriter = recordings
    val messageWriter: MessageWriter = messages
    val toneWriter: ToneWriter = sounds
    val callPlaces: CallPlaceStore = RealCallPlaces(core)
    val numbers: NumberLookup = rules
    val consent: ConsentReadings = RealConsentReadings(core, choiceTables, settings)

    /** The rows found unreadable so far, for the app to tell the user about. */
    val problems: StateFlow<Set<StorageProblem>> = problemLog.all

    /** The real bundle, which refuses sample ids. Contacts and the call log come from the phone. */
    fun repositories(contacts: ContactRepository, callLog: CallLogRepository) = Repositories(
        origin = DataOrigin.Real,
        contacts = contacts,
        callLog = callLog,
        notes = notes,
        transcripts = transcripts,
        recordings = recordings,
        messages = messages,
        personPrefs = personPrefs,
        rules = rules,
        places = places,
        portraits = portraits,
        sounds = sounds,
        settings = settings.stores,
    )

    /** Builds the search index ahead of the first search. */
    suspend fun warmSearch() = index.warm()

    /** What export and import work on. */
    internal fun transferSource() = TransferSource(core, settings, choiceTables, recordTables, index)

    override fun close() = database.close()

    internal companion object {
        /** Opens the database, off the main thread, with the settings already read. */
        suspend fun open(
            opener: DatabaseOpener,
            wrapper: KeyWrapper,
            parts: StorageParts,
            log: (String) -> Unit,
            migrations: List<Migration> = MIGRATIONS,
        ): OpenResult = withContext(parts.dispatchers.io) {
            var database: Database? = null
            var reason = UnavailableReason.DatabaseUnreadable
            try {
                val opened = opener.open(migrations).also { database = it }
                reason = UnavailableReason.KeyUnavailable
                val cipher = opened.transaction { ColumnCipher(dataKey(opened, wrapper)) }
                reason = UnavailableReason.DatabaseUnreadable
                val storage = RealStorage(opened, cipher, Problems(log), parts)
                storage.settings.refresh()
                storage.core.removeFiles()
                OpenResult.Ready(storage)
            } catch (e: CancellationException) {
                database?.close()
                throw e
            } catch (e: Exception) {
                log("Could not open the database: ${reason.name} ${e.javaClass.simpleName}")
                runCatching { database?.close() }
                OpenResult.Unavailable(reason)
            }
        }

        /**
         * The data key: unwrapped, or made and wrapped when the database holds nothing yet. A saved
         * key is never replaced.
         */
        private fun dataKey(database: Database, wrapper: KeyWrapper): ByteArray {
            val saved = database.select(Tables.DATA_KEY)
            if (saved.isNotEmpty()) return wrapper.unwrap(saved.single().blob("wrapped"))
            val used = sealedTables.any { database.select(it, limit = 1).isNotEmpty() }
            check(!used) { "The saved data key is missing." }
            val key = ByteArray(DATA_KEY_BYTES).also(SecureRandom()::nextBytes)
            val wrapped = wrapper.wrap(key)
            // Proven to open again before anything is sealed with it.
            check(wrapper.unwrap(wrapped).contentEquals(key)) { "The key could not be wrapped." }
            database.insert(Tables.DATA_KEY, mapOf("wrapped" to wrapped))
            return key
        }

        private val sealedTables: List<String>
            get() = MIGRATIONS.flatMap { it.steps }
                .filterIsInstance<SchemaStep.CreateTable>()
                .map { it.table }
                .filter { it != Tables.DATA_KEY }
    }
}
