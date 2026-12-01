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

/** The calls read in one query. */
private const val MOST_CALLS = 500

/** More calls than this in the time rules look at are too many to be sure about. */
private const val MOST_CALLS_IN_ALL = 5000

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
    /**
     * Every call since [since], read a page at a time so that none is left out (the interface promises
     * every call, and an emergency call hidden behind newer ones must not be missed). A history
     * longer than [MOST_CALLS_IN_ALL] in the time asked about is too long to be sure about, so it is
     * reported as unreadable, which every caller treats cautiously.
     */
    override suspend fun since(since: Instant): List<CallEntry> = withContext(io) {
        if (!context.has(Manifest.permission.READ_CALL_LOG)) throw SecurityException("No call history access.")
        val all = ArrayList<CallEntry>()
        var offset = 0
        while (true) {
            val page = page(since, offset)
            all += page
            if (page.size < MOST_CALLS) break
            offset += MOST_CALLS
            check(offset < MOST_CALLS_IN_ALL) { "The call history is too long to be sure about." }
        }
        all
    }

    private fun page(since: Instant, offset: Int): List<CallEntry> {
        val address = Calls.CONTENT_URI.buildUpon()
            .appendQueryParameter(Calls.LIMIT_PARAM_KEY, MOST_CALLS.toString())
            .appendQueryParameter(Calls.OFFSET_PARAM_KEY, offset.toString())
            .build()
        val cursor = context.contentResolver.query(
            address,
            arrayOf(Calls._ID, Calls.NUMBER, Calls.NUMBER_PRESENTATION, Calls.TYPE, Calls.DATE),
            "${Calls.DATE} >= ?",
            arrayOf(since.toEpochMilli().toString()),
            "${Calls.DATE} DESC",
        )
        return checkNotNull(cursor) { "The call history did not answer." }.use {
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
