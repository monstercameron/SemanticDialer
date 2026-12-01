package dev.smartdialer.phone

import android.annotation.SuppressLint
import android.content.Context
import android.telecom.Call
import android.telecom.PhoneAccountHandle
import android.telecom.PhoneAccountSuggestion
import android.telecom.TelecomManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.os.BundleCompat
import dev.smartdialer.R
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle

/**
 * The accounts to offer, best first: Android's suggestions, then the others it named for this call.
 * When it named none, every account that can place calls.
 */
internal fun <T> accountChoices(suggested: List<T>, available: List<T>, allAccounts: () -> List<T>): List<T> =
    (suggested + available).ifEmpty(allAccounts).distinct()

/** Asks which SIM a waiting call should use. The call stays waiting until one is chosen. */
@Composable
internal fun SimChoice(current: LiveCall, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val details = current.details
    val accounts = remember(details) { readAccounts(context, details) }
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
            .wrapContentWidth(Alignment.CenterHorizontally)
            .widthIn(max = 480.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        Text(
            stringResource(R.string.sim_choice_title),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center,
        )
        Text(current.caller, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        accounts.forEachIndexed { index, account ->
            ActionButton(
                account.label ?: stringResource(R.string.sim_choice_unnamed, index + 1),
                // False: the choice is for this call only and changes no setting.
                onClick = { current.call.phoneAccountSelected(account.handle, false) },
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Rounded.SimCard,
                size = ActionSize.Medium,
            )
        }
        if (accounts.isEmpty()) {
            Text(stringResource(R.string.sim_choice_none), textAlign = TextAlign.Center)
        }
        ActionButton(
            stringResource(R.string.sim_choice_cancel),
            onClick = { current.call.disconnect() },
            modifier = Modifier.fillMaxWidth(),
            icon = Icons.Rounded.CallEnd,
            style = ActionStyle.End,
            size = ActionSize.Medium,
        )
    }
}

private class SimAccount(val handle: PhoneAccountHandle, val label: String?)

private fun readAccounts(context: Context, details: Call.Details): List<SimAccount> {
    val telecom = context.getSystemService(TelecomManager::class.java)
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
    return accountChoices(suggested, available) { callCapableAccounts(telecom) }
        .map { SimAccount(it, accountLabel(telecom, it)) }
}

@SuppressLint("MissingPermission")
private fun callCapableAccounts(telecom: TelecomManager?): List<PhoneAccountHandle> = try {
    telecom?.callCapablePhoneAccounts.orEmpty()
} catch (refused: SecurityException) {
    emptyList()
}

@SuppressLint("MissingPermission")
private fun accountLabel(telecom: TelecomManager?, handle: PhoneAccountHandle): String? = try {
    telecom?.getPhoneAccount(handle)?.label?.toString()?.takeIf { it.isNotBlank() }
} catch (refused: SecurityException) {
    null
}
