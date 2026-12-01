// What another app, or a link on a web page, asks the keypad to show. Such a request only ever
// fills in the keypad: nothing here, or after it, places a call.

package dev.smartdialer

import android.content.Intent

private const val TEL = "tel"

/** The characters of a number that the keypad takes. */
private const val DIALABLE = "0123456789*#+"

/**
 * Whether an intent with this [action] and data [scheme] is a dial request: any request to dial,
 * or one to view a `tel:` address, which is what a link sends.
 */
internal fun isDialRequest(action: String?, scheme: String?): Boolean =
    action == Intent.ACTION_DIAL || (action == Intent.ACTION_VIEW && scheme == TEL)

/**
 * The number to put on the keypad from a dial request's data, given as its [scheme] and decoded
 * [schemeSpecificPart]. Empty when there is none. It comes from outside the app, so everything
 * but the digits, `*`, `#` and `+` is dropped.
 */
internal fun dialRequestNumber(scheme: String?, schemeSpecificPart: String?): String {
    if (scheme != TEL) return ""
    return schemeSpecificPart.orEmpty()
        // Pauses and extensions are not dialable here, so only the number itself is kept.
        .substringBefore(';').substringBefore(',')
        .filter { it in DIALABLE }
}
