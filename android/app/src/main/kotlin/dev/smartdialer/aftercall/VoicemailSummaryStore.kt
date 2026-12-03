// Persists generated voicemail summaries and to-do checkboxes on disk so they survive process
// restarts and are never re-summarized.

package dev.smartdialer.aftercall

import dev.smartdialer.domain.voicemail.SavedVoicemailSummary
import dev.smartdialer.domain.voicemail.VoicemailTodo
import dev.smartdialer.model.MessageId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException

private const val SUMMARY_HEADER = "smartdialer-vm-summaries 1"
private const val FIELD_SEP = "\t"
private const val KIND_EMPTY = "E"
private const val KIND_POINT = "P"
private const val KIND_TODO = "T"

/**
 * Atomic file-backed store of voicemail summaries and to-dos, keyed by [MessageId].
 */
internal class VoicemailSummaryStore(private val file: JobFile) {
    private val current = MutableStateFlow(load())

    val summaries: StateFlow<Map<MessageId, SavedVoicemailSummary>> = current.asStateFlow()

    fun find(id: MessageId): SavedVoicemailSummary? = current.value[id]

    @Synchronized
    fun save(summary: SavedVoicemailSummary) {
        saveMap(current.value + (summary.id to summary))
    }

    @Synchronized
    fun toggleTodo(id: MessageId, index: Int) {
        val existing = current.value[id] ?: return
        if (index !in existing.todos.indices) return
        val updated = existing.copy(
            todos = existing.todos.mapIndexed { i, todo ->
                if (i == index) todo.copy(done = !todo.done) else todo
            },
        )
        saveMap(current.value + (id to updated))
    }

    @Synchronized
    fun remove(id: MessageId) {
        if (id !in current.value) return
        saveMap(current.value - id)
    }

    private fun saveMap(next: Map<MessageId, SavedVoicemailSummary>) {
        if (next == current.value) return
        try {
            file.write(serialize(next))
        } catch (_: IOException) {
            // Keep working in memory; worst case a summary is re-generated after restart.
        }
        current.value = next
    }

    private fun load(): Map<MessageId, SavedVoicemailSummary> {
        val lines = try {
            file.read()?.lines()?.filter { it.isNotEmpty() }.orEmpty()
        } catch (_: IOException) {
            emptyList()
        }
        if (lines.firstOrNull() != SUMMARY_HEADER) return emptyMap()
        val points = linkedMapOf<MessageId, MutableList<String>>()
        val todos = linkedMapOf<MessageId, MutableList<VoicemailTodo>>()
        val seen = linkedSetOf<MessageId>()
        for (line in lines.drop(1)) {
            val fields = line.split(FIELD_SEP)
            if (fields.size < 2) continue
            val id = MessageId(unescape(fields[0]))
            when (fields[1]) {
                KIND_EMPTY -> seen += id
                KIND_POINT -> if (fields.size >= 3) {
                    seen += id
                    points.getOrPut(id) { mutableListOf() } += unescape(fields[2])
                }
                KIND_TODO -> if (fields.size >= 4) {
                    seen += id
                    val done = fields[2] == "1"
                    todos.getOrPut(id) { mutableListOf() } += VoicemailTodo(unescape(fields[3]), done)
                }
            }
        }
        return seen.associateWith { id ->
            SavedVoicemailSummary(
                id = id,
                points = points[id].orEmpty(),
                todos = todos[id].orEmpty(),
            )
        }
    }

    private fun serialize(map: Map<MessageId, SavedVoicemailSummary>): String = buildString {
        appendLine(SUMMARY_HEADER)
        for ((id, summary) in map) {
            val key = escape(id.value)
            if (summary.points.isEmpty() && summary.todos.isEmpty()) {
                appendLine("$key$FIELD_SEP$KIND_EMPTY")
            } else {
                for (point in summary.points) {
                    appendLine("$key$FIELD_SEP$KIND_POINT$FIELD_SEP${escape(point)}")
                }
                for (todo in summary.todos) {
                    val done = if (todo.done) "1" else "0"
                    appendLine("$key$FIELD_SEP$KIND_TODO$FIELD_SEP$done$FIELD_SEP${escape(todo.text)}")
                }
            }
        }
    }

    private fun escape(text: String): String = buildString(text.length) {
        for (ch in text) {
            when (ch) {
                '\\' -> append("\\\\")
                '\t' -> append("\\t")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                else -> append(ch)
            }
        }
    }

    private fun unescape(text: String): String = buildString(text.length) {
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (ch == '\\' && i + 1 < text.length) {
                when (text[i + 1]) {
                    '\\' -> append('\\')
                    't' -> append('\t')
                    'n' -> append('\n')
                    'r' -> append('\r')
                    else -> append(text[i + 1])
                }
                i += 2
            } else {
                append(ch)
                i++
            }
        }
    }
}
