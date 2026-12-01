package dev.smartdialer.feature.records.messages

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.smartdialer.domain.data.MessageRepository
import dev.smartdialer.feature.records.common.attempt
import dev.smartdialer.model.MessageId
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Duration

/** The deletions that are waiting or being made. */
internal data class Deletions(
    /** The message that can still be brought back. */
    val undoable: MessageId? = null,
    /** Every message to leave out of the pages, the undoable one included. */
    val hidden: Set<MessageId> = emptySet(),
    /** The last deletion could not be made, and its message is shown again. */
    val failed: Boolean = false,
)

/**
 * Deleting a message removes its audio for good, so it is held back while it can be undone: the
 * message is hidden at once and removed after a wait, or when [commit] is called. Both message
 * pages of one origin share one of these. If the process ends first, the message simply stays.
 */
internal class MessageDeletions(private val messages: MessageRepository) : ViewModel() {
    private val current = MutableStateFlow(Deletions())
    val state: StateFlow<Deletions> = current.asStateFlow()

    private var timer: Job? = null

    /** Hides [id] and removes it after [wait]. An earlier one still waiting is removed now. */
    fun delete(id: MessageId, wait: Duration) {
        commit()
        current.update { Deletions(undoable = id, hidden = it.hidden + id) }
        timer = viewModelScope.launch {
            delay(wait.toMillis())
            commit()
        }
    }

    fun undo() {
        val id = current.value.undoable ?: return
        timer?.cancel()
        current.update { it.copy(undoable = null, hidden = it.hidden - id) }
    }

    /** Removes the waiting message now. */
    fun commit() {
        val id = current.value.undoable ?: return
        current.update { it.copy(undoable = null) }
        timer?.cancel()
        viewModelScope.launch {
            // One that is gone stays hidden, so that a list not yet read again cannot show it.
            if (!attempt { messages.delete(id) }) {
                current.update { it.copy(hidden = it.hidden - id, failed = true) }
            }
        }
    }
}
