package dev.smartdialer.phone

import android.telecom.Call
import android.telecom.DisconnectCause
import android.telecom.TelecomManager

// Small decisions about real calls, from the numbers Android reports. Plain functions, so they can
// be tested without a phone. The call screens word everything else themselves (feature:calls).

/** The [number] to show for a call, or null when its [presentation] does not allow showing one. */
internal fun shownNumber(number: String?, presentation: Int): String? =
    number?.takeIf { presentation == TelecomManager.PRESENTATION_ALLOWED && it.isNotBlank() }

/** The index of the call that needs attention first, or null when there is none. */
internal fun frontIndex(states: List<Int>): Int? {
    val order = listOf(
        listOf(Call.STATE_RINGING),
        listOf(Call.STATE_DIALING, Call.STATE_CONNECTING, Call.STATE_SELECT_PHONE_ACCOUNT),
        listOf(Call.STATE_ACTIVE),
        listOf(Call.STATE_HOLDING),
    )
    for (wanted in order) {
        val found = states.indexOfFirst { it in wanted }
        if (found >= 0) return found
    }
    return if (states.isEmpty()) null else 0
}

internal fun isOver(state: Int): Boolean = state == Call.STATE_DISCONNECTING || state == Call.STATE_DISCONNECTED

/**
 * What to say when a call ends because it failed, from Android's reason for it, or null for an
 * ordinary ending or when Android gives no words.
 */
internal fun failureMessage(code: Int, label: CharSequence?, description: CharSequence?): String? {
    val failed = code == DisconnectCause.ERROR || code == DisconnectCause.RESTRICTED ||
        code == DisconnectCause.BUSY
    if (!failed) return null
    return listOfNotNull(description, label).map { it.toString() }.firstOrNull { it.isNotBlank() }
}
