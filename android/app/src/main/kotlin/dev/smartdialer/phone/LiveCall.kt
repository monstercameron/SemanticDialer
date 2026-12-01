package dev.smartdialer.phone

import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.telecom.Call
import android.telecom.VideoProfile
import android.util.Log
import dev.smartdialer.androiddata.sims.simIdOf
import dev.smartdialer.callscreen.CallLook
import dev.smartdialer.domain.telecom.KeypadState
import dev.smartdialer.model.CallBearer
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RttSession
import dev.smartdialer.model.SimId
import dev.smartdialer.platform.telecom.screening.CallEmergency
import dev.smartdialer.platform.telecom.screening.EmergencyStanding
import dev.smartdialer.ringing.RingingFacts
import dev.smartdialer.ringing.ringingFacts

private const val TAG = "SmartDialerCalls"

/** One real call. It belongs to [LiveCalls]; nothing outside `phone/` sees the Android object. */
internal class LiveCall(
    val call: Call,
    /** Asks for the call's one decision about emergency callbacks; null when it cannot be had. */
    private val emergencyOf: (Call) -> CallEmergency?,
) : LiveHandle {
    /** Names this call in notification buttons and in the app's call ids. */
    val key = LiveCalls.newKey()

    var details: Call.Details = call.details
        private set
    var state: Int = call.details.state
        private set

    private var decision: CallEmergency? = null
    private var decidedFor: String? = null

    /** The keypad keys sent during this call. */
    private var typed = ""

    /** Keys of the dialed string that wait for the user. */
    private var waiting: String? = null

    /** The accounts offered while a SIM has to be chosen, best first. */
    var simChoices: List<SimAccount> = emptyList()

    /** The `PhoneAccount` capabilities of the call's account, read while real-time text may matter. */
    private var accountCapabilities = 0

    private val handler = Handler(Looper.getMainLooper())

    private val text = RttLink(post = { handler.post(it) }, changed = { LiveCalls.textChanged() })
    private val tones = ToneSender(
        play = { call.playDtmfTone(it) },
        stop = { call.stopDtmfTone() },
        schedule = { task, delay -> handler.postDelayed(task, delay) },
        cancel = { handler.removeCallbacks(it) },
    )

    private val callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            this@LiveCall.state = state
            details = call.details
            lookAtEmergency()
            lookAtAccount()
            LiveCalls.changed()
        }

        override fun onDetailsChanged(call: Call, details: Call.Details) {
            this@LiveCall.details = details
            state = details.state
            lookAtEmergency()
            lookAtAccount()
            LiveCalls.changed()
        }

        override fun onRttRequest(call: Call, id: Int) = text.requested(id)

        override fun onRttStatusChanged(call: Call, enabled: Boolean, rttCall: Call.RttCall?) {
            if (enabled && rttCall != null) connectText(rttCall) else text.disconnect()
        }

        override fun onRttInitiationFailure(call: Call, reason: Int) = text.failed(rttProblem(reason))

        override fun onParentChanged(call: Call, parent: Call?) = LiveCalls.changed()

        override fun onChildrenChanged(call: Call, children: List<Call>) = LiveCalls.changed()

        override fun onConferenceableCallsChanged(call: Call, conferenceableCalls: List<Call>) = LiveCalls.changed()

        override fun onPostDialWait(call: Call, remainingPostDialSequence: String) {
            waiting = remainingPostDialSequence
            LiveCalls.changed()
        }
    }

    /** Whether the call is, or may be, an emergency call or callback. Waits for nothing. */
    val emergency = StickyEmergency { decision }

    /** The same, once it has been decided. */
    suspend fun emergencyPossible(): Boolean {
        decision?.possible()
        return emergency.standing != EmergencyStanding.RuledOut
    }

    /**
     * Asks again what Android now says about the call. A number that has only now arrived is a new
     * thing to check.
     */
    fun lookAtEmergency() {
        val handle = details.handle?.schemeSpecificPart
        val before = decision
        val now = emergencyOf(call)
        // Whatever was possible before stays so.
        emergency.standing
        if (now != null && (before == null || handle != decidedFor)) {
            decision = now
            decidedFor = handle
            now.onChecked { LiveCalls.decided(this) }
        }
    }

    fun watch() {
        call.registerCallback(callback)
        lookAtAccount()
        // A call that arrives with text already on, as after the app is bound again, says no more.
        if (call.isRttActive) call.rttCall?.let(::connectText)
    }

    fun forget() {
        tones.finish()
        text.close()
        call.unregisterCallback(callback)
    }

    private fun connectText(channel: Call.RttCall) = text.connect(channel, AndroidRttPipe(channel))

    /** Asks about the account only for a call that is under way, which is when text can be asked for. */
    private fun lookAtAccount() {
        if (state != Call.STATE_ACTIVE && state != Call.STATE_HOLDING) return
        accountCapabilities = details.accountHandle?.let(LiveCalls::accountCapabilities) ?: 0
    }

    override val rtt: RttSession
        get() = rttSession(
            text.session,
            rttOffer(
                sdk = Build.VERSION.SDK_INT,
                state = state,
                account = accountCapabilities,
                call = details.callCapabilities,
                conference = isConference,
                video = VideoProfile.isVideo(details.videoState),
                textElsewhere = LiveCalls.calls.any { it !== this && it.text.session.active },
            ),
            offeredAtRing = state == Call.STATE_RINGING && details.hasProperty(Call.Details.PROPERTY_RTT),
        )

    override fun requestRtt() {
        text.asked()
        call.sendRttRequest()
    }

    override fun answerRttRequest(accept: Boolean) {
        text.takeRequest()?.let { call.respondToRttRequest(it, accept) }
    }

    override fun stopRtt() = call.stopRtt()

    override fun typeRtt(text: String): Boolean = this.text.type(text)

    /** The other party's number, or null when it is withheld or unknown. */
    val number: String?
        get() = shownNumber(details.handle?.schemeSpecificPart, details.handlePresentation)

    private val isConference: Boolean
        get() = call.children.isNotEmpty() || details.hasProperty(Call.Details.PROPERTY_CONFERENCE)

    val sim: SimId?
        get() = details.accountHandle?.let { simIdOf(it.componentName.flattenToString(), it.id) }

    /** Read anew each time: the network can change without Android saying anything of the call. */
    val bearer: CallBearer
        get() = callBearer(details.callProperties, details.accountHandle?.let(LiveCalls::voiceNetwork))

    /**
     * What the ringer needs to know about this call: as it is now, or as one in [state], for a call
     * that rings the user after it was answered.
     */
    fun asRinging(state: Int = this.state): RingingFacts = ringingFacts(
        id = callId(key),
        state = state,
        number = number?.let(::PhoneNumber),
        extras = details.extras,
        // Null, which counts as "it may be", while that is not known.
        emergencyCallback = {
            when (emergency.standing) {
                EmergencyStanding.Undecided -> null
                EmergencyStanding.Possible -> true
                EmergencyStanding.RuledOut -> false
            }
        },
        emergencyDecision = { emergencyPossible() },
    )

    /**
     * What the notifications need to know about this call, with the contact's [name] and the [look]
     * of their saved portrait, as far as they are known.
     */
    fun snapshot(name: String? = null, look: CallLook<Bitmap>? = null) = CallSnapshot(
        key = key,
        state = state,
        number = number,
        conference = isConference,
        connectedAt = details.connectTimeMillis,
        verification = details.callerNumberVerificationStatus,
        name = name.takeUnless { isConference },
        held = state == Call.STATE_RINGING &&
            heldByDoNotDisturb(asRinging().suppressedByDoNotDisturb, emergency.standing),
        picture = look?.still.takeUnless { isConference },
        fillsScreen = !isConference && look?.fillsScreen == true,
    )

    override fun raw() = RawCall(
        key = key,
        state = state,
        number = details.handle?.schemeSpecificPart,
        presentation = details.handlePresentation,
        incoming = details.callDirection == Call.Details.DIRECTION_INCOMING,
        capabilities = details.callCapabilities,
        properties = details.callProperties,
        connectedAt = details.connectTimeMillis,
        sim = sim,
        simChoices = simChoices.map { it.id },
        verification = details.callerNumberVerificationStatus,
        parent = LiveCalls.keyOf(call.parent),
        children = call.children.mapNotNull(LiveCalls::keyOf),
        conferenceable = call.conferenceableCalls.mapNotNull(LiveCalls::keyOf),
        bearer = bearer,
        emergency = emergency.standing,
    )

    override val keypad: KeypadState get() = KeypadState(typed, waiting)

    override fun answer() {
        // Every answer the app asks for passes here; what asked for it is logged where it started.
        Log.i(TAG, "Answering a call")
        call.answer(VideoProfile.STATE_AUDIO_ONLY)
    }

    override fun reject() {
        call.reject(Call.REJECT_REASON_DECLINED)
    }

    override fun rejectWithMessage(message: String) = call.reject(true, message)

    override fun disconnect() = call.disconnect()

    override fun hold() = call.hold()

    override fun unhold() = call.unhold()

    override fun conference(other: LiveHandle) {
        if (other is LiveCall) call.conference(other.call)
    }

    override fun mergeConference() = call.mergeConference()

    override fun swapConference() = call.swapConference()

    override fun splitFromConference() = call.splitFromConference()

    override fun sendTone(key: Char) {
        typed += key
        tones.send(key)
    }

    override fun continuePostDial(proceed: Boolean) {
        if (proceed) typed += waiting.orEmpty()
        waiting = null
        call.postDialContinue(proceed)
    }

    override fun choose(sim: SimId, remember: Boolean): Boolean {
        val account = simChoices.firstOrNull { it.id == sim } ?: return false
        call.phoneAccountSelected(account.handle, remember)
        return true
    }
}
