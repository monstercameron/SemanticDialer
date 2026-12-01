package dev.smartdialer.storage.db

import java.security.SecureRandom
import java.util.concurrent.locks.ReentrantLock
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.concurrent.withLock

/*
 * The computer's stand-in for SQLite and the Keystore. It enforces the same rules the tables
 * declare, but it runs no SQL.
 */

private class MemoryTable(
    var columns: List<Column>,
    var rows: List<Map<String, Any?>> = emptyList(),
    var lastId: Long = 0,
    var unique: List<SchemaStep.CreateIndex> = emptyList(),
) {
    fun copy() = MemoryTable(columns, rows, lastId, unique)
}

/** What outlives a database being closed. */
internal class MemoryDisk {
    private var tables = LinkedHashMap<String, MemoryTable>()
    private var version = 0
    private val lock = ReentrantLock()

    fun values(): List<Any> = tables.values.flatMap { table -> table.rows.flatMap { it.values.filterNotNull() } }

    fun open(migrations: List<Migration>): Database = Memory().apply {
        check(version <= migrations.last().version) { "The database is from a newer version of the app." }
        transaction {
            migrations.filter { it.version > version }.forEach { migration ->
                migration.steps.forEach(::apply)
                version = migration.version
            }
        }
    }

    private inner class Memory : Database {
        private var closed = false

        private fun table(name: String): MemoryTable {
            check(!closed) { "The database is closed." }
            return checkNotNull(tables[name]) { "No table $name." }
        }

        fun apply(step: SchemaStep) {
            when (step) {
                is SchemaStep.CreateTable -> {
                    check(step.table !in tables)
                    tables[step.table] =
                        MemoryTable(listOf(Column("id", ColumnType.Integer)) + step.columns)
                }

                is SchemaStep.CreateIndex -> {
                    val table = table(step.table)
                    check(step.columns.all { name -> table.columns.any { it.name == name } })
                    if (step.unique) table.unique = table.unique + step
                }

                is SchemaStep.AddColumn -> {
                    val table = table(step.table)
                    val column = step.column
                    check(column.nullable || column.default != null || table.rows.isEmpty())
                    table.columns = table.columns + column
                    table.rows = table.rows.map { it + (column.name to column.default) }
                }
            }
        }

        private fun same(stored: Any?, wanted: Any?): Boolean = when {
            wanted is Collection<*> -> wanted.any { same(stored, it) }
            stored is ByteArray && wanted is ByteArray -> stored.contentEquals(wanted)
            else -> stored == wanted
        }

        private fun matches(table: MemoryTable, row: Map<String, Any?>, where: Map<String, Any?>) =
            where.all { (column, wanted) ->
                check(table.columns.any { it.name == column }) { "No column $column." }
                val stored = row[column]
                when (wanted) {
                    is Within -> stored is Long && wanted.spans.any { stored in it }

                    is Before ->
                        stored is Long &&
                            (stored < wanted.value || (stored == wanted.value && (row["id"] as Long) < wanted.id))

                    else -> same(stored, wanted)
                }
            }

        private fun check(name: String, table: MemoryTable, row: Map<String, Any?>) {
            table.columns.forEach { column ->
                val value = row[column.name]
                if (value == null) {
                    check(column.nullable) { "$name.${column.name} may not be null." }
                } else {
                    val fits = when (column.type) {
                        ColumnType.Integer -> value is Long
                        ColumnType.Text -> value is String
                        ColumnType.Blob -> value is ByteArray
                    }
                    check(fits) { "$name.${column.name} has the wrong type." }
                    column.references?.let { other ->
                        check(table(other).rows.any { it["id"] == value }) { "No such row in $other." }
                    }
                }
            }
            table.unique.forEach { index ->
                if (!index.liveOnly || row["live"] == 1L) {
                    val twin = table.rows.any { other ->
                        other["id"] != row["id"] &&
                            (!index.liveOnly || other["live"] == 1L) &&
                            index.columns.all { same(other[it], row[it]) }
                    }
                    check(!twin) { "${index.name} allows one row." }
                }
            }
        }

        override fun select(
            table: String,
            where: Map<String, Any?>,
            order: List<Order>,
            limit: Int?,
            offset: Int,
        ): List<Record> = lock.withLock {
            val found = table(table)
            var comparator = Comparator<Map<String, Any?>> { _, _ -> 0 }
            order.forEach { by ->
                val next = compareBy<Map<String, Any?>> { it[by.column] as Long? }
                comparator = comparator.then(if (by.descending) next.reversed() else next)
            }
            found.rows.filter { matches(found, it, where) }
                .sortedWith(comparator)
                .drop(offset)
                .let { if (limit == null) it else it.take(limit) }
                .map { row -> Record(row.mapValues { (_, value) -> copied(value) }) }
        }

        private fun copied(value: Any?): Any? = if (value is ByteArray) value.copyOf() else value

        override fun insert(table: String, values: Map<String, Any?>): Long = lock.withLock {
            val target = table(table)
            check(values.keys.all { key -> target.columns.any { it.name == key } })
            val id = target.lastId + 1
            val row = target.columns.associate { it.name to copied(values[it.name] ?: it.default) } + ("id" to id)
            check(table, target, row)
            target.rows = target.rows + row
            target.lastId = id
            id
        }

        override fun update(table: String, values: Map<String, Any?>, where: Map<String, Any?>): Int = transaction {
            val target = table(table)
            check(values.keys.all { key -> target.columns.any { it.name == key } })
            val changing = target.rows.filter { matches(target, it, where) }
            changing.forEach { old ->
                val row = old + values.mapValues { (_, value) -> copied(value) }
                check(table, target, row)
                target.rows = target.rows.map { if (it["id"] == old["id"]) row else it }
            }
            changing.size
        }

        override fun delete(table: String, where: Map<String, Any?>): Int = transaction {
            val target = table(table)
            val going = target.rows.filter { matches(target, it, where) }
            val ids = going.map { it["id"] }.toSet()
            tables.values.forEach { other ->
                other.columns.filter { it.references == table }.forEach { column ->
                    check(other.rows.none { it[column.name] in ids }) { "A row still refers to $table." }
                }
            }
            target.rows = target.rows.filterNot { it["id"] in ids }
            going.size
        }

        override fun <T> transaction(decide: (commit: () -> Unit) -> Unit, block: () -> T): T = lock.withLock {
            check(!closed) { "The database is closed." }
            // Rows and column lists are never changed in place, so a shallow copy restores them.
            val before = LinkedHashMap(tables.mapValues { it.value.copy() })
            val versionBefore = version
            var committed = false
            try {
                val result = block()
                decide { committed = true }
                check(committed) { "Nothing was committed." }
                result
            } catch (e: Throwable) {
                if (!committed) {
                    tables = before
                    version = versionBefore
                }
                throw e
            }
        }

        override fun close() {
            closed = true
        }
    }
}

