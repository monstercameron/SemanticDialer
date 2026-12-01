package dev.smartdialer.storage.db

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * A saved row that could not be read. It was left as it is. [kind] is its table and [cause] the
 * kind of failure; neither says anything about what is in it.
 */
data class StorageProblem(val kind: String, val row: Long, val cause: String)

/** Every unreadable row found since the database was opened. */
internal class Problems(private val log: (String) -> Unit) {
    private val found = MutableStateFlow<Set<StorageProblem>>(emptySet())
    val all: StateFlow<Set<StorageProblem>> = found.asStateFlow()

    fun add(kind: String, row: Long, failure: Throwable) {
        // Only the kind of failure: its message could quote the private value.
        val problem = StorageProblem(kind, row, failure.javaClass.simpleName)
        if (problem !in found.value) {
            log("Could not read row $row of $kind: ${problem.cause}")
            found.update { it + problem }
        }
    }
}

private const val PAGE = 200

/** The most values one condition lists, well within what SQLite binds in a statement. */
internal const val ONE_OF = 500

/**
 * The items of one table, one live row each. A row that cannot be opened or understood is never
 * changed or removed by a later write: the item goes into a new row and the old one is only marked
 * as no longer live.
 *
 * Every call belongs inside a transaction of [Core].
 *
 * @param itemOf the `item` column an item belongs in, which ties a row to what it holds
 * @param sealed false only for settings that hold no typed words and nothing about anyone
 * @param check throws when the row's other columns do not fit what it holds
 */
internal class Table<T : Any>(
    private val core: Core,
    val name: String,
    private val layout: Layout<T>,
    private val itemOf: (T) -> ByteArray,
    private val sealed: Boolean = true,
    private val check: (T, Record) -> Unit = { _, _ -> },
) {
    private fun context(item: ByteArray) = name.toByteArray() + 0 + item

    /**
     * The item in [row], or null, noting the problem, when it cannot be read. [fits] replaces the
     * table's own check for a caller that read what the check needs for many rows at once.
     */
    fun read(row: Record, fits: (T, Record) -> Unit = check): T? = try {
        val item = row.blob("item")
        val body = row.blob("body")
        val value = layout.read(Codec.read(if (sealed) core.cipher.open(body, context(item)) else body))
        require(itemOf(value).contentEquals(item)) { "The row holds another item." }
        fits(value, row)
        value
    } catch (e: Exception) {
        core.problems.add(name, row.id, e)
        null
    }

    private fun body(item: ByteArray, value: T): ByteArray {
        val plain = Codec.write(layout.write(value))
        return if (sealed) core.cipher.seal(plain, context(item)) else plain
    }

    private fun liveRow(item: ByteArray): Record? =
        core.db.select(name, mapOf("item" to item, "live" to 1L)).singleOrNull()

    /** The live row of an item and what it holds, when it can be read. */
    fun current(item: ByteArray): Pair<Record, T>? {
        val row = liveRow(item) ?: return null
        return read(row)?.let { row to it }
    }

    fun find(item: ByteArray): T? = current(item)?.second

    /**
     * The first [limit] readable live items that meet [where], in [order]. Unreadable rows do not
     * count towards the limit.
     */
    fun list(
        where: Map<String, Any?> = emptyMap(),
        order: List<Order> = listOf(Order("id")),
        limit: Int = Int.MAX_VALUE,
    ): List<T> = collect(where, order, limit) { rows -> rows.mapNotNull { read(it) } }

    /** Like [list], with [open] turning a page of rows at a time into the results it can read. */
    fun <R> collect(
        where: Map<String, Any?> = emptyMap(),
        order: List<Order> = listOf(Order("id")),
        limit: Int = Int.MAX_VALUE,
        open: (List<Record>) -> List<R>,
    ): List<R> {
        val condition = where + ("live" to 1L)
        if (limit == Int.MAX_VALUE) return open(core.db.select(name, condition, order))
        val found = mutableListOf<R>()
        var offset = 0
        while (found.size < limit) {
            val size = minOf(limit - found.size, PAGE)
            val rows = core.db.select(name, condition, order, size, offset)
            found.addAll(open(rows))
            if (rows.size < size) break
            offset += rows.size
        }
        return found
    }

    /** Saves an item in place of its live row, or in a new row when there is none that can be read. */
    fun put(value: T, columns: Map<String, Any?> = emptyMap()): Long {
        val item = itemOf(value)
        val row = liveRow(item)
        if (row != null) {
            if (read(row) != null) {
                core.db.update(name, columns + ("body" to body(item, value)), mapOf("id" to row.id))
                return row.id
            }
            core.db.update(name, mapOf("live" to 0L), mapOf("id" to row.id))
        }
        return core.db.insert(name, columns + mapOf("item" to item, "live" to 1L, "body" to body(item, value)))
    }

    /** Removes every row of an item, unreadable ones too: for what the user deletes for good. */
    fun erase(where: Map<String, Any?>) {
        core.db.delete(name, where)
    }

    /** Removes only the rows that can be read, keeping any other as it is. */
    fun removeReadable(where: Map<String, Any?>) {
        core.db.select(name, where).forEach { if (read(it) != null) core.db.delete(name, mapOf("id" to it.id)) }
    }

    /** Takes every live row that meets [where] out of use: readable ones go, others are kept. */
    fun clear(where: Map<String, Any?>) {
        core.db.select(name, where + ("live" to 1L)).forEach {
            if (read(it) != null) {
                core.db.delete(name, mapOf("id" to it.id))
            } else {
                core.db.update(name, mapOf("live" to 0L), mapOf("id" to it.id))
            }
        }
    }

    /** The ids of every row, live or not, that cannot be read and that the user has not let go. */
    fun unaccepted(where: Map<String, Any?> = emptyMap()): List<Long> {
        val bad = core.db.select(name, where).filter { read(it) == null }.map { it.id }
        if (bad.isEmpty()) return bad
        val accepted = core.db.select(Tables.ACK, mapOf("table_name" to name)).map { it.long("row_id") }.toSet()
        return bad.filterNot { it in accepted }
    }

    /** Records that the user knows these rows cannot be read and goes on without them. */
    fun accept(where: Map<String, Any?> = emptyMap()) {
        unaccepted(where).forEach { core.db.insert(Tables.ACK, mapOf("table_name" to name, "row_id" to it)) }
    }
}
