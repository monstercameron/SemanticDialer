package dev.smartdialer.androiddata.voicemail

import android.Manifest
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.provider.VoicemailContract
import android.provider.VoicemailContract.Status
import android.provider.VoicemailContract.Voicemails
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import dev.smartdialer.androiddata.DataResult
import dev.smartdialer.androiddata.UnavailableReason
import dev.smartdialer.androiddata.WriteResult
import dev.smartdialer.androiddata.provider.Row
import dev.smartdialer.domain.voicemail.VoicemailBlock

/** The address of one voicemail, which is also the address of its sound. */
internal fun voicemailUri(rowId: Long): Uri = ContentUris.withAppendedId(Voicemails.CONTENT_URI, rowId)

/** [VoicemailGateway] over this phone's voicemail provider. */
internal class AndroidVoicemailGateway(private val context: Context) : VoicemailGateway {
    private val resolver get() = context.contentResolver

    // The provider lets the default phone app in by its name, and others only with a permission
    // that Android gives to system apps.
    override fun blocker(write: Boolean): VoicemailBlock? {
        val allowed = isDefaultPhoneApp() ||
            context.checkSelfPermission(permission(write)) == PackageManager.PERMISSION_GRANTED
        return if (allowed) null else VoicemailBlock.NotDefaultPhoneApp
    }

    override fun voicemails(rowId: Long?, limit: Int, before: VoicemailPosition?): DataResult<List<VoicemailRow>> {
        val address = if (rowId == null) Voicemails.CONTENT_URI else voicemailUri(rowId)
        val date = Voicemails.DATE
        val id = Voicemails._ID
        val selection = when {
            before == null -> null
            before.date == null -> "$date IS NULL AND $id < ?"
            else -> "($date < ? OR ($date = ? AND $id < ?) OR $date IS NULL)"
        }
        val args = before?.let { listOfNotNull(it.date, it.date, it.rowId).map(Long::toString).toTypedArray() }
        // The provider is strict about the sort order, so the limit is applied while reading.
        return read(address, VOICEMAIL_COLUMNS, "$date DESC, $id DESC", limit, ::voicemailRow, selection, args)
    }

    override fun <T : Any> statuses(map: (Row) -> T?): DataResult<List<T>> =
        read(Status.CONTENT_URI, STATUS_COLUMNS, null, MAX_STATUSES, map)

    private fun <T : Any> read(
        address: Uri,
        columns: Array<String>,
        sort: String?,
        limit: Int,
        map: (Row) -> T?,
        selection: String? = null,
        args: Array<String>? = null,
    ): DataResult<List<T>> {
        if (blocker() != null) return DataResult.Unavailable(missing(write = false))
        return try {
            resolver.query(address, columns, selection, args, sort)?.use { rows ->
                val row = CursorRow(rows)
                val found = mutableListOf<T>()
                var seen = 0
                while (seen < limit && rows.moveToNext()) {
                    seen++
                    map(row)?.let(found::add)
                }
                DataResult.Ready(found)
            } ?: DataResult.Unavailable(UnavailableReason.ProviderFailed)
        } catch (denied: SecurityException) {
            DataResult.Unavailable(missing(write = false))
        } catch (failed: RuntimeException) {
            DataResult.Unavailable(UnavailableReason.ProviderFailed)
        }
    }

    // The provider takes updates of one voicemail at a time. It marks the change as not yet
    // synced by itself, which is how the source learns of it.
    override fun markRead(rowId: Long): WriteResult = write {
        val values = ContentValues().apply { put(Voicemails.IS_READ, 1) }
        resolver.update(voicemailUri(rowId), values, null, null)
    }

    // From an app that is not the source, the provider only flags the row; the source removes it.
    override fun delete(rowId: Long): WriteResult = write { resolver.delete(voicemailUri(rowId), null, null) }

