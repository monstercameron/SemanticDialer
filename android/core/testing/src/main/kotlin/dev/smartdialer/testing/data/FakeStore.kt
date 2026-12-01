/*
 * In-memory repositories that behave like real ones, for tests. Their extra methods put data in
 * the way the phone, an import or the recording package would, and check nothing.
 */
package dev.smartdialer.testing.data

import dev.smartdialer.domain.data.SettingsStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** One immutable value that can be watched and changed from any thread. */
internal class State<T>(initial: T) {
    private val flow = MutableStateFlow(initial)

    val state: StateFlow<T> = flow.asStateFlow()

    val value: T get() = flow.value

    /** The part [read] takes from the value, given again only when that part changes. */
    fun <R> watch(read: (T) -> R): Flow<R> = flow.map(read).distinctUntilChanged()

    fun change(change: (T) -> T) = flow.update(change)
}

/** Settings kept in memory. */
class FakeSettingsStore<T : Any>(initial: T) : SettingsStore<T> {
    private val state = State(initial)

    override val value: StateFlow<T> = state.state

    override suspend fun update(change: (T) -> T) = state.change(change)
}
