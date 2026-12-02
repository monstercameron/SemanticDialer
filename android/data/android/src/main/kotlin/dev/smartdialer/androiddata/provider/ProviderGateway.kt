// The whole of this module's view of Android's content providers. Queries are plain data and rows
// are read by column name, so building and mapping are tested on the computer.

package dev.smartdialer.androiddata.provider

import android.provider.ContactsContract.CommonDataKinds.Photo
import android.provider.ContactsContract.Data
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

    /** Adds a photo row, binds its ownership to its new id and checks it before committing. */
    data class AddPortraitPhoto(val key: PortraitPhotoKey, val picture: ByteArray, val operation: String? = null) :
        ContactChange {
        val values: Map<String, Any>
            get() = mapOf(
                PORTRAIT_PHOTO_TAG to key.tag,
                Photo.PHOTO to picture,
                Data.IS_PRIMARY to 1,
                Data.IS_SUPER_PRIMARY to 1,
            ) + operation?.let { mapOf(PORTRAIT_PHOTO_OPERATION to it) }.orEmpty()
    }

    /** Deletes only the same unchanged row, even if Contacts changed since we read it. */
    data class RemovePortraitPhoto(val rowId: Long, val key: PortraitPhotoKey) : ContactChange

    /** Shows two raw contacts as one contact. */
    data class Join(val first: Long, val second: Long) : ContactChange
}

/** Identifies a freshly written portrait photo in a particular aggregate and raw contact. */
internal data class PortraitPhotoKey(val contact: Long, val rawContact: Long, val tag: String)

// AOSP rewrites DATA14 (PHOTO_FILE_ID) while processing the photo. Use an unassigned photo column.
internal const val PORTRAIT_PHOTO_TAG = Data.DATA12
internal const val PORTRAIT_PHOTO_OPERATION = Data.DATA11

// AOSP starts a row at version 0. The primary and super-primary updates during insertion and
// our ownership back-reference each increment it. Assert this before committing a new photo.
internal const val PORTRAIT_PHOTO_VERSION = 3L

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

/**
 * Rows asked for at once when everything a query selects is wanted. It bounds what one answer from the
 * provider holds, not how much is read in all.
 */
internal const val PAGE_ROWS = 2_000

/**
 * Every row [query] selects, [ProviderQuery.limit] rows at a time, in the order of the number column
 * [id]. Each page starts after the last row of the one before: the contacts provider knows no offset.
 * Nothing is left out; a failure on any page, or a provider that does not move on, fails the whole.
 */
internal fun <T : Any> ProviderGateway.readEvery(
    query: ProviderQuery,
    id: String,
    map: (Row) -> T?,
): DataResult<List<T>> {
    val found = ArrayList<T>()
    var last: Long? = null
    while (true) {
        // A number read from the provider, so it is safe to write into the selection.
        val selection = listOfNotNull(query.selection, last?.let { "$id > $it" }).joinToString(" AND ")
        val next = query.copy(selection = selection.ifEmpty { null }, sort = id)
        // Every row is counted, also one that [map] passes over, to know whether there are more.
        val page = when (val read = read(next) { row -> row.number(id)?.let { it to map(row) } }) {
            is DataResult.Ready -> read.value
            is DataResult.Unavailable -> return read
        }
        page.forEach { (_, item) -> if (item != null) found.add(item) }
        if (page.size < query.limit) return DataResult.Ready(found)
        val end = page.last().first
        if (last != null && end <= last) return DataResult.Unavailable(UnavailableReason.ProviderFailed)
        last = end
    }
}

/** The most values put into one `IN (…)`, well below what SQLite accepts. */
internal const val SELECTION_CHUNK = 500

/** `column IN (?,?,…)` for [count] values. */
internal fun inClause(column: String, count: Int): String = "$column IN (${List(count) { "?" }.joinToString(",")})"