    private inline fun write(change: () -> Int): WriteResult {
        if (blocker(write = true) != null) return WriteResult.Unavailable(missing(write = true))
        return try {
            WriteResult.Done(change())
        } catch (denied: SecurityException) {
            WriteResult.Unavailable(missing(write = true))
        } catch (failed: RuntimeException) {
            WriteResult.Unavailable(UnavailableReason.ProviderFailed)
        }
    }

    @SuppressLint("MissingPermission")
    override fun visualVoicemailPackages(): Set<String>? = try {
        val telephony = context.getSystemService(TelephonyManager::class.java)
        val telecom = context.getSystemService(TelecomManager::class.java)
        if (telephony == null || telecom == null) {
            null
        } else {
            val perSim = telecom.callCapablePhoneAccounts.mapNotNull(telephony::createForPhoneAccountHandle)
            (perSim + telephony).mapNotNull { it.visualVoicemailPackageName?.takeIf(String::isNotEmpty) }.toSet()
        }
    } catch (denied: SecurityException) {
        null
    } catch (unsupported: RuntimeException) {
        null
    }

    override fun requestContent(rowId: Long, sourcePackage: String): Boolean {
        val uri = ContentUris.withAppendedId(Voicemails.buildSourceUri(sourcePackage), rowId)
        val base = Intent(VoicemailContract.ACTION_FETCH_VOICEMAIL)
            .setDataAndType(uri, Voicemails.ITEM_TYPE)
            .setPackage(sourcePackage)
        return sendExplicitOrImplicit(base)
    }

    override fun requestSync(sourcePackage: String): Boolean {
        val base = Intent(VoicemailContract.ACTION_SYNC_VOICEMAIL).setPackage(sourcePackage)
        return sendExplicitOrImplicit(base)
    }

    /**
     * Resolves static manifest receivers (such as Google Fi's VoicemailDownloadReceiver) and sends
     * explicit component broadcasts so Android 14+ background broadcast restrictions do not drop them.
     */
    private fun sendExplicitOrImplicit(base: Intent): Boolean {
        val receivers = try {
            context.packageManager.queryBroadcastReceivers(base, 0)
        } catch (_: RuntimeException) {
            emptyList()
        }
        if (receivers.isNotEmpty()) {
            return receivers.map { info ->
                val explicit = Intent(base)
                    .setComponent(ComponentName(info.activityInfo.packageName, info.activityInfo.name))
                    .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                send(explicit)
            }.any { it }
        }
        return send(base.addFlags(Intent.FLAG_RECEIVER_FOREGROUND))
    }

    private fun send(request: Intent): Boolean = try {
        context.sendBroadcast(request)
        true
    } catch (refused: RuntimeException) {
        false
    }

    override fun observe(onChange: () -> Unit): AutoCloseable? {
        if (blocker() != null) return null
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) = onChange()
        }
        // Voicemails and the sources' reports are both below the provider's root.
        val root = Uri.parse("content://${VoicemailContract.AUTHORITY}")
        return try {
            resolver.registerContentObserver(root, true, observer)
            AutoCloseable { resolver.unregisterContentObserver(observer) }
        } catch (refused: RuntimeException) {
            null
        }
    }

    private fun isDefaultPhoneApp(): Boolean = try {
        context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage == context.packageName
    } catch (unsupported: RuntimeException) {
        false
    }

    private fun permission(write: Boolean): String =
        if (write) Manifest.permission.WRITE_VOICEMAIL else Manifest.permission.READ_VOICEMAIL

    private fun missing(write: Boolean) = UnavailableReason.PermissionMissing(permission(write))

    private class CursorRow(private val cursor: Cursor) : Row {
        override fun text(column: String): String? = index(column)?.let(cursor::getString)

        override fun number(column: String): Long? = index(column)?.let(cursor::getLong)

        private fun index(column: String): Int? = cursor.getColumnIndex(column).takeIf { it >= 0 && !cursor.isNull(it) }
    }
}
