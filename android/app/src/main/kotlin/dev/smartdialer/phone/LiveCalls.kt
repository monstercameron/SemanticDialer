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
        }

        override fun onDetailsChanged(call: Call, details: Call.Details) {
            this@LiveCall.details = details
            state = details.state
        }

        override fun onParentChanged(call: Call, parent: Call?) {
            this@LiveCall.parent = parent
        }

        override fun onChildrenChanged(call: Call, children: List<Call>) {
            this@LiveCall.children = children.toList()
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
        get() = details.handle?.schemeSpecificPart?.takeIf {
            details.handlePresentation == TelecomManager.PRESENTATION_ALLOWED && it.isNotBlank()
        }

    /** What to call the other end: the number, or why there is none. */
    val caller: String
        get() = if (children.isNotEmpty() || details.hasProperty(Call.Details.PROPERTY_CONFERENCE)) {
            "Conference call"
        } else {
            number ?: HIDDEN_NUMBER
        }
}

/** The calls Android has handed to this app. Nothing here is sample data. */
internal object LiveCalls {
    val calls = mutableStateListOf<LiveCall>()
    var audio by mutableStateOf<CallAudioState?>(null)
        private set
    var service: DialerInCallService? = null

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

    fun add(call: Call) {
        calls.add(LiveCall(call).also { it.watch() })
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
