package dev.smartdialer.phone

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

    private val callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            this@LiveCall.state = state
            details = call.details
        }

        override fun onDetailsChanged(call: Call, details: Call.Details) {
            this@LiveCall.details = details
            state = details.state
        }
    }

    fun watch() = call.registerCallback(callback)

    fun forget() = call.unregisterCallback(callback)

    /** The other party's number, or why there is none. */
    val caller: String
        get() {
            val number = details.handle?.schemeSpecificPart
            val shown = details.handlePresentation == TelecomManager.PRESENTATION_ALLOWED
            return if (shown && !number.isNullOrBlank()) number else "Hidden number"
        }
}

/** The calls Android has handed to this app. Nothing here is sample data. */
internal object LiveCalls {
    val calls = mutableStateListOf<LiveCall>()
    var audio by mutableStateOf<CallAudioState?>(null)
    var service: DialerInCallService? = null

    /** The call that needs attention first. */
    val front: LiveCall?
        get() = firstIn(Call.STATE_RINGING)
            ?: firstIn(Call.STATE_DIALING, Call.STATE_CONNECTING, Call.STATE_SELECT_PHONE_ACCOUNT)
            ?: firstIn(Call.STATE_ACTIVE)
            ?: calls.firstOrNull()

    private fun firstIn(vararg states: Int) = calls.firstOrNull { it.state in states }

    fun add(call: Call) {
        calls.add(LiveCall(call).also { it.watch() })
    }

    fun remove(call: Call) {
        calls.filter { it.call == call }.forEach {
            it.forget()
            calls.remove(it)
        }
    }

    fun clear() {
        calls.forEach { it.forget() }
        calls.clear()
        audio = null
        service = null
    }
}
