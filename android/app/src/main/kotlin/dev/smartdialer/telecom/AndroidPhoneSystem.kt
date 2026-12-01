package dev.smartdialer.telecom

import android.annotation.SuppressLint
import android.content.Context
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import dev.smartdialer.androiddata.sims.simIdOf
import dev.smartdialer.domain.telecom.PlaceBlocker
import dev.smartdialer.domain.telecom.VoicemailResult
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.SimId
import dev.smartdialer.phone.AndroidCallSystem
import dev.smartdialer.phone.CallBlocker
import dev.smartdialer.phone.VoicemailStep

/** [PhoneSystem] over the calls to Android that `phone/` already makes. */
internal class AndroidPhoneSystem(context: Context) : PhoneSystem {
    private val calls = AndroidCallSystem(context)
    private val telecom = context.getSystemService(TelecomManager::class.java)

    override fun blocker(): PlaceBlocker? = when (calls.blocker()) {
        null -> null
        CallBlocker.NotDefaultDialer -> PlaceBlocker.NotDefaultDialer
        CallBlocker.NoPhonePermission -> PlaceBlocker.NoPhonePermission
    }

    override fun sims(): Set<SimId> = accounts().keys

    override fun request(number: PhoneNumber, sim: SimId?): Boolean = calls.placeOn(number.raw, sim?.let(::account))

    override fun openSystemDialer(number: PhoneNumber): Boolean = calls.openSystemDialer(number.raw)

    /** Telecom says of each account whether it can place a video call now. */
    @SuppressLint("MissingPermission")
    override fun videoSims(): Set<SimId> = accounts().filterValues { handle ->
        checkNotNull(telecom).getPhoneAccount(handle)?.hasCapabilities(PhoneAccount.CAPABILITY_VIDEO_CALLING) == true
    }.keys

    @SuppressLint("MissingPermission")
    override fun defaultSim(): SimId? = checkNotNull(telecom)
        .getDefaultOutgoingPhoneAccount(PhoneAccount.SCHEME_TEL)
        ?.let { simIdOf(it.componentName.flattenToString(), it.id) }

    override fun requestVideo(number: PhoneNumber, sim: SimId?): Boolean =
        calls.placeVideo(number.raw, sim?.let(::account))

    @SuppressLint("MissingPermission")
    override fun voicemail(sim: SimId?): VoicemailResult {
        val chosen = sim?.let(::account)
        val step = if (chosen == null) {
            calls.voicemailStep()
        } else if (checkNotNull(telecom).getVoiceMailNumber(chosen).isNullOrBlank()) {
            VoicemailStep.SetUp(chosen)
        } else {
            VoicemailStep.Call
        }
        return when (step) {
            VoicemailStep.Call ->
                if (calls.placeVoicemail(chosen)) VoicemailResult.Calling else VoicemailResult.Failed

            is VoicemailStep.SetUp -> VoicemailResult.NotSetUp(calls.openVoicemailSettings(step.account))
        }
    }

    private fun account(sim: SimId): PhoneAccountHandle? = accounts()[sim]

    @SuppressLint("MissingPermission")
    private fun accounts(): Map<SimId, PhoneAccountHandle> = checkNotNull(telecom).callCapablePhoneAccounts
        .mapNotNull { handle ->
            simIdOf(handle.componentName.flattenToString(), handle.id)?.let { it to handle }
        }
        .toMap()
}
