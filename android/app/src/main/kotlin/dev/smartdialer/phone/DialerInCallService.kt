package dev.smartdialer.phone

import android.content.Context
import android.content.Intent
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService

/**
 * Android binds this while the app is the default phone app and there is a call. Android only gives
 * the role to an app that has such a service, and then expects it to show every call. The system
 * still plays the ringtone.
 */
class DialerInCallService : InCallService() {
    override fun onCallAdded(call: Call) {
        LiveCalls.service = this
        LiveCalls.add(call)
        showCall(this)
    }

    override fun onCallRemoved(call: Call) = LiveCalls.remove(call)

    override fun onBringToForeground(showDialpad: Boolean) = showCall(this)

    // Deprecated from Android 14, but it also covers Android 13, the oldest this app supports.
    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun onCallAudioStateChanged(audioState: CallAudioState) {
        LiveCalls.audio = audioState
    }

    override fun onUnbind(intent: Intent?): Boolean {
        LiveCalls.clear()
        return super.onUnbind(intent)
    }

    internal companion object {
        fun showCall(context: Context) {
            context.startActivity(
                Intent(context, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}
