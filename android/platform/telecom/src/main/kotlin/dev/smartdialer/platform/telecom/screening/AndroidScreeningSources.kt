// The phone's contacts, emergency numbers, call history and saved values.

package dev.smartdialer.platform.telecom.screening

import android.Manifest
import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.content.Context
import android.content.pm.PackageManager
import android.database.CrossProcessCursor
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.provider.CallLog.Calls
import android.provider.ContactsContract.PhoneLookup
import android.telecom.PhoneAccountHandle
import android.telephony.CarrierConfigManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import dev.smartdialer.domain.rules.ContactStatus
import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.platform.telecom.KeyValueStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.time.Instant

/** More calls than this in the time rules look at are too many to be sure about. */
private const val MOST_CALLS = 5_000

private fun Context.has(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

@Suppress("DEPRECATION")
private fun Context.canReadCallHistory(): Boolean {
    if (!has(Manifest.permission.READ_CALL_LOG)) return false
    // A soft AppOps denial can look like an empty cursor.
    val mode = getSystemService(AppOpsManager::class.java)
        ?.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_READ_CALL_LOG, applicationInfo.uid, packageName)
    return mode == AppOpsManager.MODE_ALLOWED || mode == AppOpsManager.MODE_DEFAULT
}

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

/** A negative history search can clear a call whose subscription includes emergencies in the log. */
@Suppress("DEPRECATION")
@SuppressLint("MissingPermission")
internal fun emergencyCallsAreLogged(context: Context, account: PhoneAccountHandle?): Boolean {
    if (!context.has(Manifest.permission.READ_PHONE_STATE)) return false
    val carrier = context.getSystemService(CarrierConfigManager::class.java) ?: return false
    val key = CarrierConfigManager.KEY_ALLOW_EMERGENCY_NUMBERS_IN_CALL_LOG_BOOL
    val subscription = if (account != null) {
        val phone = context.getSystemService(TelephonyManager::class.java) ?: return false
        phone.getSubscriptionId(account).takeIf(SubscriptionManager::isUsableSubscriptionId) ?: return false
    } else {
        null
    }
    return historyCoversSubscription(
        subscription = subscription,
        active = {
            context.getSystemService(SubscriptionManager::class.java)
                ?.activeSubscriptionInfoList.orEmpty().map { it.subscriptionId }
        },
    ) {
        val config = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            carrier.getConfigForSubId(it, key)
        } else {
            carrier.getConfigForSubId(it)
        }
        config?.getBoolean(key) == true && CarrierConfigManager.isConfigForIdentifiedCarrier(config)
    }
}

/** Without an account, only a negative result that covers every possible SIM can be trusted. */
internal fun historyCoversSubscription(
    subscription: Int?,
    active: () -> List<Int>,
    logsEmergencies: (Int) -> Boolean,
): Boolean {
    if (subscription != null) return logsEmergencies(subscription)
    val possible = active()
    return possible.isNotEmpty() && possible.all(logsEmergencies)
}

internal class AndroidRecentCalls(private val context: Context, private val io: CoroutineDispatcher) : RecentCalls {
    override suspend fun since(since: Instant): List<CallEntry> = withContext(io) {
        if (!context.canReadCallHistory()) throw SecurityException("No call history access.")
        val address = Calls.CONTENT_URI.buildUpon()
            .appendQueryParameter(Calls.LIMIT_PARAM_KEY, (MOST_CALLS + 1).toString())
            .build()
        // Keep incoming rows for repeat rules and include undated rows whose age is unknown.
        readCallHistory(
            context.contentResolver.query(
                address,
                arrayOf(Calls._ID, Calls.NUMBER, Calls.NUMBER_PRESENTATION, Calls.TYPE, Calls.DATE),
                "${Calls.DATE} >= ? OR ${Calls.DATE} IS NULL OR ${Calls.DATE} <= 0",
                arrayOf(since.toEpochMilli().toString()),
                "${Calls.DATE} DESC, ${Calls._ID} DESC",
            ),
        )
    }
}

/** Require one complete snapshot. A cursor can rerun its query to fill a second window. */
internal suspend fun readCallHistory(cursor: Cursor?): List<CallEntry> =
    checkNotNull(cursor) { "The call history did not answer." }.use {
        val count = it.count
        check(count in 0..MOST_CALLS) { "The call history is too long to be sure about." }
        if (count == 0) return@use emptyList()
        val window = checkNotNull((it as? CrossProcessCursor)?.window) { "The call history has no snapshot." }
        check(window.startPosition == 0 && window.numRows == count) { "The call history snapshot is incomplete." }
        val context = currentCoroutineContext()
        val calls = ArrayList<CallEntry>(count)
        var date = Long.MAX_VALUE
        var id = Long.MAX_VALUE
        for (index in 0 until count) {
            context.ensureActive()
            val row = window.getLong(index, 0)
            val at = window.getLong(index, 4)
            check(
                window.getType(index, 0) == Cursor.FIELD_TYPE_INTEGER &&
                    window.getType(index, 3) == Cursor.FIELD_TYPE_INTEGER &&
                    window.getType(index, 4) == Cursor.FIELD_TYPE_INTEGER && row > 0 && at > 0,
            ) { "An unreadable call history row." }
            check(at < date || (at == date && row < id)) { "The call history order changed." }
            calls += callEntry(row, window.getString(index, 1), window.getInt(index, 2), window.getInt(index, 3), at)
            date = at
            id = row
        }
        calls
    }

/** A row of the call history, as far as the rules look at it. */
internal fun callEntry(row: Long, number: String?, presentation: Int, type: Int, startedAt: Long): CallEntry {
    val shown = number?.takeIf { presentation == Calls.PRESENTATION_ALLOWED && it.isNotBlank() }
    val kind = when (type) {
        Calls.OUTGOING_TYPE -> CallKind.Outgoing
        Calls.INCOMING_TYPE, Calls.ANSWERED_EXTERNALLY_TYPE -> CallKind.Incoming
        Calls.MISSED_TYPE -> CallKind.Missed
        Calls.REJECTED_TYPE -> CallKind.Rejected
        Calls.BLOCKED_TYPE -> CallKind.Blocked
        else -> error("The direction of a call history row is unknown.")
    }
    return CallEntry(
        id = CallId("log:$row"),
        party = if (shown == null) Party.Hidden else Party.Known(PhoneNumber(shown)),
        kind = kind,
        startedAt = Instant.ofEpochMilli(startedAt),
    )
}

/** App-private preferences. They hold no numbers or names. */
internal class PreferencesStore(private val context: Context, private val name: String) : KeyValueStore {
    private val preferences by lazy { context.getSharedPreferences(name, Context.MODE_PRIVATE) }

    override fun read(key: String): String? = preferences.getString(key, null)

    override fun write(key: String, value: String) = preferences.edit().putString(key, value).apply()
}
