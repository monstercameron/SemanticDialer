package dev.smartdialer.phone

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import android.widget.Toast

/**
 * Android binds this while the app is the default phone app and there is a call. Android only gives
 * the role to an app that has such a service, and then expects it to show every call. The system
 * still plays the ringtone. While bound, this also keeps the call notifications and the proximity
 * screen lock in step with the calls.
 */
class DialerInCallService : InCallService() {
    private var notifications: CallNotifications? = null
    private var proximity: ProximityGuard? = null

    // Unlocking changes what a ringing call needs, though nothing about the call has changed.
    private val unlocked = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = refresh()
    }

    override fun onCreate() {
        super.onCreate()
        notifications = CallNotifications(this)
        proximity = ProximityGuard(ProximityWakeLock(this))
        // Exported, because the lock screen sends this and is not the system's own process. It is a
        // protected broadcast, so other apps cannot send it.
        registerReceiver(unlocked, IntentFilter(Intent.ACTION_USER_PRESENT), RECEIVER_EXPORTED)
    }

    override fun onCallAdded(call: Call) {
        LiveCalls.service = this
        LiveCalls.onChanged = ::refresh
        val added = LiveCalls.add(call)
        // A ringing call is announced by its notification, which opens the screen when it should.
        if (added.state != Call.STATE_RINGING) showCall(this)
        refresh()
    }

    override fun onCallRemoved(call: Call) {
        val cause = call.details.disconnectCause
        LiveCalls.remove(call, cause?.let { callEnd(it.code, it.label, it.description) })
        refresh()
        // The screen closes with the call, so a failure has to be said somewhere else.
        if (cause != null) {
            failureMessage(cause.code, cause.label, cause.description)?.let {
                Toast.makeText(this, it, Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onBringToForeground(showDialpad: Boolean) {
        LiveCalls.board.showCallScreen(showDialpad)
        showCall(this)
    }

    // Deprecated from Android 14, but it also covers Android 13, the oldest this app supports.
    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun onCallAudioStateChanged(audioState: CallAudioState) {
        LiveCalls.heard(audioState)
    }

    // Android also takes the calls away like this in the middle of one, for an emergency call.
    override fun onUnbind(intent: Intent?): Boolean {
        letGo()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        unregisterReceiver(unlocked)
        letGo()
        super.onDestroy()
    }

    private fun refresh() {
        proximity?.update(LiveCalls.calls.map { it.state }, LiveCalls.route)
        notifications?.update(LiveCalls.separate.map { it.snapshot() }, LiveCalls.callScreenShown)
    }

    /** Releases everything held for the calls. Safe to repeat. */
    private fun letGo() {
        LiveCalls.onChanged = null
        proximity?.stop()
        notifications?.clear()
        LiveCalls.clear()
    }

    internal companion object {
        fun showCall(context: Context) {
            context.startActivity(
                Intent(context, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}
