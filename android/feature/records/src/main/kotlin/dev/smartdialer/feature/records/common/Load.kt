package dev.smartdialer.feature.records.common

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update

/** Data that has to be read before it can be shown. */
internal sealed interface Load<out T> {
    data object Loading : Load<Nothing>

    /** The data could not be read. */
    data object Failed : Load<Nothing>

    data class Ready<T>(val value: T) : Load<T>
}

/** The value, once there is one. */
internal val <T> Load<T>.valueOrNull: T? get() = (this as? Load.Ready)?.value

/** Reads a flow again each time [again] is called, which a failed read needs. */
internal class Retry {
    private val attempt = MutableStateFlow(0)

    @OptIn(ExperimentalCoroutinesApi::class)
    fun <T> load(source: () -> Flow<T>): Flow<Load<T>> = attempt.flatMapLatest {
        source()
            .map<T, Load<T>> { Load.Ready(it) }
            .onStart { emit(Load.Loading) }
            .catch { emit(Load.Failed) }
    }

    fun again() = attempt.update { it + 1 }
}
