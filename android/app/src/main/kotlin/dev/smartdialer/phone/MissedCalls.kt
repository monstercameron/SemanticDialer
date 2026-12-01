package dev.smartdialer.phone

import android.annotation.SuppressLint
import android.app.Activity
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.CallLog
import android.telecom.PhoneAccount
import android.telecom.TelecomManager
import android.util.Log
import android.widget.Toast
import dev.smartdialer.MainActivity
import dev.smartdialer.R
import dev.smartdialer.appGraph
import dev.smartdialer.domain.telecom.PlaceResult
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.ui.format.phoneNumberFormat
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executors
import dev.smartdialer.feature.everyday.R as EverydayR

// Missed calls. Android leaves their notification, and marking them as seen, to the default phone
// app. There is one notification per caller, with the contact's name or the number in its title,
// and one for the callers there is no room for. Only the calls a notification stood for are marked
// as seen, once the user has dealt with it. Android drops notifications an app posts or changes too
// quickly, so only what differs is posted, and no faster than it takes them.

private const val TAG = "SmartDialerMissed"
private const val CHANNEL_MISSED = "calls_missed"
private const val ID_MISSED = 10
private const val QUIET_GROUP = "missed_calls_again"

/** Android limits how many notifications an app may have up, and calls need room too. */
internal const val MOST_CALLERS = 20

/** The least time between two posts. Android takes about five a second from one app. */
internal const val POST_GAP_MILLIS = 250L

/** How long Android is given before looking whether it kept what was posted. */
private const val SETTLE_MILLIS = 600L

/** A broadcast has about ten seconds. Nothing is posted a second time after this long. */
private const val RETRY_UNTIL_MILLIS = 6_000L

/** How long a contact's name is waited for. The number stands in. */
private const val NAME_MILLIS = 1_000L

private const val OTHERS_TAG = "others"

/** What Android's missed call broadcast asks for. */
internal sealed interface MissedAlert {
    data object Clear : MissedAlert

    /** [latestNumber] is the newest caller's number, if Android gave one. */
    data class Show(val count: Int, val latestNumber: String?) : MissedAlert
}

/** Android sends the whole [count] each time, and zero once there is nothing left to show. */
internal fun missedAlert(count: Int, number: String?): MissedAlert = if (count <= 0) {
    MissedAlert.Clear
} else {
    MissedAlert.Show(count, number?.takeIf { it.isNotBlank() })
}

/** An unseen missed call in the call log. [number] is null when it is hidden or unknown. */
internal data class MissedRow(val id: Long, val number: String?, val time: Long)

/**
 * The unseen calls of one caller, or with [others] those of every caller there is no room for.
 * [ids] are their call log rows, empty when the log gave none.
 */
internal data class MissedCaller(
    val number: String?,
    val count: Int,
    val ids: List<Long>,
    val time: Long,
    val others: Boolean = false,
) {
    /** Tells this caller's notification from the others. */
    val tag: String get() = if (others) OTHERS_TAG else missedTag(number)
}

private fun missedTag(number: String?): String = number ?: "unknown"

/**
 * One entry for each caller in [unseen], which lists the newest call first. When the call log cannot
 * be read, or does not have the call yet, only what the broadcast said is known.
 */
internal fun missedCallers(unseen: List<MissedRow>?, alert: MissedAlert.Show, now: Long): List<MissedCaller> {
    if (unseen.isNullOrEmpty()) {
        // With a number, the count may include other people's calls.
        val count = if (alert.latestNumber == null) alert.count else 1
        return listOf(MissedCaller(alert.latestNumber, count, emptyList(), now))
    }
    return byCaller(unseen)
}

private fun byCaller(unseen: List<MissedRow>) = unseen.groupBy { it.number }.map { (number, calls) ->
    MissedCaller(number, calls.size, calls.map { it.id }, calls.maxOf { it.time })
}

/**
 * The notifications for [callers], newest first: one each, and where there are more than [most], the
 * newest of them and one that counts all the rest, so that no unseen call is left out.
 */
