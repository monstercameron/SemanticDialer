package dev.smartdialer.feature.settings.common

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** How long a page's data stays watched after the page goes away, so that turning loses nothing. */
private const val KEEP_WATCHING_MILLIS = 5_000L

/** A page's `ViewModel`: it saves changes one after another and says when one could not be kept. */
internal abstract class SettingsViewModel : ViewModel() {
    private val writing = Mutex()
    private val failed = MutableStateFlow(false)

    /** True after a change could not be saved, until one is saved again. */
    val saveFailed: StateFlow<Boolean> = failed.asStateFlow()

    /**
     * Runs [write] after the changes asked for before it. A store that cannot keep it throws; the
     * page then shows its saved value again and says so.
     */
    protected fun save(onFailure: () -> Unit = {}, onSuccess: () -> Unit = {}, write: suspend () -> Unit) {
        viewModelScope.launch {
            writing.withLock {
                try {
                    write()
                    failed.value = false
                    onSuccess()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    failed.value = true
                    onFailure()
                }
            }
        }
    }

    /** This flow as page state, watched while the page is. */
    protected fun <T> Flow<T>.asState(initial: T): StateFlow<T> =
        stateIn(viewModelScope, SharingStarted.WhileSubscribed(KEEP_WATCHING_MILLIS), initial)
}
