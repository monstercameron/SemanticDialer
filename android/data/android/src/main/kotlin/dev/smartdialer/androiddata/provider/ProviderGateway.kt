// The whole of this module's view of Android's content providers. Queries are plain data and rows
// are read by column name, so building and mapping are tested on the computer.

package dev.smartdialer.androiddata.provider

import dev.smartdialer.androiddata.DataResult
import dev.smartdialer.androiddata.UnavailableReason
import dev.smartdialer.androiddata.WriteResult

/** What can be asked. [AndroidProviderGateway] turns each into an address. */
internal sealed interface Table {
    /** All contacts. */
    data object Contacts : Table

    /** The contact a lookup key points to now, even when the key has since changed. */
    data class ContactByKey(val lookupKey: String) : Table

    /** One contact's row, for changing it. */
    data class Contact(val rowId: Long) : Table

    /** The phone numbers of contacts. */
    data object Phones : Table

    /** Android's own search for who has [number]. */
    data class PhoneLookup(val number: String) : Table

    /** The call log. */
    data object Calls : Table

    /** The entries each account keeps; one contact may be made of several. */
    data object RawContacts : Table

    /** The names, numbers and other fields of raw contacts. */
    data object Data : Table
}

/** One step of a change to the contacts. A batch of them is saved all together or not at all. */
internal sealed interface ContactChange {
    /** A new contact kept on this phone, in no account. */
    data object NewRawContact : ContactChange

    /** A new field, of the raw contact [rawContact], or of the batch's new one when null. */
    data class AddData(val rawContact: Long?, val mimeType: String, val values: Map<String, Any?>) : ContactChange

    data class ChangeData(val rowId: Long, val values: Map<String, Any?>) : ContactChange

    data class RemoveData(val rowId: Long) : ContactChange

    /** Shows two raw contacts as one contact. */
    data class Join(val first: Long, val second: Long) : ContactChange
}

/** One read. There is no way to ask without a [limit]. */
internal data class ProviderQuery(
    val table: Table,
    val columns: List<String>,
    val limit: Int,
    val offset: Int = 0,
    val selection: String? = null,
    val args: List<String> = emptyList(),
    val sort: String? = null,
)

/** The row a read is at. Both give null for an empty or missing column. */
internal interface Row {
    fun text(column: String): String?

    fun number(column: String): Long?
}

/** Every function blocks, and none throws for a missing permission or an unwilling provider. */
internal interface ProviderGateway {
    /** Why [table] cannot be read, or written when [write], or null when it can. */
    fun blocker(table: Table, write: Boolean = false): UnavailableReason?

    /** At most [ProviderQuery.limit] rows, each as [map] reads it; rows it gives null for are left out. */
    fun <T : Any> read(query: ProviderQuery, map: (Row) -> T?): DataResult<List<T>>

    fun update(
        table: Table,
        values: Map<String, Int>,
        selection: String? = null,
        args: List<String> = emptyList(),
    ): WriteResult

    fun delete(table: Table, selection: String, args: List<String>): WriteResult

    /** Calls [onChange] after each change to [table] until closed, or null when it may not be watched. */
    fun observe(table: Table, onChange: () -> Unit): AutoCloseable?

    /** Makes the [changes] to the contacts. The answer is the id of the new raw contact, if one was made. */
    fun apply(changes: List<ContactChange>): DataResult<Long?>

    /**
     * Writes the vCards of the contacts with these [lookupKeys] to the document at [destination].
     * The answer is how many were written; a contact that cannot be read is passed over. A document
     * that cannot be written fails the whole.
     */
    fun writeVcards(lookupKeys: List<String>, destination: String): DataResult<Int>
}

/** The most values put into one `IN (…)`, well below what SQLite accepts. */
internal const val SELECTION_CHUNK = 500

/** `column IN (?,?,…)` for [count] values. */
internal fun inClause(column: String, count: Int): String = "$column IN (${List(count) { "?" }.joinToString(",")})"
