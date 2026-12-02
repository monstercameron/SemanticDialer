package dev.smartdialer.storage.db

import dev.smartdialer.domain.data.NumberListImport
import dev.smartdialer.domain.data.PersonPrefsRepository
import dev.smartdialer.domain.data.PlaceRepository
import dev.smartdialer.domain.data.PortraitRepository
import dev.smartdialer.domain.data.RuleRepository
import dev.smartdialer.domain.data.SoundRepository
import dev.smartdialer.domain.data.defaultPortrait
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.NumberList
import dev.smartdialer.model.NumberListKind
import dev.smartdialer.model.PatternId
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.RingSettings
import dev.smartdialer.model.SoundCatalog
import dev.smartdialer.model.Tone
import dev.smartdialer.model.ToneId
import dev.smartdialer.model.VibrationPattern
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

/** The tables of the user's choices, shared by their repositories. */
internal class ChoiceTables(private val core: Core) {
    private val cipher = core.cipher

    val prefs: Table<PersonPrefs> = Table(core, Tables.PERSON_PREF, prefsLayout, { personKey(it.person) })

    val portraits: Table<Portrait> = Table(core, Tables.PORTRAIT, portraitLayout, { personKey(it.person) })

    val places: Table<Place> = Table(core, Tables.PLACE, placeLayout, { placeKey(it.id) })

    /** The blocking choices are one item. */
    val blockingKey: ByteArray = cipher.hash("blocking", "config")

    val blocking = Table(core, Tables.BLOCKING, blockingLayout, { blockingKey })

    val numberLists: Table<NumberList> = Table(core, Tables.NUMBER_LIST, numberListLayout, { listKey(it.kind) })

    val tones: Table<Tone> = Table(core, Tables.TONE, toneLayout, { toneKey(it.id) })

    val patterns: Table<VibrationPattern> = Table(core, Tables.PATTERN, patternLayout, { patternKey(it.id) })

    fun personKey(person: PersonId): ByteArray = cipher.hash("person", person.value)

    fun placeKey(place: PlaceId): ByteArray = cipher.hash("place", place.value)

    fun listKey(kind: NumberListKind): ByteArray = cipher.hash("list", kind.name)

    fun toneKey(tone: ToneId): ByteArray = cipher.hash("tone", tone.value)

    fun patternKey(pattern: PatternId): ByteArray = cipher.hash("pattern", pattern.value)

    /** Inside a write: saves a person's choices, keeping no row for someone with only defaults. */
    fun savePrefs(prefs: PersonPrefs) {
        if (prefs == PersonPrefs(prefs.person)) {
            this.prefs.removeReadable(mapOf("item" to personKey(prefs.person)))
        } else {
            this.prefs.put(prefs)
        }
    }
}

internal class RealPersonPrefsRepository(
    private val core: Core,
    private val tables: ChoiceTables,
    private val text: TextSearch,
) : PersonPrefsRepository {
    private fun now(id: PersonId) = tables.prefs.find(tables.personKey(id)) ?: PersonPrefs(id)

    override fun prefs(id: PersonId): Flow<PersonPrefs> = core.watch(Tables.PERSON_PREF) { now(id) }

    override fun changed(): Flow<Map<PersonId, PersonPrefs>> =
        core.watch(Tables.PERSON_PREF) { tables.prefs.list().associateBy { it.person } }

    override suspend fun update(id: PersonId, change: (PersonPrefs) -> PersonPrefs) = core.write {
        val next = change(now(id))
        require(next.person == id) { "A change must keep the person." }
        tables.savePrefs(next)
    }

    override suspend fun searchNotes(text: String, limit: Int): List<PersonPrefs> = this.text.people(text, limit)
}

