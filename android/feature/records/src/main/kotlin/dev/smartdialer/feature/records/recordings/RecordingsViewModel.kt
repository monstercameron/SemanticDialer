package dev.smartdialer.feature.records.recordings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.feature.records.common.Load
import dev.smartdialer.feature.records.common.Retry
import dev.smartdialer.feature.records.messages.STOP_AFTER_MILLIS
import dev.smartdialer.model.CallId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class RecordingsState(
    /** The search the rows are for; blank for the list of recordings. */
    val query: String = "",
    val load: Load<List<RecordingRow>> = Load.Loading,
    val hasMore: Boolean = false,
    /** Whether recording works. */
    val capability: CapabilityState = CapabilityState.Available,
)

/** How many calls are listed at first, and how many more each time. */
internal const val RECORDING_PAGE = 100

/** How long typing must pause before a search is made. */
internal const val SEARCH_PAUSE_MILLIS = 150L

internal class RecordingsViewModel(
    private val calls: RecordedCalls,
    tagging: Flow<Boolean>,
    capability: Flow<CapabilityState>,
    private val discard: (suspend (CallId) -> Unit)? = null,
) : ViewModel() {
    private data class Asked(val query: String = "", val limit: Int = RECORDING_PAGE, val tagging: Boolean = true)

    private val query = MutableStateFlow("")
    private val limit = MutableStateFlow(RECORDING_PAGE)
    private val retry = Retry()
    private val deletingState = MutableStateFlow(false)
    val deleting: StateFlow<Boolean> = deletingState.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val read = combine(query, limit, tagging.distinctUntilChanged(), ::Asked).flatMapLatest { asked ->
        retry.load {
            if (asked.query.isEmpty()) {
                calls.list(asked.limit, asked.tagging)
            } else {
                flow {
                    // Text typed on gives up this search before anything is read for it.
                    delay(SEARCH_PAUSE_MILLIS)
                    // The list is watched too, so that a change made meanwhile searches again.
                    emitAll(
                        calls.list(asked.limit, asked.tagging).mapLatest {
                            calls.search(asked.query, asked.limit, asked.tagging, it)
                        },
                    )
                }
            }
        }.map { asked to it }
    }

    val state: StateFlow<RecordingsState> = combine(read, capability) { (asked, load), state ->
        val full = load is Load.Ready && load.value.size >= asked.limit
        RecordingsState(asked.query, load, full, state)
    }
        // The rows already shown stay while the next ones are read, so typing does not flicker.
        .runningFold(RecordingsState()) { before, next ->
            if (next.load == Load.Loading && before.load is Load.Ready) {
                before.copy(capability = next.capability)
            } else {
                next
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_AFTER_MILLIS), RecordingsState())

    fun search(text: String) {
        val wanted = text.trim()
        if (query.value != wanted) {
            query.value = wanted
            limit.value = RECORDING_PAGE
        }
    }

    fun showMore() = limit.update { it + RECORDING_PAGE }

    fun retry() = retry.again()

    /** Deletes all recordings, transcripts, and notes for each selected call. */
    fun deleteSelected(selected: Set<CallId>) {
        val action = discard ?: return
        if (selected.isEmpty() || deletingState.value) return
        deletingState.value = true
        viewModelScope.launch {
            try {
                for (id in selected) action(id)
            } finally {
                deletingState.value = false
            }
        }
    }
}
