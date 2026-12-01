// What every ViewModel here needs: loading states, the day's clock and whether data may be read.

package dev.smartdialer.feature.everyday

import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.capability.FeatureRegistry
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.platform.TimeSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import java.time.Duration
import java.time.Instant

/** Something a page reads: on its way, there, or unreadable. */
internal sealed interface Load<out T> {
    data object Loading : Load<Nothing>

    data class Ready<T>(val value: T) : Load<T>

    data object Failed : Load<Nothing>
}

internal fun <T> Load<T>.valueOr(other: T): T = if (this is Load.Ready) value else other

/** Lets a page start its failed reads again. */
internal class Retry {
    private val count = MutableStateFlow(0)

    fun again() = count.update { it + 1 }

    /** What [read] gives, as a [Load]. A failed read stays failed until [again]. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun <T> load(read: () -> Flow<T>): Flow<Load<T>> = count.flatMapLatest {
        flow { read().collect { emit(it) } }
            .map<T, Load<T>> { Load.Ready(it) }
            .onStart { emit(Load.Loading) }
            .catch { failure ->
                if (failure !is Exception) throw failure
                emit(Load.Failed)
            }
    }
}

/** This read, or [otherwise] if it fails: for details a page can do without. */
internal fun <T> Flow<T>.orElse(otherwise: T): Flow<T> = catch { failure ->
    if (failure !is Exception) throw failure
    emit(otherwise)
}

/**
 * The time, for wording "Today" and "Yesterday": now, again after each midnight, and whenever the
 * page is shown again with [refresh].
 */
internal class DayClock(private val time: TimeSource) {
    private val renewals = MutableStateFlow(0)

    fun refresh() = renewals.update { it + 1 }

    @OptIn(ExperimentalCoroutinesApi::class)
    val now: Flow<Instant> = renewals.flatMapLatest {
        flow {
            while (true) {
                val now = time.now()
                emit(now)
                delay(untilTomorrow(now))
            }
        }
    }

    private fun untilTomorrow(now: Instant): Long {
        val zone = time.zone()
        val midnight = now.atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant()
        // A second late, so that the new day has certainly begun.
        return Duration.between(now, midnight).toMillis().coerceAtLeast(0) + 1_000
    }
}

/**
 * Whether a page may show data of [origin] that needs [feature]. Sample data needs nothing from the
 * phone, so it is always available.
 */
internal fun FeatureRegistry.access(origin: DataOrigin, feature: FeatureId): Flow<CapabilityState> =
    if (origin == DataOrigin.Sample) flowOf(CapabilityState.Available) else state(feature)
