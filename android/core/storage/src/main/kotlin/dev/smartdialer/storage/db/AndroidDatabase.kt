package dev.smartdialer.storage.db

import android.content.Context
import android.database.Cursor
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteCursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper
import android.database.sqlite.SQLiteProgram
import android.util.Log
import dev.smartdialer.storage.LOG_TAG

// The real SQLite. Only the instrumented tests run this.

/** Android's default deletes a damaged database. This keeps the file as it is. */
private val keepDamagedFile = DatabaseErrorHandler {
    Log.e(LOG_TAG, "The real database is damaged. It was left in place.")
}

private class Helper(context: Context, name: String, private val migrations: List<Migration>) :
    SQLiteOpenHelper(context, name, null, migrations.last().version, keepDamagedFile) {
    override fun onConfigure(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(true)
    }

    // Android runs both of these inside a transaction, so an upgrade happens whole or not at all.
    override fun onCreate(db: SQLiteDatabase) = apply(db, from = 0)

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = apply(db, oldVersion)

    /**
     * A newer version of the app may have saved a restriction that this one does not know about, so
     * its database is not opened, and not changed.
     */
    override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int): Unit =
        throw SQLiteException("The database is from a newer version of the app.")

    private fun apply(db: SQLiteDatabase, from: Int) {
        migrations.filter { it.version > from }
            .forEach { migration -> migration.steps.forEach { db.execSQL(SqlText.schema(it)) } }
    }
}

private fun SQLiteProgram.bind(args: List<Any?>) {
    args.forEachIndexed { index, value ->
        val position = index + 1
        when (value) {
            null -> bindNull(position)
            is Long -> bindLong(position, value)
            is String -> bindString(position, value)
            is ByteArray -> bindBlob(position, value)
            else -> error("Cannot bind a ${value.javaClass.simpleName}")
        }
    }
}

private fun Cursor.record(): Record = Record(
    columnNames.indices.associate { index ->
        columnNames[index] to when (getType(index)) {
            Cursor.FIELD_TYPE_NULL -> null
            Cursor.FIELD_TYPE_INTEGER -> getLong(index)
            Cursor.FIELD_TYPE_BLOB -> getBlob(index)
            else -> getString(index)
        }
    },
)

internal class AndroidDatabase private constructor(private val helper: Helper, private val db: SQLiteDatabase) :
    Database {
    override fun select(
        table: String,
        where: Map<String, Any?>,
        order: List<Order>,
        limit: Int?,
        offset: Int,
    ): List<Record> {
        val statement = SqlText.select(table, where, order, limit, offset)
        // The plain query methods bind every value as text, which never equals a blob.
        val typed = SQLiteDatabase.CursorFactory { _, driver, editTable, query ->
            query.bind(statement.args)
            SQLiteCursor(driver, editTable, query)
        }
        return db.rawQueryWithFactory(typed, statement.sql, null, table).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.record()) }
        }
    }

    override fun insert(table: String, values: Map<String, Any?>): Long {
        val statement = SqlText.insert(table, values)
        return db.compileStatement(statement.sql).use {
            it.bind(statement.args)
            it.executeInsert().also { row -> check(row >= 0) { "A row could not be added." } }
        }
    }

    override fun update(table: String, values: Map<String, Any?>, where: Map<String, Any?>): Int =
        change(SqlText.update(table, values, where))

    override fun delete(table: String, where: Map<String, Any?>): Int = change(SqlText.delete(table, where))

    private fun change(statement: Statement): Int = db.compileStatement(statement.sql).use {
        it.bind(statement.args)
        it.executeUpdateDelete()
    }

    override fun <T> transaction(decide: (commit: () -> Unit) -> Unit, block: () -> T): T {
        db.beginTransaction()
        var open = true
        try {
            val result = block()
            decide {
                db.setTransactionSuccessful()
                open = false
                // This is where it reaches the disk.
                db.endTransaction()
            }
            check(!open) { "Nothing was committed." }
            return result
        } finally {
            if (open) db.endTransaction()
        }
    }

    override fun close() = helper.close()

    companion object {
        /** Opens [name] in the app's private storage. */
        fun opener(context: Context, name: String) = DatabaseOpener { migrations ->
            val helper = Helper(context.applicationContext, name, migrations)
            try {
                AndroidDatabase(helper, helper.writableDatabase)
            } catch (e: Exception) {
                helper.close()
                throw e
            }
        }
    }
}
