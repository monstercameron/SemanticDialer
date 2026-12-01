// Placing a call a widget was tapped for, the same way the app places its calls.

package dev.smartdialer.platform.widget

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.telecom.PhoneAccount
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import android.util.Log
import dev.smartdialer.domain.telecom.EmergencyNumbers
import dev.smartdialer.domain.telecom.OutgoingCallRouter
import dev.smartdialer.domain.telecom.OutgoingCallSystem
import dev.smartdialer.domain.telecom.PlaceBlocker
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.SimId
import dev.smartdialer.platform.telecom.CallModuleOwner

// Numbers are never written to the log.
internal const val TAG = "SmartDialerWidget"

/** An address built from parts, so that # is not read as the start of a fragment. */
internal fun telAddress(number: String): Uri = Uri.fromParts(PhoneAccount.SCHEME_TEL, number, null)

internal fun widgetCallRouter(context: Context): OutgoingCallRouter = OutgoingCallRouter(
    WidgetPhone(context),
    EmergencyNumbers { number ->
        checkNotNull(context.getSystemService(TelephonyManager::class.java)).isEmergencyNumber(number.raw)
    },
)

/** [OutgoingCallSystem] on a real device. No SIM is chosen here: Android uses its own choice. */
internal class WidgetPhone(private val context: Context) : OutgoingCallSystem {
    private val telecom = context.getSystemService(TelecomManager::class.java)

    override fun blocker(): PlaceBlocker? = when {
        telecom?.defaultDialerPackage != context.packageName -> PlaceBlocker.NotDefaultDialer

        context.checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED ->
            PlaceBlocker.NoPhonePermission

        else -> null
    }

    override fun sims(): Set<SimId> = emptySet()

    override fun request(number: PhoneNumber, sim: SimId?): Boolean = placed(number).also { noteDialing(number) }

    @SuppressLint("MissingPermission")
    private fun placed(number: PhoneNumber): Boolean = try {
        checkNotNull(telecom).placeCall(telAddress(number.raw), Bundle())
        true
    } catch (refused: RuntimeException) {
        Log.w(TAG, "Android refused a call: ${refused.javaClass.simpleName}")
        false
    }

    override fun openSystemDialer(number: PhoneNumber): Boolean {
        val dial = Intent(Intent.ACTION_DIAL, telAddress(number.raw))
        val preloaded = telecom?.systemDialerPackage?.takeIf { it != context.packageName }
        val opened = (preloaded != null && start(Intent(dial).setPackage(preloaded))) || start(anyOtherDialer(dial))
        noteDialing(number)
        return opened
    }

    /** Any other app that dials, but not this one, which could only send the number round again. */
    private fun anyOtherDialer(dial: Intent): Intent {
        val own = context.packageManager
            .queryIntentActivities(Intent(dial).setPackage(context.packageName), PackageManager.ResolveInfoFlags.of(0))
            .map { ComponentName(it.activityInfo.packageName, it.activityInfo.name) }
        return Intent.createChooser(dial, null).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, own.toTypedArray())
    }

    /**
     * Tells screening of a number being called, so that a call back after an emergency call is never
     * blocked or silenced. It comes after the request, so it cannot delay a call, and nothing it
     * throws reaches the caller.
     */
    @Suppress("TooGenericExceptionCaught")
    private fun noteDialing(number: PhoneNumber) {
        try {
            (context.applicationContext as? CallModuleOwner)?.callModule?.noteDialing(number)
        } catch (failed: Exception) {
            Log.w(TAG, "A call could not be noted: ${failed.javaClass.simpleName}")
        }
    }

    private fun start(intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (missing: ActivityNotFoundException) {
        false
    } catch (refused: SecurityException) {
        false
    }
}
