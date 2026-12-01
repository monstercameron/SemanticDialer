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
import dev.smartdialer.MainActivity
import dev.smartdialer.R
import dev.smartdialer.domain.telecom.OutgoingCallRouter
import dev.smartdialer.domain.telecom.PlaceBlocker
import dev.smartdialer.domain.telecom.PlaceResult
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.platform.telecom.CallModuleOwner
import dev.smartdialer.telecom.AndroidPhoneSystem

// Numbers are never written to the log.
private const val TAG = "SmartDialerDial"

/** What became of a request to call a number back. */
internal sealed interface DialAnswer {
    /** The call is on its way. */
    data object Placed : DialAnswer

    /** Nothing more to do here. [message], if there is one, says why the call did not go out. */
    data class Stayed(val message: String? = null) : DialAnswer

    /** Calls cannot be placed by this app; [reason] says why. */
    data class Blocked(val reason: String) : DialAnswer
}

/**
 * Places real calls for the app's own parts, such as a missed call's "Call back", when this app is
 * allowed to. Pages never use it: they call through the telecom gateway of their own data, so that a
 * sample page cannot reach the phone.
 */
internal class AndroidDialer(private val context: Context) {
    private val system = AndroidPhoneSystem(context)
    private val router = OutgoingCallRouter(system) { number ->
        checkNotNull(context.getSystemService(TelephonyManager::class.java)).isEmergencyNumber(number.raw)
    }

    /** Why calls cannot be placed, in words for the user, or null when they can. */
    fun blockedReason(): String? = system.blocker()?.let(::reason)

    fun call(number: String): DialAnswer = when (val result = router.place(PhoneNumber(number))) {
        is PlaceResult.Placed -> DialAnswer.Placed
        PlaceResult.HandedToSystemDialer -> DialAnswer.Stayed()
        is PlaceResult.NotAllowed -> DialAnswer.Blocked(reason(result.blocker))
        is PlaceResult.Failed -> DialAnswer.Stayed(context.getString(R.string.call_failed))
    }

    private fun reason(blocker: PlaceBlocker): String = context.getString(
        when (blocker) {
            PlaceBlocker.NotDefaultDialer -> R.string.preview_not_default
            PlaceBlocker.NoPhonePermission -> R.string.preview_no_permission
        },
    )
}

/** The calls to Android that placing a call needs. */
internal class AndroidCallSystem(
    private val context: Context,
    /** Takes each call in place of Telecom. Only tests give one. */
    private val instead: ((Uri, Bundle) -> Unit)? = null,
) {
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
