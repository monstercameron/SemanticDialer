package dev.smartdialer.storage.lists

import android.content.Context
import android.database.Cursor
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteCursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper
import android.database.sqlite.SQLiteProgram
import android.database.sqlite.SQLiteStatement
import android.util.Log
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.storage.LOG_TAG
import dev.smartdialer.storage.db.ImportSource
import dev.smartdialer.storage.db.KeystoreKeyWrapper
import java.util.Arrays

// The real SQLite. Only the instrumented tests run this.

/** Apart from the user's records, which an import then never locks. */
private const val LISTS_DATABASE = "number-lists.db"
private const val LISTS_KEY_ALIAS = "smartdialer.lists.wrap.v1"
private const val VERSION = 1

/** Hashes arrive in no order, so a large import rewrites many pages unless they stay in memory. */
private const val CACHE_KIB = 8 * 1024

/**
 * Opens the imported lists, creating them empty the first time. Main-safe. Call it once in the
 * process.
 */
suspend fun openNumberLists(
    context: Context,
    dispatchers: AppDispatchers,
    time: TimeSource,
    importing: ImportSource,
): OpenListsResult = ImportedNumberLists.open(
    openTables = { SqliteListTables.open(context, LISTS_DATABASE) },
    wrapper = KeystoreKeyWrapper(LISTS_KEY_ALIAS),
    dispatchers = dispatchers,
    time = time,
    importing = importing,
    log = { Log.w(LOG_TAG, it) },
)

/**
 * Removes every imported list, for a user who is told they cannot be read and chooses to import
 * them again. Close them first. True when there is nothing left.
 */
fun discardNumberLists(context: Context): Boolean =
    context.deleteDatabase(LISTS_DATABASE) || !context.getDatabasePath(LISTS_DATABASE).exists()

/*
 * `entry` is stored in the order of its primary key, so finding an item in a generation is one
 * search of that tree and no separate index is needed.
 */
private val schema = listOf(
    "CREATE TABLE data_key (id INTEGER PRIMARY KEY AUTOINCREMENT, wrapped BLOB NOT NULL)",
    "CREATE TABLE generation (id INTEGER PRIMARY KEY AUTOINCREMENT)",
    "CREATE TABLE list (id INTEGER PRIMARY KEY AUTOINCREMENT, kind INTEGER NOT NULL, " +
        "enabled INTEGER NOT NULL, generation INTEGER NOT NULL UNIQUE REFERENCES generation(id), " +
        "imported_at INTEGER NOT NULL, numbers INTEGER NOT NULL, prefixes INTEGER NOT NULL, " +
        "duplicates INTEGER NOT NULL, invalid INTEGER NOT NULL, name BLOB NOT NULL)",
    "CREATE TABLE entry (generation INTEGER NOT NULL, item BLOB NOT NULL, body BLOB, " +
        "PRIMARY KEY (generation, item)) WITHOUT ROWID",
)

/**
 * The search made while a call rings. `CROSS JOIN` keeps SQLite going through the few lists and
 * searching the entries, never the other way round.
 */
internal fun findSql(items: Int): String =
    "SELECT list.*, entry.item AS item, entry.body AS body FROM list CROSS JOIN entry " +
        "ON entry.generation = list.generation AND entry.item IN (${List(items) { "?" }.joinToString()}) " +
        "WHERE list.enabled = 1"

/** Android's default deletes a damaged database. This keeps the file as it is. */
private val keepDamagedFile = DatabaseErrorHandler {
    Log.e(LOG_TAG, "The list database is damaged. It was left in place.")
}

private class ListsHelper(context: Context, name: String) :
    SQLiteOpenHelper(context, name, null, VERSION, keepDamagedFile) {
    init {
        // Lets a ringing call be looked up while an import is writing.
        setWriteAheadLoggingEnabled(true)
    }

    override fun onConfigure(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(true)
        db.execSQL("PRAGMA cache_size = -$CACHE_KIB")
    }

    override fun onCreate(db: SQLiteDatabase) = schema.forEach(db::execSQL)

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int): Unit =
        throw SQLiteException("There is no earlier version of the list database.")

    override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int): Unit =
        throw SQLiteException("The list database is from a newer version of the app.")
}

private fun SQLiteProgram.bind(args: List<Any>) {
    args.forEachIndexed { index, value ->
        when (value) {
            is Long -> bindLong(index + 1, value)
            is ByteArray -> bindBlob(index + 1, value)
            else -> error("Cannot bind a ${value.javaClass.simpleName}")
        }
    }
}

private fun Cursor.long(column: String) = getLong(getColumnIndexOrThrow(column))

private fun Cursor.blob(column: String) = getBlob(getColumnIndexOrThrow(column))

private fun Cursor.storedList() = StoredList(
    id = long("id"),
    kind = long("kind"),
    enabled = long("enabled") == 1L,
    content = Publication(
        generation = long("generation"),
        importedAt = long("imported_at"),
        numbers = long("numbers"),
        prefixes = long("prefixes"),
        duplicates = long("duplicates"),
        invalid = long("invalid"),
        name = blob("name"),
    ),
)

private fun Publication.values(): List<Any> =
    listOf(generation, importedAt, numbers, prefixes, duplicates, invalid, name)