internal class RealPortraitRepository(
    private val core: Core,
    private val tables: ChoiceTables,
    private val hasContactPictureIntents: Boolean,
) : PortraitRepository {
    override fun portrait(id: PersonId): Flow<Portrait> = core.watch(Tables.PORTRAIT) {
        tables.portraits.find(tables.personKey(id)) ?: defaultPortrait(id)
    }

    override fun saved(): Flow<Map<PersonId, Portrait>> =
        core.watch(Tables.PORTRAIT) { tables.portraits.list().associateBy { it.person } }

    override suspend fun save(portrait: Portrait) {
        core.write {
            requireNoPictureEdit(portrait.person)
            tables.portraits.put(portrait)
        }
    }

    override suspend fun reset(id: PersonId) = core.write {
        requireNoPictureEdit(id)
        tables.portraits.erase(mapOf("item" to tables.personKey(id)))
    }

    private fun requireNoPictureEdit(id: PersonId) {
        if (!hasContactPictureIntents) return
        val where = mapOf("item" to tables.personKey(id), "live" to 1L)
        check(core.db.select(Tables.CONTACT_PICTURE_INTENT, where).isEmpty()) { "A contact picture edit is pending." }
    }
}

internal class RealPlaceRepository(
    private val core: Core,
    private val tables: ChoiceTables,
    private val settings: RealSettings,
) : PlaceRepository {
    private val order = listOf(Order("position"), Order("id"))

    override fun places(): Flow<List<Place>> = core.watch(Tables.PLACE) { tables.places.list(order = order) }

    override fun place(id: PlaceId): Flow<Place?> = core.watch(Tables.PLACE) { tables.places.find(tables.placeKey(id)) }

    override suspend fun save(place: Place) = core.write {
        val position = core.db.select(Tables.PLACE, mapOf("item" to tables.placeKey(place.id), "live" to 1L))
            .singleOrNull()?.long("position")
            ?: core.db.select(Tables.PLACE, order = listOf(Order("position", descending = true)), limit = 1)
                .singleOrNull()?.long("position")?.plus(1)
            ?: 0L
        tables.places.put(place, mapOf("position" to position))
        Unit
    }

    override suspend fun delete(id: PlaceId) = core.write {
        tables.places.removeReadable(mapOf("item" to tables.placeKey(id)))
        // A choice that cannot be read is left alone.
        settings.places.changeIfReadable { if (it.chosenPlace == id) it.copy(chosenPlace = null) else it }
    }
}

internal class RealSoundRepository(
    private val core: Core,
    private val tables: ChoiceTables,
    private val records: RecordTables,
    private val settings: RealSettings,
    private val builtIn: SoundCatalog,
) : SoundRepository,
    ToneWriter {
    private fun isBuiltIn(id: PatternId) = builtIn.patterns.any { it.id == id }

    private fun isBuiltIn(id: ToneId) = builtIn.tones.any { it.id == id }

    override fun catalog(): Flow<SoundCatalog> = core.watch(Tables.TONE, Tables.PATTERN) {
        SoundCatalog(
            tones = builtIn.tones + tables.tones.list().filterNot { isBuiltIn(it.id) },
            patterns = builtIn.patterns + tables.patterns.list().filterNot { isBuiltIn(it.id) },
        )
    }

    override suspend fun save(pattern: VibrationPattern) {
        require(!pattern.builtIn && !isBuiltIn(pattern.id)) { "A built-in pattern cannot be saved." }
        core.write { tables.patterns.put(pattern) }
    }

    override suspend fun deletePattern(id: PatternId) {
        if (isBuiltIn(id)) return
        core.write {
            val key = tables.patternKey(id)
            if (core.db.select(Tables.PATTERN, mapOf("item" to key), limit = 1).isEmpty()) return@write
            tables.patterns.erase(mapOf("item" to key))
            settings.ring.changeIfReadable {
                if (it.pattern == id) it.copy(pattern = RingSettings().pattern) else it
            }
            tables.prefs.list().filter { it.sound.pattern == id }
                .forEach { tables.savePrefs(it.copy(sound = it.sound.copy(pattern = null))) }
        }
    }

    override suspend fun saveTone(tone: Tone) {
        val file = requireNotNull(tone.file) { "A built-in tone cannot be saved." }
        require(!isBuiltIn(tone.id)) { "A built-in tone cannot be saved." }
        refuseSample(tone.id.value, file.value)
        core.write {
            val old = tables.tones.find(tables.toneKey(tone.id))?.file
            if (old != file) {
                records.requireUnused(file)
                old?.let(core::deleteLater)
            }
            tables.tones.put(tone, mapOf("file_key" to records.fileKey(file)))
        }
        core.removeFiles()
    }

    override suspend fun deleteTone(id: ToneId) {
        refuseSample(id.value)
        if (isBuiltIn(id)) return
        core.write {
            val key = tables.toneKey(id)
            if (core.db.select(Tables.TONE, mapOf("item" to key), limit = 1).isEmpty()) return@write
            tables.tones.find(key)?.file?.let(core::deleteLater)
            tables.tones.erase(mapOf("item" to key))
            settings.ring.changeIfReadable { if (it.tone == id) it.copy(tone = RingSettings().tone) else it }
            tables.prefs.list().filter { it.sound.tone == id }
                .forEach { tables.savePrefs(it.copy(sound = it.sound.copy(tone = null))) }
        }
        core.removeFiles()
    }
}

