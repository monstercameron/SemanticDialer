package dev.smartdialer.phone

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telecom.Call

/** The extra that says which live call a notification is about. */
internal const val EXTRA_CALL_KEY = "dev.smartdialer.extra.CALL_KEY"

/** Carries out the Decline and Hang up buttons of call notifications. Only this app can reach it. */
class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = NotificationAction.entries.firstOrNull { it.name == intent.action } ?: return
        val live = LiveCalls.byKey(intent.getIntExtra(EXTRA_CALL_KEY, 0))
        if (live == null) {
            // The notification outlived its call.
            if (LiveCalls.calls.isEmpty()) clearCallNotifications(context)
            return
        }
        if (!stillApplies(action, live.state)) return
        when (action) {
            NotificationAction.Decline -> live.call.reject(Call.REJECT_REASON_DECLINED)
            NotificationAction.HangUp -> live.call.disconnect()
        }
    }
}