internal class SqliteListTables private constructor(private val helper: ListsHelper, private val db: SQLiteDatabase) :
    ListTables {
    /** Blobs are bound as blobs; the plain query methods would bind them as text. */
    private fun <T> query(sql: String, args: List<Any> = emptyList(), row: Cursor.() -> T): List<T> {
        val typed = SQLiteDatabase.CursorFactory { _, driver, editTable, query ->
            query.bind(args)
            SQLiteCursor(driver, editTable, query)
        }
        return db.rawQueryWithFactory(typed, sql, null, "list").use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.row()) }
        }
    }

    /** Readers keep going while this writes. */
    private fun <T> write(block: () -> T): T {
        db.beginTransactionNonExclusive()
        try {
            val result = block()
            db.setTransactionSuccessful()
            return result
        } finally {
            db.endTransaction()
        }
    }

    private fun <T> statement(sql: String, use: (SQLiteStatement) -> T): T = db.compileStatement(sql).use(use)

    private fun change(sql: String, vararg args: Any): Int = write {
        statement(sql) {
            it.bind(args.toList())
            it.executeUpdateDelete()
        }
    }

    private fun insert(sql: String, args: List<Any> = emptyList()): Long = write {
        statement(sql) {
            it.bind(args)
            it.executeInsert().also { row -> check(row >= 0) { "A row could not be added." } }
        }
    }

    override fun wrappedKey(): ByteArray? = query("SELECT wrapped FROM data_key") { blob("wrapped") }.singleOrNull()

    override fun saveWrappedKey(wrapped: ByteArray) {
        insert("INSERT INTO data_key (wrapped) VALUES (?)", listOf(wrapped))
    }

    override fun lists(): List<StoredList> = query("SELECT * FROM list ORDER BY id") { storedList() }

    override fun newGeneration(): Long = insert("INSERT INTO generation DEFAULT VALUES")

    override fun addEntries(generation: Long, entries: List<StoredEntry>): BooleanArray = write {
        statement("INSERT OR IGNORE INTO entry (generation, item, body) VALUES (?, ?, ?)") { insert ->
            val added = BooleanArray(entries.size)
            // In the order of the index, which touches fewer pages. Sorting keeps the first of two
            // equal items first.
            entries.indices.sortedWith { a, b -> Arrays.compareUnsigned(entries[a].item, entries[b].item) }
                .forEach { index ->
                    val entry = entries[index]
                    insert.bindLong(1, generation)
                    insert.bindBlob(2, entry.item)
                    if (entry.body == null) insert.bindNull(3) else insert.bindBlob(3, entry.body)
                    added[index] = insert.executeUpdateDelete() == 1
                }
            added
        }
    }

    override fun addList(kind: Long, content: Publication): Long = insert(
        "INSERT INTO list (kind, enabled, generation, imported_at, numbers, prefixes, duplicates, invalid, name) " +
            "VALUES (?, 1, ?, ?, ?, ?, ?, ?, ?)",
        listOf<Any>(kind) + content.values(),
    )

    override fun replaceContent(id: Long, content: Publication): Boolean = change(
        "UPDATE list SET generation = ?, imported_at = ?, numbers = ?, prefixes = ?, duplicates = ?, " +
            "invalid = ?, name = ? WHERE id = ?",
        *(content.values() + id).toTypedArray(),
    ) == 1

    override fun setEnabled(id: Long, enabled: Boolean): Boolean =
        change("UPDATE list SET enabled = ? WHERE id = ?", if (enabled) 1L else 0L, id) == 1

    override fun removeList(id: Long): Boolean = change("DELETE FROM list WHERE id = ?", id) == 1

    override fun find(items: List<ByteArray>): List<Hit> {
        if (items.isEmpty()) return emptyList()
        return query(findSql(items.size), items) { Hit(storedList(), StoredEntry(blob("item"), optional("body"))) }
    }

    private fun Cursor.optional(column: String): ByteArray? {
        val index = getColumnIndexOrThrow(column)
        return if (isNull(index)) null else getBlob(index)
    }

    /** How SQLite means to run [find], for the tests. */
    fun findPlan(items: Int): List<String> = db.rawQuery("EXPLAIN QUERY PLAN " + findSql(items), null).use { cursor ->
        buildList { while (cursor.moveToNext()) add(cursor.getString(cursor.getColumnIndexOrThrow("detail"))) }
    }

    override fun leftovers(): List<Long> =
        query("SELECT id FROM generation WHERE id NOT IN (SELECT generation FROM list) ORDER BY id") { long("id") }

    override fun deleteEntries(generation: Long, most: Int): Int = change(
        "DELETE FROM entry WHERE generation = ? AND item IN " +
            "(SELECT item FROM entry WHERE generation = ? LIMIT ?)",
        generation,
        generation,
        most.toLong(),
    )

    override fun deleteGeneration(generation: Long) {
        change("DELETE FROM generation WHERE id = ?", generation)
    }

    override fun close() = helper.close()

    companion object {
        /** Opens [name] in the app's private storage. */
        fun open(context: Context, name: String): SqliteListTables {
            val helper = ListsHelper(context.applicationContext, name)
            return try {
                SqliteListTables(helper, helper.writableDatabase)
            } catch (e: Exception) {
                helper.close()
                throw e
            }
        }
    }
}