/** AES-GCM under a key held in memory, in place of the one in the Keystore. */
internal class MemoryKeyWrapper : KeyWrapper {
    private var key: SecretKeySpec? = null

    private fun fresh() = SecretKeySpec(ByteArray(32).also(SecureRandom()::nextBytes), "AES")

    private fun cipher(mode: Int, key: SecretKeySpec, nonce: ByteArray) =
        Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, key, GCMParameterSpec(128, nonce)) }

    override fun wrap(key: ByteArray): ByteArray {
        val own = this.key ?: fresh().also { this.key = it }
        val nonce = ByteArray(12).also(SecureRandom()::nextBytes)
        return nonce + cipher(Cipher.ENCRYPT_MODE, own, nonce).doFinal(key)
    }

    override fun unwrap(wrapped: ByteArray): ByteArray {
        val own = checkNotNull(key) { "The wrapping key is gone." }
        return cipher(Cipher.DECRYPT_MODE, own, wrapped.copyOf(12)).doFinal(wrapped, 12, wrapped.size - 12)
    }

    fun lose() {
        key = null
    }
}

internal class MemoryEnvironment : Environment() {
    private val disk = MemoryDisk()
    override val wrapper = MemoryKeyWrapper()

    override fun openDatabase(migrations: List<Migration>) = disk.open(migrations)

    override fun storedBytes(): List<ByteArray> = disk.values().map {
        when (it) {
            is ByteArray -> it
            else -> it.toString().toByteArray()
        }
    }

    override fun loseKey() = wrapper.lose()
}
