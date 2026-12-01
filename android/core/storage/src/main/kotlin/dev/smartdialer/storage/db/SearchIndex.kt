package dev.smartdialer.storage.db

import dev.smartdialer.domain.data.SearchField
import dev.smartdialer.domain.data.SearchHit
import dev.smartdialer.domain.data.searchCall
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallNotes
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.TranscriptLine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * The opened text of notes, transcripts and person notes, kept in memory for search and nowhere
 * else. It is built off the main thread on the first search, and after a write only what changed
 * is read again.
 */
internal class SearchIndex(
    private val core: Core,
    private val notes: () -> Table<CallNotes>,
    private val lines: () -> Table<SavedLine>,
    private val prefs: () -> Table<PersonPrefs>,
) {
    private class Entry(val notes: CallNotes, val lines: List<TranscriptLine>)

    private class Rows(val call: CallId?, val notes: List<Record>, val lines: List<Record>)

    private val searching = Mutex()
    private val entries = HashMap<CallId, Entry>()
    private var built = false
    private val changedCalls: MutableSet<CallId> = ConcurrentHashMap.newKeySet()

    private var people: List<PersonPrefs>? = null

    @Volatile
    private var peopleChanged = true

    /** Called by a write that changes a call's notes or transcript. */
    fun changed(call: CallId) {
        changedCalls.add(call)
    }

    /** Called by a write that changes person choices. */
    fun peopleChanged() {
        peopleChanged = true
    }

    suspend fun warm() = searching.withLock { refresh() }

    private suspend fun refresh() {
        val whole = !built
        val wanted = changedCalls.toList()
        var done = false
        try {
            // Rows are taken between writes, and opened afterwards.
            val rows = core.readBetweenWrites {
                changedCalls.removeAll(wanted.toSet())
                val live = mapOf<String, Any?>("live" to 1L)
                if (whole) {
                    listOf(Rows(null, core.db.select(Tables.NOTES, live), core.db.select(Tables.LINE, live)))
                } else {
                    wanted.map { call ->
                        val key = core.cipher.hash("call", call.value)
                        Rows(
                            call,
                            core.db.select(Tables.NOTES, live + ("item" to key)),
                            core.db.select(Tables.LINE, live + ("call_key" to key)),
                        )
                    }
                }
            }
            withContext(core.dispatchers.compute) {
                if (whole) entries.clear()
                rows.forEach { group ->
                    val said = group.lines.mapNotNull { lines().read(it) }
                        .groupBy({ it.call }, { it.line })
                    group.call?.let(entries::remove)
                    group.notes.mapNotNull { notes().read(it) }.forEach { saved ->
                        entries[saved.id] = Entry(saved, said[saved.id].orEmpty().sortedBy { it.at })
                    }
                }
            }
            built = true
            done = true
        } finally {
            // Interrupted: what was to be read again still has to be.
            if (!done) changedCalls.addAll(wanted)
        }
    }

    suspend fun search(text: String, limit: Int, fields: List<SearchField>): List<SearchHit> = searching.withLock {
        if (text.isBlank() || limit <= 0) return@withLock emptyList()
        refresh()
        withContext(core.dispatchers.compute) {
            entries.values.sortedByDescending { it.notes.call.startedAt }.asSequence()
                .mapNotNull { searchCall(it.notes, it.lines, text, fields) }
                .take(limit)
                .toList()
        }
    }

    suspend fun searchPeople(text: String, limit: Int): List<PersonPrefs> = searching.withLock {
        val wanted = text.trim()
        if (wanted.isEmpty() || limit <= 0) return@withLock emptyList()
        val known = people.takeUnless { peopleChanged } ?: run {
            // Dropped first, so that an interrupted read is made again.
            people = null
            val rows = core.readBetweenWrites {
                peopleChanged = false
                core.db.select(Tables.PERSON_PREF, mapOf("live" to 1L))
            }
            withContext(core.dispatchers.compute) { rows.mapNotNull { prefs().read(it) } }.also { people = it }
        }
        withContext(core.dispatchers.compute) {
            known.filter { it.note.contains(wanted, ignoreCase = true) }.take(limit)
        }
    }
}
