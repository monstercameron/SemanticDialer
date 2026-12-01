package dev.smartdialer.testing.data

import dev.smartdialer.domain.data.NumberListImport
import dev.smartdialer.domain.data.PlaceRepository
import dev.smartdialer.domain.data.RuleRepository
import dev.smartdialer.domain.data.SettingsStore
import dev.smartdialer.domain.data.SoundRepository
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.NumberList
import dev.smartdialer.model.NumberListKind
import dev.smartdialer.model.PatternId
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.PlaceSettings
import dev.smartdialer.model.RingSettings
import dev.smartdialer.model.SoundCatalog
import dev.smartdialer.model.Tone
import dev.smartdialer.model.ToneId
import dev.smartdialer.model.VibrationPattern
import kotlinx.coroutines.flow.Flow
import java.time.Duration
import java.time.Instant

/** Blocking rules and number lists kept in memory. [now] dates an import. */
class FakeRuleRepository(private val now: () -> Instant = { Instant.EPOCH }) : RuleRepository {
    private val config = State(BlockingConfig())
    private val lists = State(emptyMap<NumberListKind, NumberList>())
    private val files = State(emptyMap<FileRef, Pair<Int, Int>>())

    /** Makes [file] readable as a list with this many good and rejected rows. */
    fun addFile(file: FileRef, entries: Int, rejected: Int = 0) = files.change { it + (file to (entries to rejected)) }

    override fun rules(): Flow<BlockingConfig> = config.watch { it }

    override suspend fun save(config: BlockingConfig) = this.config.change { config }

    override suspend fun update(change: (BlockingConfig) -> BlockingConfig) = config.change(change)

    override fun numberLists(): Flow<List<NumberList>> = lists.watch { all -> all.values.sortedBy { it.kind } }

    override suspend fun importNumberList(kind: NumberListKind, file: FileRef, sourceName: String): NumberListImport {
        val (entries, rejected) = files.value[file] ?: return NumberListImport.Unreadable
        val list = NumberList(kind, sourceName, now(), entries, rejected)
        lists.change { it + (kind to list) }
        return NumberListImport.Imported(list)
    }
}

/** Places kept in memory. Deleting the chosen place clears it in [settings]. */
class FakePlaceRepository(private val settings: SettingsStore<PlaceSettings>) : PlaceRepository {
    private val saved = State(emptyList<Place>())

    override fun places(): Flow<List<Place>> = saved.watch { it }

    override fun place(id: PlaceId): Flow<Place?> = saved.watch { all -> all.firstOrNull { it.id == id } }

    override suspend fun save(place: Place) = saved.change { all ->
        if (all.none { it.id == place.id }) all + place else all.map { if (it.id == place.id) place else it }
    }

    override suspend fun delete(id: PlaceId) {
        saved.change { all -> all.filterNot { it.id == id } }
        settings.update { if (it.chosenPlace == id) it.copy(chosenPlace = null) else it }
    }
}

/**
 * Tones and patterns kept in memory. Deleting a pattern also changes [ring] and [prefs]. The
 * built-in ones given here include those that default [RingSettings] name.
 */
class FakeSoundRepository(
    private val ring: SettingsStore<RingSettings>,
    private val prefs: FakePersonPrefsRepository,
    builtIn: SoundCatalog = builtInSounds,
) : SoundRepository {
    private val catalog = State(builtIn)

    override fun catalog(): Flow<SoundCatalog> = catalog.watch { it }

    override suspend fun save(pattern: VibrationPattern) = catalog.change { all ->
        require(!pattern.builtIn && all.patterns.none { it.id == pattern.id && it.builtIn }) {
            "A built-in pattern cannot be saved."
        }
        val patterns = if (all.patterns.none { it.id == pattern.id }) {
            all.patterns + pattern
        } else {
            all.patterns.map { if (it.id == pattern.id) pattern else it }
        }
        all.copy(patterns = patterns)
    }

    override suspend fun deletePattern(id: PatternId) {
        if (catalog.value.patterns.none { it.id == id && !it.builtIn }) return
        catalog.change { all -> all.copy(patterns = all.patterns.filterNot { it.id == id }) }
        ring.update { if (it.pattern == id) it.copy(pattern = RingSettings().pattern) else it }
        prefs.updateAll { if (it.sound.pattern == id) it.copy(sound = it.sound.copy(pattern = null)) else it }
    }

    companion object {
        /** One built-in tone and pattern: those that [RingSettings] starts with. */
        val builtInSounds = SoundCatalog(
            tones = listOf(Tone(ToneId("chime"), "Chime")),
            patterns = listOf(
                VibrationPattern(
                    RingSettings().pattern,
                    "Pulse",
                    Duration.ofMillis(125),
                    listOf(3, 3, 0, 0),
                    builtIn = true,
                ),
            ),
        )
    }
}
