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
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import android.telephony.TelephonyManager
import android.util.Log
import dev.smartdialer.MainActivity
import dev.smartdialer.R
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.platform.telecom.CallModuleOwner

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
    private val system = AndroidCallSystem(context)
    private val calls = OutgoingCalls(system) { number ->
        checkNotNull(context.getSystemService(TelephonyManager::class.java)).isEmergencyNumber(number)
    }

    /** Why calls cannot be placed, in words for the user, or null when they can. */
    fun blockedReason(): String? = system.blocker()?.let(::reason)

    fun call(number: String): DialAnswer = when (val outcome = calls.dial(number)) {
        DialOutcome.Placed -> DialAnswer.Placed
        DialOutcome.SystemDialer -> DialAnswer.Stayed()
        is DialOutcome.Preview -> DialAnswer.Blocked(reason(outcome.blocker))
        DialOutcome.Failed -> DialAnswer.Stayed(context.getString(R.string.call_failed))
    }

    private fun reason(blocker: CallBlocker): String = context.getString(
        when (blocker) {
            CallBlocker.NotDefaultDialer -> R.string.preview_not_default
            CallBlocker.NoPhonePermission -> R.string.preview_no_permission
        },
    )
}

/** [CallSystem] on a real device. */
internal class AndroidCallSystem(private val context: Context) : CallSystem {
    private val telecom = context.getSystemService(TelecomManager::class.java)

    override fun blocker(): CallBlocker? = when {
        telecom?.defaultDialerPackage != context.packageName -> CallBlocker.NotDefaultDialer

        context.checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED ->
            CallBlocker.NoPhonePermission

        else -> null
    }

    // Built from parts, so that # is not read as the start of a fragment.
    override fun place(number: String): Boolean = placeOn(number, null)

    /** [place] with the SIM or other [account] to use. */
    fun placeOn(number: String, account: PhoneAccountHandle?): Boolean =
        request(Uri.fromParts(PhoneAccount.SCHEME_TEL, number, null), account).also { noteDialing(number) }

    /** [placeOn] asking for video both ways. The caller has checked that the account can. */
    fun placeVideo(number: String, account: PhoneAccountHandle?): Boolean = request(
        Uri.fromParts(PhoneAccount.SCHEME_TEL, number, null),
        account,
        VideoProfile.STATE_BIDIRECTIONAL,
    ).also { noteDialing(number) }

    fun placeVoicemail(account: PhoneAccountHandle? = null): Boolean =
        request(Uri.fromParts(PhoneAccount.SCHEME_VOICEMAIL, "", null), account)

    /** When no account is named, Android uses the default one or asks the call screen to choose. */
    @SuppressLint("MissingPermission")
    private fun request(address: Uri, account: PhoneAccountHandle?, video: Int? = null): Boolean = try {
        val extras = Bundle()
        if (account != null) extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, account)
        if (video != null) extras.putInt(TelecomManager.EXTRA_START_CALL_WITH_VIDEO_STATE, video)
        checkNotNull(telecom).placeCall(address, extras)
        true
    } catch (refused: RuntimeException) {
        Log.w(TAG, "Android refused a call: ${refused.javaClass.simpleName}")
        false
    }

    override fun openSystemDialer(number: String): Boolean = openDialer(number).also { noteDialing(number) }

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
