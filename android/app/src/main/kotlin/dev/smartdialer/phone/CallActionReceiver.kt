package dev.smartdialer.phone

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telecom.Call
import dev.smartdialer.appGraph
import dev.smartdialer.assistant.AssistantControls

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
        val id = callId(live.key)
        // The assistant first: declining may take a message, and it must hear of a hang-up.
        val handled = asked(context) {
            when (action) {
                NotificationAction.Decline -> it.onDecline(id)
                NotificationAction.HangUp -> it.onHangUp(id)
            }
        }
        if (handled) return
        when (action) {
            NotificationAction.Decline -> live.call.reject(Call.REJECT_REASON_DECLINED)
            NotificationAction.HangUp -> live.call.disconnect()
        }
    }

    // Whatever goes wrong with the assistant, the button still does what it says.
    @Suppress("TooGenericExceptionCaught")
    private fun asked(context: Context, request: (AssistantControls) -> Boolean): Boolean = try {
        context.appGraph.assistantControls?.let(request) == true
    } catch (_: RuntimeException) {
        false
    }
}
