package dev.smartdialer.androiddata.provider

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.provider.CallLog
import android.provider.ContactsContract
import dev.smartdialer.androiddata.DataResult
import dev.smartdialer.androiddata.UnavailableReason
import dev.smartdialer.androiddata.WriteResult

/** [ProviderGateway] over this phone's contacts and call log. */
internal class AndroidProviderGateway(private val context: Context) : ProviderGateway {
    private val resolver get() = context.contentResolver

    override fun blocker(table: Table, write: Boolean): UnavailableReason? {
        val permission = permission(table, write)
        val granted = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        return if (granted) null else UnavailableReason.PermissionMissing(permission)
    }

    override fun <T : Any> read(query: ProviderQuery, map: (Row) -> T?): DataResult<List<T>> {
        blocker(query.table)?.let { return DataResult.Unavailable(it) }
        return try {
            val address = address(query.table).buildUpon()
                // The contacts and the call log providers both use these two names. A limit in
                // the sort order is refused.
                .appendQueryParameter(CallLog.Calls.LIMIT_PARAM_KEY, query.limit.toString())
            if (query.offset > 0) {
                address.appendQueryParameter(CallLog.Calls.OFFSET_PARAM_KEY, query.offset.toString())
            }
            val cursor = resolver.query(
                address.build(),
                query.columns.toTypedArray(),
                query.selection,
                query.args.toTypedArray().takeIf { it.isNotEmpty() },
                query.sort,
            )
            cursor?.use { rows ->
                val row = CursorRow(rows)
                val found = mutableListOf<T>()
                // Counted here too, in case a provider ignores the limit.
                var seen = 0
                while (seen < query.limit && rows.moveToNext()) {
                    seen++
                    map(row)?.let(found::add)
                }
                DataResult.Ready(found)
            } ?: DataResult.Unavailable(UnavailableReason.ProviderFailed)
        } catch (denied: SecurityException) {
            DataResult.Unavailable(UnavailableReason.PermissionMissing(permission(query.table, write = false)))
        } catch (failed: RuntimeException) {
            DataResult.Unavailable(UnavailableReason.ProviderFailed)
        }
    }

    override fun update(table: Table, values: Map<String, Int>, selection: String?, args: List<String>): WriteResult =
        write(table) {
            val content = ContentValues()
            values.forEach { (column, value) -> content.put(column, value) }
            resolver.update(address(table), content, selection, args.toTypedArray().takeIf { it.isNotEmpty() })
        }

    override fun delete(table: Table, selection: String, args: List<String>): WriteResult =
        write(table) { resolver.delete(address(table), selection, args.toTypedArray()) }

    private inline fun write(table: Table, change: () -> Int): WriteResult {
        blocker(table, write = true)?.let { return WriteResult.Unavailable(it) }
        return try {
            WriteResult.Done(change())
        } catch (denied: SecurityException) {
            WriteResult.Unavailable(UnavailableReason.PermissionMissing(permission(table, write = true)))
        } catch (failed: RuntimeException) {
            WriteResult.Unavailable(UnavailableReason.ProviderFailed)
        }
    }

    override fun observe(table: Table, onChange: () -> Unit): AutoCloseable? {
        if (blocker(table) != null) return null
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) = onChange()
        }
        // Any change to contacts, numbers included, is announced at the provider's root.
        val watched = if (table == Table.Calls) CallLog.Calls.CONTENT_URI else ContactsContract.AUTHORITY_URI
        return try {
            resolver.registerContentObserver(watched, true, observer)
            AutoCloseable { resolver.unregisterContentObserver(observer) }
        } catch (refused: RuntimeException) {
            null
        }
    }

    private fun permission(table: Table, write: Boolean): String = when {
        table == Table.Calls && write -> Manifest.permission.WRITE_CALL_LOG
        table == Table.Calls -> Manifest.permission.READ_CALL_LOG
        write -> Manifest.permission.WRITE_CONTACTS
        else -> Manifest.permission.READ_CONTACTS
    }

    private fun address(table: Table): Uri = when (table) {
        Table.Contacts -> ContactsContract.Contacts.CONTENT_URI

        // A lookup key is already written for use in an address.
        is Table.ContactByKey ->
            Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_LOOKUP_URI, table.lookupKey)

        is Table.Contact -> ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, table.rowId)

        Table.Phones -> ContactsContract.CommonDataKinds.Phone.CONTENT_URI

        is Table.PhoneLookup ->
            ContactsContract.PhoneLookup.CONTENT_FILTER_URI.buildUpon().appendPath(table.number).build()

        Table.Calls -> CallLog.Calls.CONTENT_URI
    }

    private class CursorRow(private val cursor: Cursor) : Row {
        override fun text(column: String): String? = index(column)?.let(cursor::getString)

        override fun number(column: String): Long? = index(column)?.let(cursor::getLong)

        private fun index(column: String): Int? = cursor.getColumnIndex(column).takeIf { it >= 0 && !cursor.isNull(it) }
    }
}
