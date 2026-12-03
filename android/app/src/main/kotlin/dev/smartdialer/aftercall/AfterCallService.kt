// Android's side of the after-call work: the foreground service that keeps the process alive while
// there is work, and the quiet notifications about it.

package dev.smartdialer.aftercall

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import dev.smartdialer.MainActivity
import dev.smartdialer.R
import dev.smartdialer.appGraph
import dev.smartdialer.assistant.ACTION_OPEN_MESSAGE
import dev.smartdialer.assistant.EXTRA_MESSAGE
import dev.smartdialer.model.CallId
import dev.smartdialer.model.MessageId
import dev.smartdialer.models.KeepAlive
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TAG = "SmartDialerAfterCall"
private const val CHANNEL_WORK = "after_call_work"
private const val CHANNEL_NOTES = "call_notes"
private const val CHANNEL_URGENT = "urgent_labels"
private const val WORK_ID = 20
private const val DONE_TAG = "call_notes"
private const val DONE_ID = 21
private const val URGENT_TAG = "urgent_label"
private const val URGENT_ID = 22
private const val PERCENT = 100
private const val FIND_WORK_MILLIS = 15_000L

/** Opens the notes of the call named by [EXTRA_NOTES_CALL]. It only shows a page. */
internal const val ACTION_OPEN_NOTES = "dev.smartdialer.action.OPEN_NOTES"
internal const val EXTRA_NOTES_CALL = "call"

internal fun problemText(problem: WorkProblem): Int = when (problem) {
    WorkProblem.NoTranscriptionModel -> R.string.work_no_transcription_model
    WorkProblem.NoSummaryModel -> R.string.work_no_summary_model
    WorkProblem.NotEnoughMemory -> R.string.work_no_memory
    WorkProblem.ChoicesUnreadable -> R.string.work_choices_unreadable
    WorkProblem.UnreadableAudio -> R.string.work_unreadable_audio
    WorkProblem.Failed -> R.string.work_failed
}

private fun channels(context: Context): NotificationManager {
    val manager = context.getSystemService(NotificationManager::class.java)
    manager.createNotificationChannels(
        listOf(
            // Both are silent (DECISIONS.md).
            NotificationChannel(
                CHANNEL_WORK,
                context.getString(R.string.channel_after_call_work),
                NotificationManager.IMPORTANCE_LOW,
            ).apply { setShowBadge(false) },
            NotificationChannel(
                CHANNEL_NOTES,
                context.getString(R.string.channel_call_notes),
                NotificationManager.IMPORTANCE_LOW,
            ),
            NotificationChannel(
                CHANNEL_URGENT,
                context.getString(R.string.channel_urgent_labels),
                NotificationManager.IMPORTANCE_HIGH,
            ),
        ),
    )
    return manager
}

private fun openMessage(context: Context, message: MessageId): PendingIntent = PendingIntent.getActivity(
    context,
    message.value.hashCode(),
    Intent(context, MainActivity::class.java)
        .setAction(ACTION_OPEN_MESSAGE)
        .putExtra(EXTRA_MESSAGE, message.value)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
)

/** Posts a high-priority Urgent alert for a summarized call recording labeled Urgent. */
internal fun announceUrgentCall(context: Context, call: CallId, headline: String) {
    val body = headline.ifBlank { context.getString(R.string.urgent_call_fallback) }
    val notification = Notification.Builder(context, CHANNEL_URGENT)
        .setSmallIcon(R.drawable.ic_stat_call)
        .setCategory(Notification.CATEGORY_REMINDER)
        .setContentTitle(context.getString(R.string.urgent_call_title))
        .setContentText(body)
        .setStyle(Notification.BigTextStyle().bigText(body))
        .setContentIntent(openNotes(context, call))
        .setAutoCancel(true)
        .build()
    try {
        channels(context).notify("$URGENT_TAG:call:${call.value}", URGENT_ID, notification)
    } catch (_: SecurityException) {
        Log.w(TAG, "Urgent call notification may not be posted.")
    }
}

/** Posts a high-priority Urgent alert for a summarized voicemail labeled Urgent. */
internal fun announceUrgentMessage(context: Context, message: MessageId, headline: String) {
    val body = headline.ifBlank { context.getString(R.string.urgent_message_fallback) }
    val notification = Notification.Builder(context, CHANNEL_URGENT)
        .setSmallIcon(R.drawable.ic_stat_call)
        .setCategory(Notification.CATEGORY_REMINDER)
        .setContentTitle(context.getString(R.string.urgent_message_title))
        .setContentText(body)
        .setStyle(Notification.BigTextStyle().bigText(body))
        .setContentIntent(openMessage(context, message))
        .setAutoCancel(true)
        .build()
    try {
        channels(context).notify("$URGENT_TAG:msg:${message.value}", URGENT_ID, notification)
    } catch (_: SecurityException) {
        Log.w(TAG, "Urgent message notification may not be posted.")
    }
}

