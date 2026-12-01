package dev.smartdialer.storage.db

// The small door to SQLite. The app uses AndroidDatabase; tests on the computer use one kept in
// memory. Everything above this file is the same in both.

internal enum class ColumnType { Integer, Text, Blob }

internal data class Column(
    val name: String,
    val type: ColumnType,
    val nullable: Boolean = false,
    /** The table whose row id this column holds. */
    val references: String? = null,
    /** Needed for a required column added to a table that already has rows. */
    val default: Long? = null,
)

/**
 * One change to the shape of the database. There is deliberately no step that removes or renames
 * anything, so no upgrade can drop data.
 */
internal sealed interface SchemaStep {
    /** Every table also has `id`, a row number that is never used twice. */
    data class CreateTable(val table: String, val columns: List<Column>) : SchemaStep

    data class CreateIndex(
        val name: String,
        val table: String,
        val columns: List<String>,
        val unique: Boolean = false,
        /** The index covers only rows with `live = 1`. */
        val liveOnly: Boolean = false,
    ) : SchemaStep

    data class AddColumn(val table: String, val column: Column) : SchemaStep
}

/** The steps that bring the database to [version] from the one before it. */
internal data class Migration(val version: Int, val steps: List<SchemaStep>)

internal data class Order(val column: String, val descending: Boolean = false)

/** A condition value: the column lies in one of [spans], given lowest first and apart from each other. */
internal data class Within(val spans: List<LongRange>)

/**
 * A condition value for reading a list that is ordered by the column and then `id`, both
 * descending, a page at a time: the rows after the one with this [value] and [id].
 */
internal data class Before(val value: Long, val id: Long)

/** One row. Values are Long, String, ByteArray or null. */
internal class Record(private val values: Map<String, Any?>) {
    val id: Long get() = long("id")

    fun long(column: String): Long = values.getValue(column) as Long

    fun longOrNull(column: String): Long? = values.getValue(column) as Long?

    fun text(column: String): String = values.getValue(column) as String

    fun blob(column: String): ByteArray = values.getValue(column) as ByteArray
}

/**
 * The few things storage asks of SQLite. A condition holds when every column equals its value; a
 * null value means "is null", a collection means "is one of", and [Within] and [Before] say what
 * they do. Calls block, so they are made off the main thread.
 */
internal interface Database : AutoCloseable {
    fun select(
        table: String,
        where: Map<String, Any?> = emptyMap(),
        order: List<Order> = listOf(Order("id")),
        limit: Int? = null,
        offset: Int = 0,
    ): List<Record>

    /** The new row's id. Throws when a rule of the table is broken. */
    fun insert(table: String, values: Map<String, Any?>): Long

    /** The number of rows changed. */
    fun update(table: String, values: Map<String, Any?>, where: Map<String, Any?>): Int

    /** The number of rows removed. */
    fun delete(table: String, where: Map<String, Any?>): Int

    /** Runs [block] so that all of it is saved or, if it throws, none of it. */
    fun <T> transaction(block: () -> T): T = transaction({ commit -> commit() }, block)

    /**
     * Like [transaction], with [decide] standing round the commit. After all of [block] it is given
     * the commit, and either runs it once or throws, and then none of [block] was ever saved. The
     * decision is thereby part of the one durable write. Only for an outermost transaction.
     */
    fun <T> transaction(decide: (commit: () -> Unit) -> Unit, block: () -> T): T
}

/** Opens the database, applying whichever of [migrations] it has not had. */
internal fun interface DatabaseOpener {
    fun open(migrations: List<Migration>): Database
}