internal fun missedPlan(callers: List<MissedCaller>, most: Int = MOST_CALLERS): List<MissedCaller> {
    if (callers.size <= most) return callers
    val own = callers.take(most - 1)
    val rest = callers.drop(most - 1)
    return own + MissedCaller(
        number = null,
        count = rest.sumOf { it.count },
        ids = rest.flatMap { it.ids },
        time = rest.maxOf { it.time },
        others = true,
    )
}

/** What a missed call notification that is up says. */
internal data class ShownMissed(val count: Int, val time: Long)

/**
 * Which of [planned] have to be posted, given what is [up]: those that are not there or say
 * something else. The oldest come first, so that the newest ends up on top.
 */
internal fun missedPosts(planned: List<MissedCaller>, up: Map<String, ShownMissed>): List<MissedCaller> =
    planned.filter { up[it.tag] != ShownMissed(it.count, it.time) }.asReversed()

/**
 * What to put back for [dismissed], swiped away unread, given the calls the log still has unseen:
 * the caller as they stand now, or the notification that now counts those calls. Null when they
 * have been seen. Without the call log, what was swiped away.
 */
internal fun missedAgain(dismissed: MissedCaller, unseen: List<MissedRow>?): MissedCaller? {
    if (unseen == null) return dismissed
    val planned = missedPlan(byCaller(unseen))
    return planned.firstOrNull { it.tag == dismissed.tag }
        ?: planned.firstOrNull { it.others && it.ids.any(dismissed.ids::contains) }
}

/** Keeps posts at least [gapMillis] apart. Use it from one thread. */
internal class PostPacer(private val gapMillis: Long, private val now: () -> Long, private val sleep: (Long) -> Unit) {
    private var last: Long? = null

    fun awaitTurn() {
        val wait = last?.let { it + gapMillis - now() } ?: 0
        if (wait > 0) sleep(wait)
        last = now()
    }
}

/**
 * Which of the notifications that are up, named by [shown], have nothing left to say. When the call
 * log cannot be read, Android's word that there is nothing to show is taken.
 */
internal fun finishedTags(shown: List<String>, unseen: List<MissedRow>?): List<String> {
    if (unseen == null) return shown
    val waiting = missedPlan(byCaller(unseen)).map { it.tag }.toSet()
    return shown.filterNot { it in waiting }
}

/**
 * Whether one tap may call [number] back. A caller's number can be faked, and codes with * or # can
 * change phone settings, so only an ordinary number qualifies.
 */
internal fun safeToCallBack(number: String): Boolean =
    number.any { it in '0'..'9' } && number.all { it in '0'..'9' || it in "+-() ." }

/** Whether Android, or the phone's own phone app, has the call, so that nothing is left to do. */
internal fun callWentOut(result: PlaceResult): Boolean =
    result is PlaceResult.Placed || result == PlaceResult.HandedToSystemDialer

/** One thread, so that two broadcasts never work on the notifications at once. */
private val worker = Executors.newSingleThreadExecutor()

private val pacer = PostPacer(POST_GAP_MILLIS, SystemClock::elapsedRealtime, Thread::sleep)

/** The broadcast is given up well before Android's own limit; the work goes on without it. */
internal const val BROADCAST_GIVE_UP_MILLIS = 7_000L

/**
 * Ends a broadcast once: when its work is done, or when time is up, whichever comes first. Work
 * queued behind other broadcasts, paced at [POST_GAP_MILLIS] a post, must never keep the broadcast
 * open until Android reports the app as not responding.
 */
internal class BroadcastHandoff(private val finish: () -> Unit) {
    private val finished = java.util.concurrent.atomic.AtomicBoolean(false)

    fun end() {
        if (finished.compareAndSet(false, true)) finish()
    }
}

private val deadlines = java.util.concurrent.Executors.newSingleThreadScheduledExecutor()

private fun BroadcastReceiver.inBackground(work: () -> Unit) {
    val pending = goAsync()
    val handoff = BroadcastHandoff { pending.finish() }
    deadlines.schedule({ handoff.end() }, BROADCAST_GIVE_UP_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)
    worker.execute {
        try {
            work()
        } finally {
            handoff.end()
        }
    }
}

