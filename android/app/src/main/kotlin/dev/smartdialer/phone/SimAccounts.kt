package dev.smartdialer.phone

import android.annotation.SuppressLint
import android.content.Context
import android.telecom.Call
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.PhoneAccountSuggestion
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import androidx.core.os.BundleCompat
import dev.smartdialer.androiddata.sims.simIdOf
import dev.smartdialer.model.Sim
import dev.smartdialer.model.SimId

// The accounts a real call can use, for the SIM choice and the SIM's name on the call screens.

/**
 * The accounts to offer, best first: Android's suggestions, then the others it named for this call.
 * When it named none, every account that can place calls.
 */
internal fun <T> accountChoices(suggested: List<T>, available: List<T>, allAccounts: () -> List<T>): List<T> =
    (suggested + available).ifEmpty(allAccounts).distinct()

/** The account a call can use. */
internal class SimAccount(val id: SimId, val handle: PhoneAccountHandle, val label: String?)

/** Reads accounts from Android, remembering what each is called. */
internal class AccountReader(context: Context) {
    private val telecom = context.getSystemService(TelecomManager::class.java)
    private val telephony = context.getSystemService(TelephonyManager::class.java)
    private val subscriptions = HashMap<PhoneAccountHandle, Sim?>()
    private var offered: Pair<Call.Details, List<SimAccount>>? = null

    /** The accounts a call waiting for a SIM offers. */
    fun choices(details: Call.Details): List<SimAccount> {
        offered?.let { (read, accounts) -> if (read === details) return accounts }
        // Which of the two holds the lists is not documented, so both are read.
        val extras = listOfNotNull(details.intentExtras, details.extras)
        val suggested = extras.flatMap {
            BundleCompat.getParcelableArrayList(
                it,
                Call.EXTRA_SUGGESTED_PHONE_ACCOUNTS,
                PhoneAccountSuggestion::class.java,
            ).orEmpty()
        }.map { it.phoneAccountHandle }

        // Superseded by the suggestions, but kept for calls that come without any.
        @Suppress("DEPRECATION")
        val available = extras.flatMap {
            BundleCompat.getParcelableArrayList(it, Call.AVAILABLE_PHONE_ACCOUNTS, PhoneAccountHandle::class.java)
                .orEmpty()
        }
        val accounts = accountChoices(suggested, available, ::callCapable).mapNotNull { handle ->
            idOf(handle)?.let { SimAccount(it, handle, account(handle)?.label?.toString()?.takeIf(String::isNotBlank)) }
        }
        offered = details to accounts
        return accounts
    }

    /** The voice network of the SIM behind [handle], or null for no SIM or a refusal. */
    @SuppressLint("MissingPermission")
    fun voiceNetwork(handle: PhoneAccountHandle): Int? = try {
        telephony?.createForPhoneAccountHandle(handle)?.voiceNetworkType
    } catch (refused: SecurityException) {
        null
    } catch (none: UnsupportedOperationException) {
        null
    }

    /** The calling SIM's name, if Android gives it without any permission; otherwise null. */
    fun subscription(handle: PhoneAccountHandle): Sim? = subscriptions.getOrPut(handle) {
        val sim = account(handle)?.takeIf { it.hasCapabilities(PhoneAccount.CAPABILITY_SIM_SUBSCRIPTION) }
        val label = sim?.label?.toString()?.takeIf { it.isNotBlank() }
        idOf(handle)?.takeIf { label != null }?.let { Sim(it, name = label) }
    }

    /** The account's `PhoneAccount` capability bits, or 0 when Android does not give the account. */
    fun capabilities(handle: PhoneAccountHandle): Int = account(handle)?.capabilities ?: 0

    private fun idOf(handle: PhoneAccountHandle): SimId? = simIdOf(handle.componentName.flattenToString(), handle.id)

    @SuppressLint("MissingPermission")
    private fun callCapable(): List<PhoneAccountHandle> = try {
        telecom?.callCapablePhoneAccounts.orEmpty()
    } catch (refused: SecurityException) {
        emptyList()
    }

    @SuppressLint("MissingPermission")
    private fun account(handle: PhoneAccountHandle): PhoneAccount? = try {
        telecom?.getPhoneAccount(handle)
    } catch (refused: SecurityException) {
        null
    }
}
