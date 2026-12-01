package dev.smartdialer.phone

import android.os.Handler
import android.os.Looper
import android.telecom.Call
import android.telecom.VideoProfile
import dev.smartdialer.androiddata.sims.simIdOf
import dev.smartdialer.domain.telecom.KeypadState
import dev.smartdialer.model.CallBearer
import dev.smartdialer.model.SimId

/** One real call. It belongs to [LiveCalls]; nothing outside `phone/` sees the Android object. */
internal class LiveCall(val call: Call) : LiveHandle {
    /** Names this call in notification buttons and in the app's call ids. */
    val key = LiveCalls.newKey()

    var details: Call.Details = call.details
        private set
    var state: Int = call.details.state
        private set

    /** The keypad keys sent during this call. */
    private var typed = ""

    /** Keys of the dialed string that wait for the user. */
    private var waiting: String? = null

    /** The accounts offered while a SIM has to be chosen, best first. */
    var simChoices: List<SimAccount> = emptyList()

    private val handler = Handler(Looper.getMainLooper())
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
            LiveCalls.changed()
        }

        override fun onDetailsChanged(call: Call, details: Call.Details) {
            this@LiveCall.details = details
            state = details.state
            LiveCalls.changed()
        }

        override fun onParentChanged(call: Call, parent: Call?) = LiveCalls.changed()

        override fun onChildrenChanged(call: Call, children: List<Call>) = LiveCalls.changed()

        override fun onConferenceableCallsChanged(call: Call, conferenceableCalls: List<Call>) = LiveCalls.changed()

        override fun onPostDialWait(call: Call, remainingPostDialSequence: String) {
            waiting = remainingPostDialSequence
            LiveCalls.changed()
        }
    }

    fun watch() = call.registerCallback(callback)

    fun forget() {
        tones.finish()
        call.unregisterCallback(callback)
    }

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

    /** What the notifications need to know about this call. */
    fun snapshot() = CallSnapshot(
        key = key,
        state = state,
        number = number,
        conference = isConference,
        connectedAt = details.connectTimeMillis,
        verification = details.callerNumberVerificationStatus,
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
    )

    override val keypad: KeypadState get() = KeypadState(typed, waiting)

    override fun answer() = call.answer(VideoProfile.STATE_AUDIO_ONLY)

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