private fun openNotes(context: Context, call: CallId): PendingIntent = PendingIntent.getActivity(
    context,
    call.value.hashCode(),
    Intent(context, MainActivity::class.java)
        .setAction(ACTION_OPEN_NOTES)
        .putExtra(EXTRA_NOTES_CALL, call.value)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
)

/** Says that a call's notes can be opened, or why they wait. It names nobody. */
internal fun announceWork(context: Context, event: WorkEvent) {
    val (title, text) = when (event) {
        is WorkEvent.Ready -> R.string.work_ready_title to R.string.work_ready_text
        is WorkEvent.Waiting -> R.string.work_waiting_title to problemText(event.problem)
    }
    val notification = Notification.Builder(context, CHANNEL_NOTES)
        .setSmallIcon(R.drawable.ic_stat_call)
        .setContentTitle(context.getString(title))
        .setContentText(context.getString(text))
        .setStyle(Notification.BigTextStyle().bigText(context.getString(text)))
        .setContentIntent(openNotes(context, event.call))
        .setAutoCancel(true)
        .build()
    try {
        channels(context).notify("$DONE_TAG:${event.call.value}", DONE_ID, notification)
    } catch (refused: SecurityException) {
        Log.w(TAG, "Notifications may not be posted.")
    }
}

/**
 * Runs in the foreground while recordings are being written down and summed up, which takes
 * minutes. The work is the graph's; this holds the process and shows how far it is. If Android
 * stops the process it starts this again, and the work goes on where it was.
 */
class AfterCallService : Service() {
    private val scope = MainScope()
    private var watching = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            channels(this)
            startForeground(WORK_ID, notification(null), serviceType())
        } catch (refused: RuntimeException) {
            // The work goes on as long as Android lets the process live, and again at the next start.
            Log.w(TAG, "Could not run in the foreground: ${refused.javaClass.simpleName}")
            stopSelf()
            // A start from nothing still takes up the work.
            appGraph.recording.start()
            return START_NOT_STICKY
        }
        running = this
        val hub = appGraph.recording
        // Started again by Android after the process stopped: there is no intent then.
        hub.start()
        if (!watching) {
            watching = true
            scope.launch {
                hub.afterCall.progress.collect { progress ->
                    if (progress != null) {
                        getSystemService(NotificationManager::class.java).notify(WORK_ID, notification(progress))
                    }
                }
            }
        }
        if (intent != null) {
            // The work may have ended before Android started this.
            if (!AfterCallKeepAlive.held) stopSelf()
        } else {
            // A start from nothing gives the work a moment to be found.
            scope.launch {
                delay(FIND_WORK_MILLIS)
                if (!AfterCallKeepAlive.held) stopSelf()
            }
        }
        return START_STICKY
    }

    // Android allows this kind of work in the foreground only so many hours a day.
    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()

    override fun onDestroy() {
        scope.cancel()
        if (running === this) running = null
        super.onDestroy()
    }

    private fun serviceType(): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
    } else {
        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
    }

    private fun notification(progress: WorkProgress?): Notification {
        val text = when (progress?.stage) {
            null -> R.string.work_pending
            WorkStage.Transcribe -> R.string.work_transcribing
            WorkStage.Summarize, WorkStage.SummarizeVoicemail, WorkStage.RefineLabels -> R.string.work_summarizing
        }
        val builder = Notification.Builder(this, CHANNEL_WORK)
            .setSmallIcon(R.drawable.ic_stat_call)
            .setContentTitle(getString(text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        if (progress != null) {
            if (progress.stage != WorkStage.SummarizeVoicemail && progress.stage != WorkStage.RefineLabels) {
                builder.setContentIntent(openNotes(this, progress.call))
            }
            val fraction = progress.fraction
            builder.setProgress(PERCENT, ((fraction ?: 0f) * PERCENT).toInt(), fraction == null)
        }
        return builder.build()
    }

    internal companion object {
        @Volatile
        var running: AfterCallService? = null
    }
}

/** [KeepAlive] by [AfterCallService]. One thing at a time calls it: the work's own loop. */
internal class AfterCallKeepAlive(private val context: Context) : KeepAlive {
    override fun begin() {
        if (holds++ > 0) return
        try {
            context.startForegroundService(Intent(context, AfterCallService::class.java))
        } catch (refused: RuntimeException) {
            // Refused from the background; the work still runs while the process does.
            Log.w(TAG, "Could not start the work service: ${refused.javaClass.simpleName}")
        }
    }

    override fun end() {
        if (--holds > 0) return
        // A service not yet in the foreground stops itself once it is; stopping it earlier would
        // end the process.
        AfterCallService.running?.stopSelf()
    }

    companion object {
        @Volatile
        private var holds = 0
        val held: Boolean get() = holds > 0
    }
}
