package dev.smartdialer.storage.db

import dev.smartdialer.domain.data.SearchField
import dev.smartdialer.domain.data.SearchHit
import dev.smartdialer.domain.data.searchCall
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallNotes
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.TranscriptLine
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The calls whose notes search takes from the database at a time. */
internal const val SEARCH_CALLS = 50

/** The most transcript lines, or people, that search takes from the database at a time. */
internal const val SEARCH_ROWS = 200

/** The order search goes through calls in, which [Before] continues from page to page. */
private val newest = listOf(Order("time", descending = true), Order("id", descending = true))

/**
 * Search of notes, transcripts and person notes. Nothing opened is kept: each search reads the
 * rows a page at a time, opens them off the main thread, keeps only what it found and lets the
 * rest go. So the private text in memory is bounded by one page, however much is saved, and none
 * of it is ever written down again, as an index or otherwise. A search that is cancelled stops at
 * the next row.
 */
internal class TextSearch(
    private val core: Core,
    private val notes: Table<CallNotes>,
    private val lines: Table<SavedLine>,
    private val prefs: Table<PersonPrefs>,
) {
    /** One search at a time, so that no second one adds its pages to the memory in use. */
    private val searching = Mutex()

    /** As [dev.smartdialer.domain.data.CallNotesRepository.search] says. */
    suspend fun calls(text: String, limit: Int, fields: List<SearchField>): List<SearchHit> {
        val wanted = text.trim()
        if (wanted.isEmpty() || limit <= 0) return emptyList()
        return searching.withLock {
            withContext(core.dispatchers.compute) {
                val found = mutableListOf<SearchHit>()
                var after: Before? = null
                while (found.size < limit) {
                    val where = buildMap<String, Any?> {
                        after?.let { put("time", it) }
                        put("live", 1L)
                    }
                    val rows = core.readBetweenWrites { core.db.select(notes.name, where, newest, SEARCH_CALLS) }
                    found.addAll(page(rows, wanted, fields))
                    if (rows.size < SEARCH_CALLS) break
                    after = rows.last().let { Before(it.long("time"), it.id) }
                }
                found.take(limit)
            }
        }
    }

    /** The hits among one page of notes rows, in their order. */
    private suspend fun page(rows: List<Record>, wanted: String, fields: List<SearchField>): List<SearchHit> {
        // The transcript is read only for calls that no field asked for before it has matched.
        val spoken = fields.indexOf(SearchField.Transcript).takeIf { it >= 0 } ?: fields.size
        val opened = rows.mapNotNull { open(it, notes) }
        val written = opened.map { searchCall(it, emptyList(), wanted, fields.take(spoken)) }
        val said = if (spoken == fields.size) {
            emptyMap()
        } else {
            firstLines(opened.filterIndexed { index, _ -> written[index] == null }.map { it.id }, wanted)
        }
        return opened.mapIndexedNotNull { index, saved ->
            written[index] ?: searchCall(saved, listOfNotNull(said[saved.id]), wanted, fields.drop(spoken))
        }
    }

    /** [row] opened, or null when it cannot be read; nothing more once the search is cancelled. */
    private suspend fun <T : Any> open(row: Record, table: Table<T>): T? {
        currentCoroutineContext().ensureActive()
        return table.read(row)
    }

    /** For each of [calls] that said [wanted], the earliest line that does. */
    private suspend fun firstLines(calls: List<CallId>, wanted: String): Map<CallId, TranscriptLine> {
        val keys = calls.map { core.cipher.hash("call", it.value) }
        val first = HashMap<CallId, TranscriptLine>()
        // Where to read on: a call among [keys], and the row of its lines.
        var call = 0
        var from = 0L
        val context = currentCoroutineContext()
        while (call < keys.size) {
            context.ensureActive()
            val rows = core.readBetweenWrites {
                val taken = mutableListOf<Record>()
                // A search cancelled meanwhile asks no further call's lines.
                while (context.isActive && call < keys.size && taken.size < SEARCH_ROWS) {
                    val room = SEARCH_ROWS - taken.size
                    val rest = Within(listOf(from..Long.MAX_VALUE))
                    val where = mapOf("call_key" to keys[call], "live" to 1L, "id" to rest)
                    val read = core.db.select(lines.name, where, limit = room)
                    taken.addAll(read)
                    if (read.size < room) {
                        call++
                        from = 0L
                    } else {
                        from = read.last().id + 1
                    }
                }
                taken
            }
            rows.forEach { row ->
                val saved = open(row, lines)
                if (saved != null && saved.line.shownText.contains(wanted, ignoreCase = true)) {
                    // Rows come oldest first, so lines of the same moment stay as they arrived.
                    val earlier = first[saved.call]
                    if (earlier == null || saved.line.at < earlier.at) first[saved.call] = saved.line
                }
            }
        }
        return first
    }

    /** The people whose note contains [text], at most [limit]. */
    suspend fun people(text: String, limit: Int): List<PersonPrefs> {
        val wanted = text.trim()
        if (wanted.isEmpty() || limit <= 0) return emptyList()
        return searching.withLock {
            withContext(core.dispatchers.compute) {
                val found = mutableListOf<PersonPrefs>()
                var from = 0L
                while (found.size < limit) {
                    val where = mapOf("live" to 1L, "id" to Within(listOf(from..Long.MAX_VALUE)))
                    val rows = core.readBetweenWrites { core.db.select(prefs.name, where, limit = SEARCH_ROWS) }
                    rows.forEach { row ->
                        val person = open(row, prefs)
                        if (person != null && person.note.contains(wanted, ignoreCase = true)) found.add(person)
                    }
                    if (rows.size < SEARCH_ROWS) break
                    from = rows.last().id + 1
                }
                found.take(limit)
            }
        }
    }
}
