package dev.smartdialer.androiddata.provider

import android.Manifest
import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.OperationApplicationException
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.RemoteException
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Photo
import android.provider.ContactsContract.Data
import dev.smartdialer.androiddata.DataResult
import dev.smartdialer.androiddata.UnavailableReason
import dev.smartdialer.androiddata.WriteResult
import java.io.IOException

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

        Table.RawContacts -> ContactsContract.RawContacts.CONTENT_URI

        Table.Data -> ContactsContract.Data.CONTENT_URI
    }

    override fun apply(changes: List<ContactChange>): DataResult<Long?> {
        blocker(Table.Data, write = true)?.let { return DataResult.Unavailable(it) }
        return try {
            val operations = ArrayList<ContentProviderOperation>()
            var added: Int? = null
            for (change in changes) {
                val position = operations.size
                if (change == ContactChange.NewRawContact) added = position
                operations.add(operation(change, added))
                if (change is ContactChange.AddPortraitPhoto) {
                    operations.add(bindPortraitPhoto(position))
                    operations.add(checkPortraitPhoto(position, change))
                }
            }
            val results = resolver.applyBatch(ContactsContract.AUTHORITY, operations)
            DataResult.Ready(added?.let { ContentUris.parseId(checkNotNull(results[it].uri)) })
        } catch (denied: SecurityException) {
            DataResult.Unavailable(UnavailableReason.PermissionMissing(Manifest.permission.WRITE_CONTACTS))
        } catch (failed: RemoteException) {
            DataResult.Unavailable(UnavailableReason.ProviderFailed)
        } catch (failed: OperationApplicationException) {
            DataResult.Unavailable(UnavailableReason.ProviderFailed)
        } catch (failed: RuntimeException) {
            DataResult.Unavailable(UnavailableReason.ProviderFailed)
        }
    }

    private fun operation(change: ContactChange, added: Int?): ContentProviderOperation = when (change) {
        ContactChange.NewRawContact ->
            ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null)
                .build()

        is ContactChange.AddData -> {
            val insert = ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValues(contentValues(change.values))
                .withValue(ContactsContract.Data.MIMETYPE, change.mimeType)
            val rawContact = change.rawContact
            if (rawContact == null) {
                insert.withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, checkNotNull(added))
            } else {
                insert.withValue(ContactsContract.Data.RAW_CONTACT_ID, rawContact)
            }
            insert.build()
        }

        is ContactChange.ChangeData -> ContentProviderOperation.newUpdate(dataRow(change.rowId))
            .withValues(contentValues(change.values))
            .build()

        is ContactChange.RemoveData -> ContentProviderOperation.newDelete(dataRow(change.rowId)).build()

        is ContactChange.AddPortraitPhoto -> ContentProviderOperation.newInsert(Data.CONTENT_URI)
            .withValues(contentValues(change.values))
            .withValue(Data.RAW_CONTACT_ID, change.key.rawContact)
            .withValue(Data.MIMETYPE, Photo.CONTENT_ITEM_TYPE)
            .build()

        // The item URI's delete path can ignore the caller's selection. Use the collection URI.
        is ContactChange.RemovePortraitPhoto -> ContentProviderOperation.newDelete(Data.CONTENT_URI)
            .withSelection(portraitPhotoSelection, portraitPhotoArgs(change.key, change.rowId))
            .withExpectedCount(1)
            .build()

        is ContactChange.Join ->
            ContentProviderOperation.newUpdate(ContactsContract.AggregationExceptions.CONTENT_URI)
                .withValue(
                    ContactsContract.AggregationExceptions.TYPE,
                    ContactsContract.AggregationExceptions.TYPE_KEEP_TOGETHER,
                )
                .withValue(ContactsContract.AggregationExceptions.RAW_CONTACT_ID1, change.first)
                .withValue(ContactsContract.AggregationExceptions.RAW_CONTACT_ID2, change.second)
                .build()
    }

    // Binding the tag to the assigned id keeps a photo another app copies into a new row safe.
    private fun bindPortraitPhoto(insert: Int) = ContentProviderOperation.newUpdate(Data.CONTENT_URI)
        .withSelection("${Data._ID} = ?", arrayOf("0"))
        .withSelectionBackReference(0, insert)
        .withValueBackReference(Data.DATA13, insert)
        .withExpectedCount(1)
        .build()

    private fun checkPortraitPhoto(insert: Int, photo: ContactChange.AddPortraitPhoto): ContentProviderOperation {
        val selection = "$portraitPhotoSelection AND ${Photo.PHOTO} IS NOT NULL AND ${Data.IS_SUPER_PRIMARY} = 1"
        val args = portraitPhotoArgs(photo.key, 0L)
        val operation = photo.operation
        return ContentProviderOperation.newAssertQuery(Data.CONTENT_URI)
            .withSelection(
                if (operation == null) selection else "$selection AND $PORTRAIT_PHOTO_OPERATION = ?",
                if (operation == null) args else args + operation,
            )
            .withSelectionBackReference(0, insert)
            .withSelectionBackReference(1, insert)
            .withExpectedCount(1)
            .build()
    }

    private val portraitPhotoSelection =
        "${Data._ID} = ? AND ${Data.DATA13} = ? AND ${Data.CONTACT_ID} = ? " +
            "AND ${Data.RAW_CONTACT_ID} = ? AND ${Data.MIMETYPE} = ? " +
            "AND $PORTRAIT_PHOTO_TAG = ? AND ${Data.DATA_VERSION} = ?"

    private fun portraitPhotoArgs(key: PortraitPhotoKey, rowId: Long) = arrayOf(
        rowId.toString(),
        rowId.toString(),
        key.contact.toString(),
        key.rawContact.toString(),
        Photo.CONTENT_ITEM_TYPE,
        key.tag,
        PORTRAIT_PHOTO_VERSION.toString(),
    )

    private fun dataRow(rowId: Long): Uri = ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, rowId)

    private fun contentValues(values: Map<String, Any?>) = ContentValues().apply {
        values.forEach { (column, value) ->
            when (value) {
                null -> putNull(column)
                is Int -> put(column, value)
                is ByteArray -> put(column, value)
                else -> put(column, value.toString())
            }
        }
    }

    override fun writeVcards(lookupKeys: List<String>, destination: String): DataResult<Int> {
        blocker(Table.Contacts)?.let { return DataResult.Unavailable(it) }
        return try {
            // "wt" empties a file that is being written over.
            val out = resolver.openOutputStream(Uri.parse(destination), "wt")
                ?: return DataResult.Unavailable(UnavailableReason.ProviderFailed)
            var written = 0
            out.use { sink ->
                for (key in lookupKeys) {
                    // Read whole first, so that a contact that fails leaves nothing half written.
                    val card = vcard(key) ?: continue
                    sink.write(card)
                    written++
                }
            }
            DataResult.Ready(written)
        } catch (failed: IOException) {
            DataResult.Unavailable(UnavailableReason.ProviderFailed)
        } catch (failed: RuntimeException) {
            DataResult.Unavailable(UnavailableReason.ProviderFailed)
        }
    }

    private fun vcard(lookupKey: String): ByteArray? = try {
        val address = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_VCARD_URI, lookupKey)
        resolver.openAssetFileDescriptor(address, "r")?.use { file -> file.createInputStream().use { it.readBytes() } }
    } catch (gone: IOException) {
        null
    } catch (failed: RuntimeException) {
        null
    }

    private class CursorRow(private val cursor: Cursor) : Row {
        override fun text(column: String): String? = index(column)?.let(cursor::getString)

        override fun number(column: String): Long? = index(column)?.let(cursor::getLong)

        private fun index(column: String): Int? = cursor.getColumnIndex(column).takeIf { it >= 0 && !cursor.isNull(it) }
    }
}
