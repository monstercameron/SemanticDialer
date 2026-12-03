package dev.smartdialer.domain.location

import dev.smartdialer.domain.recording.Reading
import dev.smartdialer.model.Place
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Where the user is now, with any guess of the country and raw GPS fix when available. */
data class PlaceFinding(
    val resolution: PlaceResolution,
    val guess: RegionGuess? = null,
    val fix: LocationFix? = null,
)

/**
 * Finds the saved places the user is at. Keep one, so that hysteresis carries from one question to
 * the next. Nothing is saved.
 *
 * An answer describes the moment it was asked for. During a call, ask when the call starts and again
 * before relying on an old answer. Until the first answer arrives, use [pending].
 */
class CurrentPlace(
    private val source: LocationSource,
    private val countries: CountryGuesser = CountryGuesser.None,
    private val resolver: PlaceResolver = PlaceResolver(),
) {
    private val lock = Mutex()
    private var memory = PlaceMemory()

    /** The position is only asked for when a saved place has a location to compare it with. */
    suspend fun find(places: Reading<List<Place>>): PlaceFinding = lock.withLock {
        val guess = guess()
        val saved = when (places) {
            is Reading.Value -> places.value

            Reading.Unreadable ->
                return@withLock PlaceFinding(PlaceResolution.Unavailable(LocationProblem.PlacesUnreadable), guess)
        }
        val needed = saved.any { it.center != null }
        val reading = if (needed) read() else FixResult.Failed(LocationProblem.NotYetAsked)
        val resolved = resolver.resolve(saved, reading, memory)
        memory = resolved.memory
        PlaceFinding(resolved.resolution, guess, (reading as? FixResult.Fix)?.fix)
    }

    /** Reads the phone's current GPS position directly, even when no saved places exist. */
    suspend fun currentGpsFix(): LocationFix? = lock.withLock {
        (read() as? FixResult.Fix)?.fix
    }

    /** What to use while [find] is still working. */
    fun pending(places: Reading<List<Place>>): PlaceFinding = PlaceFinding(
        when (places) {
            is Reading.Value -> PlaceResolution.Unavailable(LocationProblem.NotYetAsked, places.value)
            Reading.Unreadable -> PlaceResolution.Unavailable(LocationProblem.PlacesUnreadable)
        },
    )

    private suspend fun read(): FixResult = try {
        source.currentFix()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        FixResult.Failed(LocationProblem.Failed)
    }

    private fun guess(): RegionGuess? = try {
        countries.guess()
    } catch (_: Exception) {
        null
    }
}
