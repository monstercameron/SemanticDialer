// The phone's contacts, emergency numbers, call history and saved values.

package dev.smartdialer.platform.telecom.screening

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CallLog.Calls
import android.provider.ContactsContract.PhoneLookup
import android.telephony.TelephonyManager
import dev.smartdialer.domain.rules.ContactStatus
import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.platform.telecom.KeyValueStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.time.Instant

/** More calls than this in the time rules look at are not read. */
private const val MOST_CALLS = 500

private fun Context.has(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

/** Android's own matching of numbers to contacts, the work profile's included. */
internal class AndroidContactCheck(private val context: Context, private val io: CoroutineDispatcher) : ContactCheck {
    override suspend fun check(number: PhoneNumber): ContactStatus = withContext(io) {
        // Without the permission a search can come back empty, which would read as "no contact".
        if (!context.has(Manifest.permission.READ_CONTACTS)) return@withContext ContactStatus.Unknown
        try {
            val address = Uri.withAppendedPath(PhoneLookup.ENTERPRISE_CONTENT_FILTER_URI, Uri.encode(number.raw))
            context.contentResolver.query(address, arrayOf(PhoneLookup.DISPLAY_NAME), null, null, null)
                ?.use { if (it.count > 0) ContactStatus.Contact else ContactStatus.NotContact }
                ?: ContactStatus.Unknown
        } catch (_: Exception) {
            ContactStatus.Unknown
        }
    }
}

internal class AndroidEmergencyNumbers(private val context: Context) : EmergencyNumbers {
    override fun isEmergency(number: PhoneNumber): Boolean =
        checkNotNull(context.getSystemService(TelephonyManager::class.java)).isEmergencyNumber(number.raw)
}

internal class AndroidRecentCalls(private val context: Context, private val io: CoroutineDispatcher) : RecentCalls {
    override suspend fun since(since: Instant): List<CallEntry> = withContext(io) {
        if (!context.has(Manifest.permission.READ_CALL_LOG)) throw SecurityException("No call history access.")
        val address = Calls.CONTENT_URI.buildUpon()
            .appendQueryParameter(Calls.LIMIT_PARAM_KEY, MOST_CALLS.toString())
            .build()
        val cursor = context.contentResolver.query(
            address,
            arrayOf(Calls._ID, Calls.NUMBER, Calls.NUMBER_PRESENTATION, Calls.TYPE, Calls.DATE),
            "${Calls.DATE} >= ?",
            arrayOf(since.toEpochMilli().toString()),
            "${Calls.DATE} DESC",
        )
        checkNotNull(cursor) { "The call history did not answer." }.use {
            buildList {
                while (it.moveToNext()) {
                    add(callEntry(it.getLong(0), it.getString(1), it.getInt(2), it.getInt(3), it.getLong(4)))
                }
            }
        }
    }
}

/** A row of the call history, as far as the rules look at it. */
internal fun callEntry(row: Long, number: String?, presentation: Int, type: Int, startedAt: Long): CallEntry {
    val shown = number?.takeIf { presentation == Calls.PRESENTATION_ALLOWED && it.isNotBlank() }
    return CallEntry(
        id = CallId("log:$row"),
        party = if (shown == null) Party.Hidden else Party.Known(PhoneNumber(shown)),
        // The rules only tell calls the user made from calls that came in.
        kind = if (type == Calls.OUTGOING_TYPE) CallKind.Outgoing else CallKind.Incoming,
        startedAt = Instant.ofEpochMilli(startedAt),
    )
}

/** App-private preferences. They hold no numbers or names. */
internal class PreferencesStore(private val context: Context, private val name: String) : KeyValueStore {
    private val preferences by lazy { context.getSharedPreferences(name, Context.MODE_PRIVATE) }

    override fun read(key: String): String? = preferences.getString(key, null)

    override fun write(key: String, value: String) = preferences.edit().putString(key, value).apply()
}
