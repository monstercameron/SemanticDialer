package dev.smartdialer.domain.data

import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.NumberList
import dev.smartdialer.model.NumberListKind
import dev.smartdialer.model.PatternId
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.SoundCatalog
import dev.smartdialer.model.VibrationPattern
import kotlinx.coroutines.flow.Flow

/** What came of importing a list of numbers. */
sealed interface NumberListImport {
    /** The file was read, and replaced any earlier list of its kind. */
    data class Imported(val list: NumberList) : NumberListImport

    /** The file could not be used. Nothing changed. */
    data object Unreadable : NumberListImport
}

/** The user's blocking rules and imported number lists. */
interface RuleRepository {
    /** The blocking choices. */
    fun rules(): Flow<BlockingConfig>

    /** Replaces the blocking choices. Rules keep the order given. */
    suspend fun save(config: BlockingConfig)

    /**
     * Saves what [change] makes of the current choices, without losing a change made at the same
     * time. [change] has no side effects. If it throws, nothing is saved.
     */
    suspend fun update(change: (BlockingConfig) -> BlockingConfig)

    /** The imported lists, at most one of each kind. */
    fun numberLists(): Flow<List<NumberList>>

    /** Reads a file the user picked, called [sourceName], as the list of one [kind]. */
    suspend fun importNumberList(kind: NumberListKind, file: FileRef, sourceName: String): NumberListImport
}

/** The places the user saved. */
interface PlaceRepository {
    /** All places, in the order they were added. */
    fun places(): Flow<List<Place>>

    /** One place, or null when there is no place with this id. */
    fun place(id: PlaceId): Flow<Place?>

    /** Adds a place, or replaces the one with the same id where it is. */
    suspend fun save(place: Place)

    /**
     * Removes a place. If it was the place the user said they are at, that choice is cleared too.
     * Calls keep their own copy of its name.
     */
    suspend fun delete(id: PlaceId)
}

/** The tones and vibration patterns to choose from. */
interface SoundRepository {
    /** Everything that can be chosen, the built-in tones and patterns first. */
    fun catalog(): Flow<SoundCatalog>

    /**
     * Adds a pattern of the user's, or replaces theirs with the same id. Throws
     * [IllegalArgumentException] for a built-in pattern or the id of one.
     */
    suspend fun save(pattern: VibrationPattern)

    /**
     * Removes a pattern of the user's; a built-in one stays. Whoever used it falls back: a person
     * to "same as everyone", and everyone to the default pattern.
     */
    suspend fun deletePattern(id: PatternId)
}
