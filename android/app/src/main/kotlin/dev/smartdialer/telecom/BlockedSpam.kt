// The quiet notification that counts the day's blocked spam calls (the Notifications design). It
// never sounds, vibrates or drops a banner (DECISIONS.md: spam stays silent), and names nobody.

package dev.smartdialer.telecom

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import dev.smartdialer.ACTION_OPEN_BLOCKING
import dev.smartdialer.MainActivity
import dev.smartdialer.R
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.domain.rules.RuleReason
import dev.smartdialer.platform.telecom.screening.CallTreatment
import dev.smartdialer.platform.telecom.screening.ScreeningRecord

private const val CHANNEL = "calls_blocked_spam"
private const val TAG_NOTIFICATION = "blocked_spam"
private const val ID_BLOCKED_SPAM = 50

/** Whether [record] is a spam call that was blocked: not one the user blocked for another reason. */
internal fun isBlockedSpam(record: ScreeningRecord): Boolean =
    record.treatment == CallTreatment.Block && (record.reason == RuleReason.LikelySpam || record.likelySpam)

/** Counts the blocked spam calls of the day of [latest] among [records], and [latest] itself. */
internal class BlockedSpamReport(
    /** What was done to recent calls. May read a file; it is asked off the main thread. */
    private val recent: () -> List<ScreeningRecord>,
    private val time: TimeSource,
    private val show: (count: Int) -> Unit,
) {
    fun decided(latest: ScreeningRecord) {
        if (!isBlockedSpam(latest)) return
        val zone = time.zone()
        val today = time.now().atZone(zone).toLocalDate()
        val count = (recent() + latest)
            .filter { isBlockedSpam(it) && it.createdAt.atZone(zone).toLocalDate() == today }
            .distinctBy { it.createdAt }
            .size
        if (count > 0) show(count)
    }
}

/** Posts or updates the notification. Tapping it opens the blocking page. It never fails. */
internal fun showBlockedSpam(context: Context, count: Int) {
    try {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL,
                context.getString(R.string.channel_blocked_spam),
                NotificationManager.IMPORTANCE_LOW,
            ).apply { setShowBadge(false) },
        )
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java)
                .setAction(ACTION_OPEN_BLOCKING)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_call)
            .setContentTitle(context.resources.getQuantityString(R.plurals.blocked_spam_calls, count, count))
            .setContentText(context.getString(R.string.blocked_spam_today))
            .setCategory(Notification.CATEGORY_STATUS)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()
        manager.notify(TAG_NOTIFICATION, ID_BLOCKED_SPAM, notification)
    } catch (e: RuntimeException) {
        Log.w("SmartDialerScreening", "Blocked spam could not be shown: ${e.javaClass.simpleName}")
    }
}
