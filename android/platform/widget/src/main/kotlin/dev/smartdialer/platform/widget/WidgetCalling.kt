// What a widget needs of calling. It places no call itself: the app does, the way its keypad does.

package dev.smartdialer.platform.widget

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.telecom.PhoneAccount
import android.telecom.TelecomManager
import dev.smartdialer.domain.telecom.PlaceBlocker
import dev.smartdialer.domain.telecom.PlaceResult
import dev.smartdialer.model.PhoneNumber

// Numbers are never written to the log.
internal const val TAG = "SmartDialerWidget"

/** An address built from parts, so that # is not read as the start of a fragment. */
internal fun telAddress(number: String): Uri = Uri.fromParts(PhoneAccount.SCHEME_TEL, number, null)

/**
 * Implemented by the application, so that a widget's call keeps the emergency number rules and goes
 * out with the SIM saved for who is called.
 */
interface WidgetCallOwner {
    /**
     * Calls [number]. [done] is told on the main thread what came of it, and whether the saved SIM
     * could not be learned, which left the choice to the phone. False, with nothing done, while
     * the same number is still being called.
     */
    fun callFromWidget(number: PhoneNumber, done: (result: PlaceResult, simUnknown: Boolean) -> Unit): Boolean
}

/** Why the app may not place calls now, or null when it may. */
internal fun callBlocker(context: Context): PlaceBlocker? = when {
    context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage != context.packageName ->
        PlaceBlocker.NotDefaultDialer

    context.checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED ->
        PlaceBlocker.NoPhonePermission

    else -> null
}