/** Android tells the default phone app how many missed calls to show. Only the system can send this. */
class MissedCallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TelecomManager.ACTION_SHOW_MISSED_CALLS_NOTIFICATION) return
        val alert = missedAlert(
            intent.getIntExtra(TelecomManager.EXTRA_NOTIFICATION_COUNT, 0),
            intent.getStringExtra(TelecomManager.EXTRA_NOTIFICATION_PHONE_NUMBER),
        )
        val app = context.applicationContext
        inBackground { MissedCallNotifications(app).follow(alert) }
    }
}

/**
 * A swiped notification counts as seen, unless the phone was locked: the lock screen may have hidden
 * the number, so then it is put back, silently. Only this app can reach this.
 */
class MissedCallDismissedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val caller = readCaller(intent) ?: return
        val app = context.applicationContext
        val locked = app.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        inBackground {
            val notifications = MissedCallNotifications(app)
            if (locked) notifications.restore(caller) else notifications.seen(caller)
        }
    }
}

private const val EXTRA_NUMBER = "dev.smartdialer.extra.MISSED_NUMBER"
private const val EXTRA_COUNT = "dev.smartdialer.extra.MISSED_COUNT"
private const val EXTRA_ROWS = "dev.smartdialer.extra.MISSED_ROWS"
private const val EXTRA_TIME = "dev.smartdialer.extra.MISSED_TIME"
private const val EXTRA_OTHERS = "dev.smartdialer.extra.MISSED_OTHERS"

/** The data keeps each caller's intents apart; the extras say which calls they are about. */
private fun Intent.about(caller: MissedCaller): Intent = setData(Uri.fromParts("missed", caller.tag, null))
    .putExtra(EXTRA_NUMBER, caller.number)
    .putExtra(EXTRA_COUNT, caller.count)
    .putExtra(EXTRA_ROWS, caller.ids.toLongArray())
    .putExtra(EXTRA_TIME, caller.time)
    .putExtra(EXTRA_OTHERS, caller.others)

private fun readCaller(intent: Intent): MissedCaller? {
    val rows = intent.getLongArrayExtra(EXTRA_ROWS) ?: return null
    return MissedCaller(
        intent.getStringExtra(EXTRA_NUMBER),
        intent.getIntExtra(EXTRA_COUNT, 1),
        rows.toList(),
        intent.getLongExtra(EXTRA_TIME, 0),
        intent.getBooleanExtra(EXTRA_OTHERS, false),
    )
}

