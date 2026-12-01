package dev.smartdialer.phone

import android.os.Handler
import android.os.Looper
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.TelecomManager
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** One real call, mirrored into Compose state so the screen redraws when it changes. */
@Stable
internal class LiveCall(val call: Call) {
    /** Names this call in notification buttons. */
    val key = LiveCalls.newKey()

    var details by mutableStateOf(call.details)
        private set
    var state by mutableStateOf(call.details.state)
        private set

    /** The conference this call is part of, if any. */
    var parent by mutableStateOf<Call?>(call.parent)
        private set

    /** The calls inside this one, when it is a conference. */
    var children by mutableStateOf<List<Call>>(call.children.toList())
        private set

    /** The calls Android says this one can be merged with. */
    var conferenceable by mutableStateOf<List<Call>>(call.conferenceableCalls.toList())
        private set

    /** The keypad keys pressed during this call. */
    var typed by mutableStateOf("")
        private set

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

        override fun onParentChanged(call: Call, parent: Call?) {
            this@LiveCall.parent = parent
            LiveCalls.changed()
        }

        override fun onChildrenChanged(call: Call, children: List<Call>) {
            this@LiveCall.children = children.toList()
            LiveCalls.changed()
        }

        override fun onConferenceableCallsChanged(call: Call, conferenceableCalls: List<Call>) {
            conferenceable = conferenceableCalls.toList()
        }
    }

    fun watch() = call.registerCallback(callback)

    fun forget() {
        tones.finish()
        call.unregisterCallback(callback)
    }

    fun sendTone(key: Char) {
        typed += key
        tones.send(key)
    }

    /** The other party's number, or null when it is withheld or unknown. */
    val number: String?
        get() = shownNumber(details.handle?.schemeSpecificPart, details.handlePresentation)

    /** What to call the other end: the number, or why there is none. */
    val caller: String
        get() = if (children.isNotEmpty() || details.hasProperty(Call.Details.PROPERTY_CONFERENCE)) {
            "Conference call"
        } else {
            number ?: HIDDEN_NUMBER
        }

    /** What the notifications need to know about this call. */
    fun snapshot() = CallSnapshot(
        key = key,
        state = state,
        caller = caller,
        connectedAt = details.connectTimeMillis,
        verification = verificationText(details.callerNumberVerificationStatus),
        number = number,
    )
}

/** The calls Android has handed to this app. Nothing here is sample data. */
internal object LiveCalls {
    val calls = mutableStateListOf<LiveCall>()
    var audio by mutableStateOf<CallAudioState?>(null)
        private set
    var service: DialerInCallService? = null

    /** Told after anything about the calls changes, so that more than the screen can follow. */
    var onChanged: (() -> Unit)? = null

    /** Whether the real-call screen is in front. */
    var callScreenShown = false
        private set

    /** The audio output in use, or null before Android has said. */
    @Suppress("DEPRECATION")
    val route: Int? get() = audio?.route

    // Starts from the clock, so a button left over from an earlier process matches no call.
    private var lastKey = (System.currentTimeMillis() / 1000).toInt()

    fun newKey(): Int = ++lastKey

    fun byKey(key: Int): LiveCall? = calls.firstOrNull { it.key == key }

    fun changed() {
        onChanged?.invoke()
    }

    fun showingCallScreen(shown: Boolean) {
        callScreenShown = shown
        changed()
    }

    /** The last audio output other than the speaker, which the Speaker button goes back to. */
    private var routeBeforeSpeaker: Int? = null

    /** Calls that stand on their own. The members of a conference are reached through it. */
    val separate: List<LiveCall>
        get() = calls.filter { member -> member.parent == null || calls.none { it.call == member.parent } }

    /** The call that needs attention first. */
    val front: LiveCall?
        get() {
            val shown = separate.ifEmpty { calls }
            return frontIndex(shown.map { it.state })?.let { shown[it] }
        }

    fun membersOf(conference: LiveCall): List<LiveCall> =
        conference.children.mapNotNull { child -> calls.firstOrNull { it.call == child } }

    fun add(call: Call): LiveCall = LiveCall(call).also {
        it.watch()
        calls.add(it)
    }

    fun remove(call: Call) {
        calls.filter { it.call == call }.forEach {
            it.forget()
            calls.remove(it)
        }
    }

    // CallAudioState and setAudioRoute are deprecated from Android 14, but they also cover Android 13.
    @Suppress("DEPRECATION")
    fun heard(state: CallAudioState) {
        if (state.route != CallAudioState.ROUTE_SPEAKER) routeBeforeSpeaker = state.route
        audio = state
        changed()
    }

    @Suppress("DEPRECATION")
    fun setRoute(route: Int) {
        service?.setAudioRoute(route)
    }

    @Suppress("DEPRECATION")
    fun toggleSpeaker() {
        val now = audio
        setRoute(speakerToggle(now?.route, routeBeforeSpeaker, now?.supportedRouteMask ?: 0))
    }

    fun clear() {
        calls.forEach { it.forget() }
        calls.clear()
        audio = null
        routeBeforeSpeaker = null
        service = null
    }
}
