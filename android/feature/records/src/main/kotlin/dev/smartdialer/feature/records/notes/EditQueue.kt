package dev.smartdialer.feature.records.notes

import dev.smartdialer.feature.records.common.attempt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Makes writes one after another in the order asked. While a field is being typed into, only its
 * newest text waits, so that slow storage is not asked to save every letter. Use it from the main
 * thread.
 */
internal class EditQueue(
    private val scope: CoroutineScope,
    /** A write threw or was refused. */
    private val onFailure: () -> Unit,
    /** Nothing is left to write. */
    private val onIdle: () -> Unit,
) {
    private class Write(val field: Any?, val run: suspend () -> Boolean)

    private val waiting = ArrayDeque<Write>()
    private var writing: Write? = null
    private var busy = false

    /** Whether [field] has text that is not yet saved. */
    fun isPending(field: Any): Boolean = writing?.field == field || waiting.any { it.field == field }

    /**
     * Adds a write. One for a [field] takes the place of an earlier one for it that is still last
     * in line. [run] returns false when nothing could be changed.
     */
    fun add(field: Any? = null, run: suspend () -> Boolean) {
        if (field != null && waiting.lastOrNull()?.field == field) waiting.removeLast()
        waiting.addLast(Write(field, run))
        if (busy) return
        busy = true
        scope.launch {
            while (waiting.isNotEmpty()) {
                val next = waiting.removeFirst()
                writing = next
                var done = false
                if (!attempt { done = next.run() } || !done) onFailure()
                writing = null
            }
            busy = false
            onIdle()
        }
    }
}
