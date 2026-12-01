package dev.smartdialer.sample

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.model.PatternId
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.PlaceTag
import dev.smartdialer.model.SimId
import dev.smartdialer.model.ToneId
import dev.smartdialer.ui.data.AppState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

/** What the sample repositories share: the state they adapt, the seed data and the id mappings. */
internal class SampleContext(
    val app: AppState,
    val seed: SampleSeed,
    val time: TimeSource,
    private val main: CoroutineDispatcher,
) {
    /** A person's key is the display name AppState knows them by. */
    val people = Keys()
    val calls = Keys()
    val places = Keys()
    val voices = Keys()
    private val tones = Keys(app.sounds.tones.map { it.id }.toSet())
    private val patterns = Keys(app.sounds.builtInPatterns.map { it.id }.toSet())
    val rules = NumberedKeys("rule")
    private val sims = NumberedKeys("sim")

    /** The names of deleted places, which AppState's calls refer to only by key. */
    val deletedPlaceNames = mutableStateMapOf<String, String>()

    fun personId(name: String) = PersonId(people.id(name))
    fun personKey(id: PersonId): String = people.key(id.value)
    fun placeId(key: String) = PlaceId(places.id(key))
    fun placeKey(id: PlaceId): String = places.key(id.value)
    fun toneId(key: String) = ToneId(tones.id(key))
    fun toneKey(id: ToneId): String = tones.key(id.value)
    fun patternId(key: String) = PatternId(patterns.id(key))
    fun patternKey(id: PatternId): String = patterns.key(id.value)
    fun simId(number: Int) = SimId(sims.id(number))

    // The screens offer SIM 1 and 2, so another id must not take either number.
    fun simNumber(id: SimId): Int = sims.number(id.value, app.people.sims.values + listOf(1, 2))

    /** The tag for a call made at the place with this key. */
    fun placeTag(key: String): PlaceTag {
        val name = app.places.byId(key)?.name ?: deletedPlaceNames[key] ?: seed.placeNames[key] ?: key
        return PlaceTag(placeId(key), name)
    }

    /** What [read] finds now, and again whenever the state it looked at changes. */
    fun <T> watch(read: () -> T): Flow<T> = snapshotFlow(read)

    suspend fun <T> read(read: () -> T): T = withContext(main) { read() }

    /**
     * Makes a change on the main thread, where the screens also make theirs. It is seen all at
     * once, or not at all if it throws.
     */
    suspend fun <T> write(change: () -> T): T = withContext(main) { Snapshot.withMutableSnapshot(change) }
}

/**
 * What a model says beyond what AppState can hold, kept in memory. It counts only while AppState
 * still has the value it was saved with, so a change made elsewhere wins.
 */
internal class Overlay<K : Any, L : Any, M : Any> {
    private val saved = mutableStateMapOf<K, Pair<L, M>>()

    fun find(key: K, current: L): M? = saved[key]?.takeIf { it.first == current }?.second

    fun remember(key: K, current: L, model: M) {
        saved[key] = current to model
    }

    fun forget(key: K) {
        saved.remove(key)
    }
}

/** Makes a state list hold exactly the objects in [values], leaving it alone when it already does. */
internal fun <T> MutableList<T>.becomes(values: List<T>) {
    if (size == values.size && indices.all { this[it] === values[it] }) return
    clear()
    addAll(values)
}
