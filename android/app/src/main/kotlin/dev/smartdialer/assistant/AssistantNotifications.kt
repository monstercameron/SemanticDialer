package dev.smartdialer.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import dev.smartdialer.MainActivity
import dev.smartdialer.R
import dev.smartdialer.aftercall.ACTION_OPEN_NOTES
import dev.smartdialer.aftercall.EXTRA_NOTES_CALL
import dev.smartdialer.domain.assistant.AssistantReport
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.Party
import dev.smartdialer.ui.format.phoneNumberFormat

private const val TAG = "SmartDialerAssistant"
private const val CHANNEL_MESSAGES = "assistant_messages"
private const val ID_MESSAGE = 41
private const val ID_ANSWERED = 42

/** Opens the page of the message named by [EXTRA_MESSAGE]. */
internal const val ACTION_OPEN_MESSAGE = "dev.smartdialer.action.OPEN_MESSAGE"
internal const val EXTRA_MESSAGE = "dev.smartdialer.extra.MESSAGE"

/** [AssistantNotices] as Android notifications, one for each call. */
internal class AndroidAssistantNotices(private val context: Context) : AssistantNotices {
    override fun newMessage(report: AssistantReport, name: String?, message: MessageId) {
        val open = Intent(context, MainActivity::class.java)
            .setAction(ACTION_OPEN_MESSAGE)
            .putExtra(EXTRA_MESSAGE, message.value)
        post(ID_MESSAGE, report, name, R.string.assistant_new_message, open)
    }

    override fun answered(report: AssistantReport, name: String?, hasNotes: Boolean) {
        val open = Intent(context, MainActivity::class.java)
        if (hasNotes) open.setAction(ACTION_OPEN_NOTES).putExtra(EXTRA_NOTES_CALL, report.call.value)
        post(ID_ANSWERED, report, name, R.string.assistant_answered_call, open)
    }

    private fun post(id: Int, report: AssistantReport, name: String?, title: Int, open: Intent) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val who = name
            ?: (report.party as? Party.Known)?.let { phoneNumberFormat(context).display(it.number) }
            ?: context.getString(R.string.notification_hidden_number)
        // The data keeps each call's notification and intent apart.
        open.data = Uri.fromParts("assistant", report.call.value, null)
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        try {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_MESSAGES,
                    context.getString(R.string.channel_assistant_messages),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ),
            )
            fun builder() = Notification.Builder(context, CHANNEL_MESSAGES)
                .setSmallIcon(R.drawable.ic_stat_missed)
                .setContentTitle(context.getString(title))
                .setCategory(Notification.CATEGORY_MESSAGE)
            val notification = builder()
                .setContentText(who)
                .setAutoCancel(true)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setPublicVersion(builder().build())
                .setContentIntent(
                    PendingIntent.getActivity(
                        context,
                        0,
                        open,
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    ),
                )
                .build()
            manager.notify(report.call.value, id, notification)
        } catch (refused: RuntimeException) {
            Log.w(TAG, "A notification was refused: ${refused.javaClass.simpleName}")
        }
    }
}
