package dev.smartdialer.androiddata.sims

import dev.smartdialer.androiddata.DataResult
import dev.smartdialer.androiddata.map
import dev.smartdialer.domain.export.HistoryLine
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.model.Sim
import dev.smartdialer.model.SimId
import kotlinx.coroutines.withContext

/**
 * The id of the account with this component name, written as `package/class`, and account id: the
 * two things Android stores with each call. Null when either is missing.
 */
fun simIdOf(component: String?, accountId: String?): SimId? =
    if (component.isNullOrEmpty() || accountId.isNullOrEmpty()) null else SimId("$component|$accountId")

/** A phone account as Android describes it. */
internal data class PhoneAccountInfo(
    val component: String,
    val accountId: String,
    val label: String?,
    val slot: Int?,
    /** The line's own number, when Android tells it. */
    val number: String? = null,
)

/** Blocks, and does not throw for a missing permission. */
internal fun interface PhoneAccounts {
    fun callCapable(): DataResult<List<PhoneAccountInfo>>
}

internal fun sims(accounts: List<PhoneAccountInfo>): List<Sim> = accounts
    .mapNotNull { account ->
        simIdOf(account.component, account.accountId)?.let { id ->
            Sim(id, account.slot?.takeIf { it >= 0 }, account.label?.takeIf { it.isNotBlank() })
        }
    }
    .distinctBy { it.id }
    // Physical SIMs in order, then the other accounts as Android gave them.
    .sortedBy { it.slot ?: Int.MAX_VALUE }

internal fun lines(accounts: List<PhoneAccountInfo>): List<HistoryLine> = accounts.map {
    HistoryLine(it.component, it.accountId, it.number.orEmpty(), it.label.orEmpty(), it.slot?.takeIf { s -> s >= 0 })
}

/** The SIMs and other accounts that can place calls. */
class SimDirectory internal constructor(private val accounts: PhoneAccounts, private val dispatchers: AppDispatchers) {
    /** The accounts now. Ask again when the screen returns, as SIMs come and go. */
    suspend fun sims(): DataResult<List<Sim>> = withContext(dispatchers.io) {
        accounts.callCapable().map(::sims)
    }

    /** The accounts now, with what a backup needs to find them again on another phone. */
    suspend fun lines(): DataResult<List<HistoryLine>> = withContext(dispatchers.io) {
        accounts.callCapable().map(::lines)
    }
}