/** The missed call notifications and the call log behind them. Not for the main thread. */
private class MissedCallNotifications(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    fun follow(alert: MissedAlert) {
        val unseen = unseenCalls()
        when (alert) {
            // Checked against the log: a call missed this very moment must stay up.
            MissedAlert.Clear -> finishedTags(shownTags(), unseen).forEach { manager.cancel(it, ID_MISSED) }

            is MissedAlert.Show -> {
                if (!unseen.isNullOrEmpty()) {
                    finishedTags(shownTags(), unseen).forEach { manager.cancel(it, ID_MISSED) }
                }
                postAll(missedPlan(missedCallers(unseen, alert, System.currentTimeMillis())))
            }
        }
    }

    /** Posts what differs, and once more what Android turns out not to have kept. */
    private fun postAll(planned: List<MissedCaller>) {
        val started = SystemClock.elapsedRealtime()
        val first = missedPosts(planned, shown())
        if (first.isEmpty()) return
        first.forEach { post(it) }
        Thread.sleep(SETTLE_MILLIS)
        for (dropped in missedPosts(planned, shown())) {
            if (SystemClock.elapsedRealtime() - started > RETRY_UNTIL_MILLIS) return
            post(dropped)
        }
    }

    /** Puts back, silently, what stands for [dismissed] now. */
    fun restore(dismissed: MissedCaller) {
        missedAgain(dismissed, unseenCalls())?.let { post(it, again = true) }
    }

    private fun shown(): Map<String, ShownMissed> = manager.activeNotifications
        .filter { it.id == ID_MISSED && it.tag != null }
        .associate { it.tag to ShownMissed(it.notification.number, it.notification.`when`) }

    /** The contact's name, where contacts may be read. */
    @Suppress("TooGenericExceptionCaught")
    private fun nameOf(number: String): String? = try {
        runBlocking {
            withTimeoutOrNull(NAME_MILLIS) { context.appGraph.androidData.contacts.lookup(PhoneNumber(number))?.name }
        }?.takeIf { it.isNotBlank() }
    } catch (e: Exception) {
        Log.w(TAG, "Could not look up a caller: ${e.javaClass.simpleName}")
        null
    }

    /** [again] puts back a notification the user could not have read, without a sound. */
    private fun post(caller: MissedCaller, again: Boolean = false) {
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_MISSED,
                context.getString(R.string.channel_missed_calls),
                NotificationManager.IMPORTANCE_DEFAULT,
            ),
        )
        val summary = context.resources.getQuantityString(R.plurals.missed_calls, caller.count, caller.count)
        val number = caller.number
        fun builder() = Notification.Builder(context, CHANNEL_MISSED)
            .setSmallIcon(R.drawable.ic_stat_missed)
            .setCategory(Notification.CATEGORY_MISSED_CALL)
            .setWhen(caller.time)
            .setShowWhen(true)
        // Android may send the same calls again, for instance after a restart.
        val alreadyUp = manager.activeNotifications.any {
            it.id == ID_MISSED && it.tag == caller.tag && it.notification.number >= caller.count
        }
        val title = when {
            caller.others ->
                context.resources.getQuantityString(R.plurals.missed_calls_others, caller.count, caller.count)

            number == null -> context.getString(R.string.missed_call_no_number)

            else -> nameOf(number) ?: phoneNumberFormat(context).display(PhoneNumber(number))
        }
        val notification = builder()
            // Who called is the title, so that it shows even when notifications are bundled.
            .setContentTitle(title)
            .setContentText(if (caller.others) context.getString(R.string.missed_calls_others_text) else summary)
            .setNumber(caller.count)
            .setAutoCancel(true)
            .setOnlyAlertOnce(alreadyUp)
            // A locked screen set to hide sensitive content shows no number.
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(builder().setContentTitle(summary).build())
            .setContentIntent(MissedCallActivity.intent(context, MissedCallActivity.ACTION_OPEN, caller))
            .setDeleteIntent(
                PendingIntent.getBroadcast(
                    context,
                    0,
                    Intent(context, MissedCallDismissedReceiver::class.java).about(caller),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
        // A grouped notification that leaves alerting to its group's summary makes no sound.
        if (again) notification.setGroup(QUIET_GROUP).setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
        if (number != null && safeToCallBack(number)) {
            notification.addAction(
                Notification.Action.Builder(
                    null,
                    context.getString(R.string.missed_call_back),
                    MissedCallActivity.intent(context, MissedCallActivity.ACTION_CALL_BACK, caller),
                ).setAuthenticationRequired(true).build(),
            )
        }
        pacer.awaitTurn()
        manager.notify(caller.tag, ID_MISSED, notification.build())
    }

    /**
     * Takes one caller's notification down and records those calls as seen, so that they do not come
     * back after a restart. Android's own count is reset only once no call is left unseen.
     */
    fun seen(caller: MissedCaller) {
        manager.cancel(caller.tag, ID_MISSED)
        if (caller.ids.isEmpty()) return
        try {
            val seen = ContentValues().apply {
                put(CallLog.Calls.NEW, 0)
                put(CallLog.Calls.IS_READ, 1)
            }
            context.contentResolver.update(
                CallLog.Calls.CONTENT_URI,
                seen,
                // Only numbers go into the list, so nothing needs quoting.
                "${CallLog.Calls._ID} IN (${caller.ids.joinToString(",")})",
                null,
            )
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not mark missed calls as seen: ${e.javaClass.simpleName}")
            return
        }
        if (unseenCalls()?.isEmpty() == true) cancelSystemCount()
    }

    // Android lets the default phone app call this; its permission, MODIFY_PHONE_STATE, is one no
    // other app can hold. So the role is checked first, and a refusal is still caught.
    @SuppressLint("MissingPermission")
    private fun cancelSystemCount() {
        val telecom = context.getSystemService(TelecomManager::class.java) ?: return
        if (telecom.defaultDialerPackage != context.packageName) return
        try {
            telecom.cancelMissedCallsNotification()
        } catch (e: SecurityException) {
            Log.w(TAG, "Not allowed to clear missed calls")
        }
    }

    private fun shownTags(): List<String> =
        manager.activeNotifications.filter { it.id == ID_MISSED }.mapNotNull { it.tag }

    /** The missed calls not yet seen, newest first, or null when the call log cannot be read. */
    private fun unseenCalls(): List<MissedRow>? = try {
        context.contentResolver.query(
            CallLog.Calls.CONTENT_URI,
            arrayOf(
                CallLog.Calls._ID,
                CallLog.Calls.NUMBER,
                CallLog.Calls.NUMBER_PRESENTATION,
                CallLog.Calls.DATE,
            ),
            "${CallLog.Calls.TYPE} = ? AND ${CallLog.Calls.NEW} = 1 AND " +
                "(${CallLog.Calls.IS_READ} = 0 OR ${CallLog.Calls.IS_READ} IS NULL)",
            arrayOf(CallLog.Calls.MISSED_TYPE.toString()),
            "${CallLog.Calls.DATE} DESC",
        )?.use { rows ->
            buildList {
                while (rows.moveToNext()) {
                    // The call log and Telecom number their presentations alike.
                    add(MissedRow(rows.getLong(0), shownNumber(rows.getString(1), rows.getInt(2)), rows.getLong(3)))
                }
            }
        }
    } catch (e: RuntimeException) {
        Log.w(TAG, "Could not read missed calls: ${e.javaClass.simpleName}")
        null
    }
}

