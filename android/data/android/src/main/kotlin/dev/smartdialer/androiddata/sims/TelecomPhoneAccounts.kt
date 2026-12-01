package dev.smartdialer.androiddata.sims

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import dev.smartdialer.androiddata.DataResult
import dev.smartdialer.androiddata.UnavailableReason

/** [PhoneAccounts] from Telecom. */
internal class TelecomPhoneAccounts(private val context: Context) : PhoneAccounts {
    @SuppressLint("MissingPermission")
    override fun callCapable(): DataResult<List<PhoneAccountInfo>> {
        val permission = Manifest.permission.READ_PHONE_STATE
        val missing = DataResult.Unavailable(UnavailableReason.PermissionMissing(permission))
        if (context.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) return missing
        val failed = DataResult.Unavailable(UnavailableReason.ProviderFailed)
        val telecom = context.getSystemService(TelecomManager::class.java) ?: return failed
        return try {
            DataResult.Ready(telecom.callCapablePhoneAccounts.map { describe(telecom, it) })
        } catch (denied: SecurityException) {
            missing
        } catch (unsupported: RuntimeException) {
            failed
        }
    }

    private fun describe(telecom: TelecomManager, handle: PhoneAccountHandle): PhoneAccountInfo {
        val account = orNull { telecom.getPhoneAccount(handle) }
        return PhoneAccountInfo(
            component = handle.componentName.flattenToString(),
            accountId = handle.id,
            label = orNull { account?.label?.toString() },
            slot = orNull { slot(handle) },
            number = orNull {
                (account?.subscriptionAddress ?: account?.address)
                    ?.takeIf { it.scheme == PhoneAccount.SCHEME_TEL }
                    ?.schemeSpecificPart
            },
        )
    }

    @SuppressLint("MissingPermission")
    private fun slot(handle: PhoneAccountHandle): Int? {
        val telephony = context.getSystemService(TelephonyManager::class.java) ?: return null
        // Not a SIM, for example an internet calling account, gives an invalid id.
        val subscription = telephony.getSubscriptionId(handle)
        return SubscriptionManager.getSlotIndex(subscription).takeIf { it >= 0 }
    }

    /** A name or slot that Android will not tell leaves the account usable. */
    private inline fun <T> orNull(read: () -> T?): T? = try {
        read()
    } catch (unreadable: RuntimeException) {
        null
    }
}
