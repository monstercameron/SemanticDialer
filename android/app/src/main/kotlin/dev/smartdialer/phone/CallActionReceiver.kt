package dev.smartdialer.phone

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telecom.Call
import dev.smartdialer.appGraph
import dev.smartdialer.assistant.AssistantControls
import java.util.UUID

/** The extra that says which live call a notification is about. */
internal const val EXTRA_CALL_KEY = "dev.smartdialer.extra.CALL_KEY"
internal const val EXTRA_ACTION_TICKET = "dev.smartdialer.extra.CALL_ACTION_TICKET"

/** One per live call, with a separate one-use ticket for each notification action. */
internal class NotificationActionTickets(private val fresh: () -> String = { UUID.randomUUID().toString() }) {
    private val open = mutableMapOf<NotificationAction, String>()

    @Synchronized
    fun ticketFor(action: NotificationAction): String = open.getOrPut(action, fresh)

    @Synchronized
    fun redeem(action: NotificationAction, ticket: String?, state: Int): Boolean =
        ticket != null && open.remove(action, ticket) && stillApplies(action, state)
}

/** Carries out the Decline and Hang up buttons of call notifications. Only this app can reach it. */
class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if ((intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return
        val action = NotificationAction.entries.firstOrNull { it.name == intent.action } ?: return
        val live = LiveCalls.byKey(intent.getIntExtra(EXTRA_CALL_KEY, 0))
        if (live == null) {
            // The notification outlived its call.
            if (LiveCalls.calls.isEmpty()) clearCallNotifications(context)
            return
        }
        if (!live.actionTickets.redeem(action, intent.getStringExtra(EXTRA_ACTION_TICKET), live.state)) return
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