internal class RealRuleRepository(
    private val core: Core,
    private val tables: ChoiceTables,
    private val importing: ImportSource,
    private val time: TimeSource,
) : RuleRepository,
    NumberLookup {
    private fun now() = tables.blocking.find(tables.blockingKey) ?: BlockingConfig()

    override fun rules(): Flow<BlockingConfig> = core.watch(Tables.BLOCKING) { now() }

    override suspend fun save(config: BlockingConfig) = update { config }

    override suspend fun update(change: (BlockingConfig) -> BlockingConfig) = core.write {
        // Writing over rules that cannot be read could stop blocking someone without a word.
        if (tables.blocking.unaccepted().isNotEmpty()) throw UnreadableChoicesException(GuardedArea.BlockingRules)
        tables.blocking.put(change(now()))
        Unit
    }

    override fun numberLists(): Flow<List<NumberList>> =
        core.watch(Tables.NUMBER_LIST) { tables.numberLists.list().sortedBy { it.kind } }

    private fun entryContext(kind: NumberListKind, item: ByteArray) =
        "${Tables.NUMBER_ENTRY}/${kind.name}/".toByteArray() + item

    private fun code(kind: NumberListKind): Long = when (kind) {
        NumberListKind.Spam -> 1
        NumberListKind.CallerNames -> 2
        NumberListKind.DoNotCall -> 3
    }

    override suspend fun importNumberList(kind: NumberListKind, file: FileRef, sourceName: String): NumberListImport {
        val parsed = withContext(core.dispatchers.io) { readNumberList(importing, file) }
            ?: return NumberListImport.Unreadable
        val list = NumberList(kind, sourceName, time.now(), parsed.entries.size, parsed.rejected)
        core.write {
            core.db.delete(Tables.NUMBER_ENTRY, mapOf("kind" to code(kind)))
            parsed.entries.forEach { (number, name) ->
                val item = core.cipher.hash("number", number)
                val plain = Codec.write(numberEntryLayout.write(SavedEntry(kind, number, name)))
                core.db.insert(
                    Tables.NUMBER_ENTRY,
                    mapOf(
                        "kind" to code(kind),
                        "item" to item,
                        "body" to core.cipher.seal(plain, entryContext(kind, item)),
                    ),
                )
            }
            tables.numberLists.put(list)
        }
        return NumberListImport.Imported(list)
    }

    override suspend fun lookup(kind: NumberListKind, number: PhoneNumber, northAmerican: Boolean): NumberListEntry? =
        core.read {
            writtenForms(number, northAmerican).firstNotNullOfOrNull { entry(kind, it) }
        }

    private fun entry(kind: NumberListKind, number: String): NumberListEntry? {
        val item = core.cipher.hash("number", number)
        return core.db.select(Tables.NUMBER_ENTRY, mapOf("kind" to code(kind), "item" to item))
            .firstNotNullOfOrNull { row ->
                try {
                    val plain = core.cipher.open(row.blob("body"), entryContext(kind, item))
                    val saved = numberEntryLayout.read(Codec.read(plain))
                    require(saved.kind == kind && saved.number == number) { "The row holds another number." }
                    NumberListEntry(PhoneNumber(saved.number), saved.name)
                } catch (e: Exception) {
                    core.problems.add(Tables.NUMBER_ENTRY, row.id, e)
                    null
                }
            }
    }
}
