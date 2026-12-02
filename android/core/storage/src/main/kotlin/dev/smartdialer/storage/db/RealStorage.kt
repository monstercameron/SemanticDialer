package dev.smartdialer.storage.db

import dev.smartdialer.domain.data.CallLogRepository
import dev.smartdialer.domain.data.ContactPictureJournal
import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.domain.platform.IdSource
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.domain.voicemail.VoicemailTextStore
import dev.smartdialer.model.SoundCatalog
import dev.smartdialer.storage.export.TransferSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.security.SecureRandom
import java.util.UUID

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
    hasContactPictureIntents: Boolean,
) : AutoCloseable {
    private val core = Core(database, cipher, problemLog, parts.dispatchers, parts.ids, parts.media)
    private val settings = RealSettings(core)
    private val choiceTables = ChoiceTables(core)
    private val pictureOwners = Table(core, Tables.CONTACT_PICTURE, pictureOwnerLayout, { pictureOwnerKey(it.raw) })
    private val recordTables = RecordTables(core)
    private val search = TextSearch(core, recordTables.notes, recordTables.lines, choiceTables.prefs)

    private val notes = RealNotesRepository(core, recordTables, search)
    private val transcripts = RealTranscriptRepository(core, recordTables)
    private val recordings = RealRecordingRepository(core, recordTables)
    private val messages = RealMessageRepository(core, recordTables)
    private val personPrefs = RealPersonPrefsRepository(core, choiceTables, search)
    private val rules = RealRuleRepository(core, choiceTables, parts.importing, parts.time)
    private val places = RealPlaceRepository(core, choiceTables, settings)
    private val portraits = RealPortraitRepository(core, choiceTables, hasContactPictureIntents)
    private val sounds = RealSoundRepository(core, choiceTables, recordTables, settings, parts.builtInSounds)

    val recordingWriter: RecordingWriter = recordings
    val messageWriter: MessageWriter = messages
    val toneWriter: ToneWriter = sounds
    val contactPictureJournal: ContactPictureJournal = ContactPictureIntents(core, choiceTables)
    val callPlaces: CallPlaceStore = RealCallPlaces(core)
    val voicemailTexts: VoicemailTextStore = RealVoicemailTexts(core)
    val numbers: NumberLookup = rules
    val consent: ConsentReadings = RealConsentReadings(core, choiceTables, settings)

    /** The rows found unreadable so far, for the app to tell the user about. */
    val problems: StateFlow<Set<StorageProblem>> = problemLog.all

    /**
     * The private tag for a raw contact's portrait photo on this phone. When [create] is true,
     * saves a tag before Contacts can use it, so it survives an interruption during the write.
     */
    suspend fun contactPictureOwner(rawContact: Long, create: Boolean): String? {
        if (!create) return core.read { readPictureOwner(rawContact)?.tag }
        return core.write {
            readPictureOwner(rawContact)?.tag ?: UUID.randomUUID().toString().also {
                pictureOwners.put(PictureOwner(rawContact, it))
            }
        }
    }

    private fun readPictureOwner(rawContact: Long): PictureOwner? {
        val key = pictureOwnerKey(rawContact)
        val row = core.db.select(Tables.CONTACT_PICTURE, mapOf("item" to key, "live" to 1L)).singleOrNull()
            ?: return null
        return checkNotNull(pictureOwners.read(row)) { "Could not read the contact picture's ownership." }
    }

    private fun pictureOwnerKey(rawContact: Long) = core.cipher.hash(Tables.CONTACT_PICTURE, rawContact.toString())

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

    /** What export and import work on. */
    internal fun transferSource() = TransferSource(core, settings, choiceTables, recordTables)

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
                val cipher = opened.transaction { ColumnCipher(dataKey(opened, wrapper, migrations)) }
                reason = UnavailableReason.DatabaseUnreadable
                val hasPictureIntents = migrations.any { migration ->
                    migration.steps.any { it is SchemaStep.CreateTable && it.table == Tables.CONTACT_PICTURE_INTENT }
                }
                val storage = RealStorage(opened, cipher, Problems(log), parts, hasPictureIntents)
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
        private fun dataKey(database: Database, wrapper: KeyWrapper, migrations: List<Migration>): ByteArray {
            val saved = database.select(Tables.DATA_KEY)
            if (saved.isNotEmpty()) return wrapper.unwrap(saved.single().blob("wrapped"))
            val used = migrations.flatMap { it.steps }.filterIsInstance<SchemaStep.CreateTable>()
                .any { it.table != Tables.DATA_KEY && database.select(it.table, limit = 1).isNotEmpty() }
            check(!used) { "The saved data key is missing." }
            val key = ByteArray(DATA_KEY_BYTES).also(SecureRandom()::nextBytes)
            val wrapped = wrapper.wrap(key)
            // Proven to open again before anything is sealed with it.
            check(wrapper.unwrap(wrapped).contentEquals(key)) { "The key could not be wrapped." }
            database.insert(Tables.DATA_KEY, mapOf("wrapped" to wrapped))
            return key
        }
    }
}

private data class PictureOwner(val raw: Long, val tag: String)

private val pictureOwnerLayout = Layout<PictureOwner>(
    { mapOf("rawContact" to it.raw, "tag" to it.tag) },
    { PictureOwner(it.long("rawContact"), it.text("tag")) },
)