/**
 * Handles taps on a missed call notification, with nothing of its own to see. It is not exported,
 * so no other app can make it place a call. "Call back" goes the way the keypad's calls do, and the
 * screen stays, unseen, until that is answered.
 */
class MissedCallActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A screen Android builds again must not call again.
        if (savedInstanceState != null) {
            finish()
            return
        }
        val caller = readCaller(intent)
        val number = caller?.number
        if (intent.action == ACTION_CALL_BACK && number != null && safeToCallBack(number)) {
            callBack(caller, number)
            return
        }
        if (caller != null) markSeen(caller)
        if (caller?.others == true) {
            // Several callers: the call history shows them all.
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        } else {
            openKeypad(number)
        }
        finish()
    }

    private fun callBack(caller: MissedCaller, number: String) {
        val asked = appGraph.outsideCalls.call(PhoneNumber(number)) { result, simUnknown ->
            if (simUnknown) say(EverydayR.string.everyday_keypad_sim_unknown)
            if (callWentOut(result)) {
                markSeen(caller)
            } else {
                // The notification stays and the number is put in front of the user, so that the
                // call can be tried again. The keypad says why when calls are not allowed.
                if (result is PlaceResult.Failed) say(R.string.call_failed)
                openKeypad(number)
            }
            finish()
        }
        if (!asked) finish()
    }

    private fun markSeen(caller: MissedCaller) {
        val app = applicationContext
        worker.execute { MissedCallNotifications(app).seen(caller) }
    }

    private fun say(message: Int) = Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show()

    private fun openKeypad(number: String?) {
        val dial = Intent(this, MainActivity::class.java)
            .setAction(Intent.ACTION_DIAL)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (number != null) dial.data = Uri.fromParts(PhoneAccount.SCHEME_TEL, number, null)
        startActivity(dial)
    }

    internal companion object {
        const val ACTION_OPEN = "dev.smartdialer.action.OPEN_MISSED_CALL"
        const val ACTION_CALL_BACK = "dev.smartdialer.action.CALL_BACK"

        fun intent(context: Context, action: String, caller: MissedCaller): PendingIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MissedCallActivity::class.java).setAction(action).about(caller),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
