// Shared pieces of the ViewModel tests: invented places, a phone that reads what a test tells it
// to, and saved data that fails.

package dev.smartdialer.feature.places

import dev.smartdialer.domain.data.PlaceRepository
import dev.smartdialer.domain.data.SettingsStore
import dev.smartdialer.domain.location.FixResult
import dev.smartdialer.domain.location.LocationAccess
import dev.smartdialer.domain.location.LocationFix
import dev.smartdialer.domain.location.LocationPrecision
import dev.smartdialer.domain.location.LocationProblem
import dev.smartdialer.domain.location.LocationSource
import dev.smartdialer.model.GeoPoint
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.RegionCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.ExperimentalForInheritanceCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import java.io.IOException
import java.time.Duration

/** Runs the ViewModels' main thread at once, on the test's own scheduler. */
@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(val dispatcher: TestDispatcher = UnconfinedTestDispatcher()) : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)

    override fun finished(description: Description) = Dispatchers.resetMain()
}

internal val texas = RegionCode("US-TX")
internal val office = Place(PlaceId("office"), "Office", region = texas, center = GeoPoint(30.0, -97.0))
internal val gym = Place(PlaceId("gym"), "Gym", region = texas, neverRecord = true, center = GeoPoint(31.0, -97.0))
internal val berlin = Place(PlaceId("berlin"), "Berlin", region = RegionCode("DE"))

/** A phone that answers as the test sets it up. */
internal class FakeLocation(
    var precision: LocationPrecision? = LocationPrecision.Precise,
    var answer: FixResult = fix(),
) : LocationSource {
    var asked = 0
    var thrown: RuntimeException? = null

    override fun access() = LocationAccess(precision)

    override suspend fun currentFix(): FixResult {
        asked++
        thrown?.let { throw it }
        return answer
    }

    companion object {
        fun fix(
            point: GeoPoint = GeoPoint(30.0, -97.0),
            accuracy: Double? = 12.0,
            age: Duration = Duration.ZERO,
            precision: LocationPrecision = LocationPrecision.Precise,
        ) = FixResult.Fix(LocationFix(point, accuracy, age, precision))

        fun failed(problem: LocationProblem) = FixResult.Failed(problem)
    }
}

/** Places that cannot be read or written. */
internal object BrokenPlaces : PlaceRepository {
    override fun places(): Flow<List<Place>> = flow { throw IOException("broken") }

    override fun place(id: PlaceId): Flow<Place?> = flow { throw IOException("broken") }

    override suspend fun save(place: Place) = throw IOException("broken")

    override suspend fun delete(id: PlaceId) = throw IOException("broken")
}

/** Places that can be read but not written. */
internal class ReadOnlyPlaces(private val inner: PlaceRepository) : PlaceRepository by inner {
    override suspend fun save(place: Place) = throw UnsupportedOperationException()

    override suspend fun delete(id: PlaceId) = throw UnsupportedOperationException()
}

/** Settings whose saved value cannot be read: collecting fails and nothing can be written. */
@OptIn(ExperimentalForInheritanceCoroutinesApi::class)
internal class BrokenStore<T : Any>(private val placeholder: T) : SettingsStore<T> {
    override val value: StateFlow<T> = object : StateFlow<T> {
        override val value: T get() = placeholder
        override val replayCache: List<T> get() = listOf(placeholder)

        override suspend fun collect(collector: FlowCollector<T>): Nothing = throw IOException("broken")
    }

    override suspend fun update(change: (T) -> T) = throw IOException("broken")
}
