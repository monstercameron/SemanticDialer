// Reading saved data so that a failure is seen as a failure, never as a default.

package dev.smartdialer.feature.places

import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.location.LocationProblem
import dev.smartdialer.domain.location.PlaceFinding
import dev.smartdialer.domain.location.PlaceResolution
import dev.smartdialer.domain.recording.Reading
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest

/** Each value as [Reading.Value], and [Reading.Unreadable] if reading fails. */
internal fun <T> Flow<T>.asReading(): Flow<Reading<T>> =
    map<T, Reading<T>> { Reading.Value(it) }.catch { emit(Reading.Unreadable) }

internal val <T> Reading<T>.valueOrNull: T? get() = (this as? Reading.Value)?.value

/** Runs a write. False when it failed, in which case nothing was changed. */
@Suppress("TooGenericExceptionCaught")
internal suspend fun saved(write: suspend () -> Unit): Boolean = try {
    write()
    true
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    // The message is dropped: it is not known to be free of private data.
    false
}

/**
 * Where the user is, for pages that show or judge it.
 *
 * Sample pages believe the place chosen in the settings and never read the phone. Real pages ask
 * [PlacesDevice] again on each new value of [asks], and ignore the chosen place. Whatever cannot
 * be known is reported as not known, which only makes the recording rules stricter.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun whereabouts(
    origin: DataOrigin,
    places: Flow<Reading<List<Place>>>,
    settings: Flow<Reading<PlaceSettings>>,
    device: PlacesDevice?,
    asks: Flow<Int>,
): Flow<PlaceFinding> = when {
    origin == DataOrigin.Sample -> combine(places, settings) { saved, choice ->
        chosenFinding(saved, choice.valueOrNull)
    }

    device == null -> places.map { unknown(it, LocationProblem.NoProvider) }

    else -> combine(places, asks) { saved, _ -> saved }.transformLatest { saved ->
        emit(device.currentPlace.pending(saved))
        emit(device.currentPlace.find(saved))
    }.catch { emit(PlaceFinding(PlaceResolution.Unavailable(LocationProblem.Failed))) }
}

private fun chosenFinding(places: Reading<List<Place>>, settings: PlaceSettings?): PlaceFinding {
    val saved = places.valueOrNull ?: return unknown(places, LocationProblem.NotYetAsked)
    val chosen = saved.firstOrNull { it.id == settings?.chosenPlace }
        ?: return unknown(places, LocationProblem.NotYetAsked)
    return PlaceFinding(PlaceResolution.Certain(listOf(chosen), tagged = chosen))
}

private fun unknown(places: Reading<List<Place>>, problem: LocationProblem) = PlaceFinding(
    when (places) {
        is Reading.Value -> PlaceResolution.Unavailable(problem, places.value)
        Reading.Unreadable -> PlaceResolution.Unavailable(LocationProblem.PlacesUnreadable)
    },
)
