package dev.smartdialer.phone

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Parcelable
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import android.telephony.TelephonyManager
import android.util.Log
import dev.smartdialer.BuildConfig
import dev.smartdialer.MainActivity
import dev.smartdialer.R
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.platform.telecom.CallModuleOwner

// Numbers are never written to the log.
private const val TAG = "SmartDialerDial"

/**
 * Why this app may not place calls, for the app's own parts. Calls themselves are placed through the
 * telecom gateway, by pages and by [OutsideCalls] alike, so that a sample page cannot reach the phone.
 */
internal class AndroidDialer(private val context: Context) {
    private val system = AndroidCallSystem(context)

    /** Why calls cannot be placed, in words for the user, or null when they can. */
    fun blockedReason(): String? = system.blocker()?.let {
        context.getString(
            when (it) {
                CallBlocker.NotDefaultDialer -> R.string.preview_not_default
                CallBlocker.NoPhonePermission -> R.string.preview_no_permission
            },
        )
    }
}

/** The calls to Android that placing a call needs. */
internal class AndroidCallSystem(
    private val context: Context,
    /** Takes each call in place of Telecom. Only tests give one. */
    private val instead: ((Uri, Bundle) -> Unit)? = null,
) {
    companion object {
        /** Installed tests guard or refuse a request at the last boundary before real Telecom. */
        @Volatile
        internal var beforePlaceForTest: ((Uri, Bundle) -> Unit)? = null
    }

    private val telecom = context.getSystemService(TelecomManager::class.java)

    fun blocker(): CallBlocker? = when {
        telecom?.defaultDialerPackage != context.packageName -> CallBlocker.NotDefaultDialer

        context.checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED ->
            CallBlocker.NoPhonePermission

        else -> null
    }

    /**
     * Asks Android to call [number], exactly as given, with [account] or its own choice. False when
     * it refused. The address is built from parts, so that # is not read as the start of a fragment.
     */
    fun placeOn(number: String, account: PhoneAccountHandle?): Boolean =
        request(Uri.fromParts(PhoneAccount.SCHEME_TEL, number, null), account).also { noteDialing(number) }

    /** [placeOn] asking for video both ways. The caller has checked that the account can. */
    fun placeVideo(number: String, account: PhoneAccountHandle?): Boolean = request(
        Uri.fromParts(PhoneAccount.SCHEME_TEL, number, null),
        account,
        VideoProfile.STATE_BIDIRECTIONAL,
    ).also { noteDialing(number) }

    /** [placeOn] asking for real-time text from the start. The caller has checked the account. */
    fun placeRtt(number: String, account: PhoneAccountHandle?): Boolean = request(
        Uri.fromParts(PhoneAccount.SCHEME_TEL, number, null),
        account,
        rtt = true,
    ).also { noteDialing(number) }

    fun placeVoicemail(account: PhoneAccountHandle? = null): Boolean =
        request(Uri.fromParts(PhoneAccount.SCHEME_VOICEMAIL, "", null), account)

    /** When no account is named, Android uses the default one or asks the call screen to choose. */
    @SuppressLint("MissingPermission")
    private fun request(
        address: Uri,
        account: PhoneAccountHandle?,
        video: Int? = null,
        rtt: Boolean = false,
    ): Boolean = try {
        val extras = bundleOf(callExtras(account, video, rtt))
        if (BuildConfig.DEBUG) beforePlaceForTest?.invoke(address, extras)
        if (instead != null) instead.invoke(address, extras) else checkNotNull(telecom).placeCall(address, extras)
        true
    } catch (refused: RuntimeException) {
        Log.w(TAG, "Android refused a call: ${refused.javaClass.simpleName}")
        false
    }

    private fun bundleOf(values: Map<String, Any>) = Bundle().apply {
        values.forEach { (name, value) ->
            when (value) {
                is Parcelable -> putParcelable(name, value)
                is Int -> putInt(name, value)
                is Boolean -> putBoolean(name, value)
                else -> error("No such extra.")
            }
        }
    }

    /** Hands [number] to the phone app that came with the device. False when none could be opened. */
    fun openSystemDialer(number: String): Boolean = openDialer(number).also { noteDialing(number) }

    /**
     * Tells screening of a number being called, so that a call back after an emergency call is never
     * blocked or silenced. It comes after the request, so it cannot delay a call, and nothing it
     * throws reaches the caller.
     */
    @Suppress("TooGenericExceptionCaught")
    private fun noteDialing(number: String) {
        try {
            (context.applicationContext as? CallModuleOwner)?.callModule?.noteDialing(PhoneNumber(number))
        } catch (failed: Exception) {
            Log.w(TAG, "A call could not be noted: ${failed.javaClass.simpleName}")
        }
    }

    private fun openDialer(number: String): Boolean {
        val dial = Intent(Intent.ACTION_DIAL, Uri.fromParts(PhoneAccount.SCHEME_TEL, number, null))
        val preloaded = telecom?.systemDialerPackage?.takeIf { it != context.packageName }
        if (preloaded != null && start(Intent(dial).setPackage(preloaded))) return true
        // Any other app that dials, but not this one, which could only send the number round again.
        val choice = Intent.createChooser(dial, null).putExtra(
            Intent.EXTRA_EXCLUDE_COMPONENTS,
            arrayOf(ComponentName(context, MainActivity::class.java)),
        )
        return start(choice)
    }

    @SuppressLint("MissingPermission")
    fun voicemailStep(): VoicemailStep<PhoneAccountHandle> = try {
        val telecom = checkNotNull(telecom)
        voicemailStep(
            telecom.getDefaultOutgoingPhoneAccount(PhoneAccount.SCHEME_VOICEMAIL),
            telecom.callCapablePhoneAccounts,
            telecom::getVoiceMailNumber,
        )
    } catch (unreadable: RuntimeException) {
        // The numbers cannot be read, so Android is left to deal with it.
        VoicemailStep.Call
    }

    fun openVoicemailSettings(account: PhoneAccountHandle?): Boolean {
        val settings = Intent(TelephonyManager.ACTION_CONFIGURE_VOICEMAIL)
        if (account != null) settings.putExtra(TelephonyManager.EXTRA_PHONE_ACCOUNT_HANDLE, account)
        return start(settings)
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
