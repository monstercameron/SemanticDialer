package dev.smartdialer.phone

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.PowerManager
import android.telecom.Connection
import android.telecom.PhoneAccount
import android.util.Log
import dev.smartdialer.R
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.ui.format.phoneNumberFormat

private const val TAG = "SmartDialerCalls"

private const val CHANNEL_INCOMING = "calls_incoming"
private const val CHANNEL_CURRENT = "calls_current"

private const val ID_ONGOING = 1
private const val ID_INCOMING_BANNER = 2
private const val ID_INCOMING_QUIET = 3

/** What to say about the carrier's check, as a string resource. Nothing when it did not check. */
internal fun verificationText(status: Int): Int? = when (status) {
    Connection.VERIFICATION_STATUS_PASSED -> R.string.notification_caller_verified
    Connection.VERIFICATION_STATUS_FAILED -> R.string.notification_caller_check_failed
    else -> null
}

/** Removes call notifications left behind by a process that ended during a call. */
internal fun clearCallNotifications(context: Context) {
    val manager = context.getSystemService(NotificationManager::class.java) ?: return
    manager.cancel(ID_ONGOING)
    manager.cancel(ID_INCOMING_BANNER)
    manager.cancel(ID_INCOMING_QUIET)
}

/**
 * Keeps Android's call notifications in step with the live calls, and makes [service] a foreground
 * service while a call rings or is under way. The service plays the ringtone itself (see
 *
inging/), so the channels have no sound and no vibration.
 */
internal class CallNotifications(private val service: Service) {
    private val manager = service.getSystemService(NotificationManager::class.java)
    private val power = service.getSystemService(PowerManager::class.java)
    private val keyguard = service.getSystemService(KeyguardManager::class.java)
    private var shown: AlertPlan? = null
    private var screenAction: PendingIntent? = null

    init {
        createChannels()
        clearCallNotifications(service)
    }

    /** Brings the notifications up to date, and opens the call screen if only that can show a call. */
    fun update(calls: List<CallSnapshot>, callScreenShown: Boolean) {
        val screen = ScreenSituation(
            callScreenShown,
            power.isInteractive,
            keyguard.isKeyguardLocked,
            doNotDisturb = manager.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL,
        )
        val canAlert = incomingCanAlert()
        val before = shown
        val plan = planAlerts(calls, screen, before, canAlert)
        val oldKey = before?.incoming?.call?.key
        if (oldKey != null && oldKey != plan.incoming?.call?.key) revokeScreen(oldKey)
        shown = plan
        var open = mustOpenScreen(before, plan, screen, canAlert)
        if (!show(before, plan) && !callScreenShown && plan.incoming?.call?.held != true) open = true
        if (open) DialerInCallService.showCall(service)
    }

    /**
     * Posts what changed. The notification of [foregroundOf] runs the service in the foreground,
     * which ringing needs from Android 17, so it is put up before any that stopped being it is
     * taken down. Returns false when Android refused the ringing notification.
     */
    private fun show(before: AlertPlan?, plan: AlertPlan): Boolean {
        val front = foregroundOf(plan)
        val frontBefore = before?.let(::foregroundOf)
        val moved = front != frontBefore
        var rang = true
        when (front) {
            Foreground.Ongoing -> if (moved || plan.ongoing != before?.ongoing) showOngoing(plan.ongoing)

            Foreground.Incoming -> if (moved || plan.incoming != before?.incoming) {
                rang = showIncoming(plan.incoming, foreground = true)
            }

            null -> service.stopForeground(Service.STOP_FOREGROUND_REMOVE)
        }
        if (front != Foreground.Ongoing && before?.ongoing != null) manager.cancel(ID_ONGOING)
        if (front != Foreground.Incoming && (plan.incoming != before?.incoming || frontBefore == Foreground.Incoming)) {
            rang = showIncoming(plan.incoming, foreground = false)
        }
        return rang
    }

    /** Takes every call notification down. */
    fun clear() {
        shown?.incoming?.call?.key?.let(::revokeScreen)
        shown = null
        service.stopForeground(Service.STOP_FOREGROUND_REMOVE)
        clearCallNotifications(service)
    }

    private fun createChannels() {
        val incoming = NotificationChannel(
            CHANNEL_INCOMING,
            service.getString(R.string.channel_incoming_calls),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        val current = NotificationChannel(
            CHANNEL_CURRENT,
            service.getString(R.string.channel_current_calls),
            NotificationManager.IMPORTANCE_LOW,
        ).apply { setShowBadge(false) }
        manager.createNotificationChannels(listOf(incoming, current))
    }

    private fun incomingCanAlert(): Boolean {
        val channel = manager.getNotificationChannel(CHANNEL_INCOMING)
        return manager.areNotificationsEnabled() &&
            channel != null && channel.importance >= NotificationManager.IMPORTANCE_HIGH
    }

    /** Returns false when Android refused the notification. */
    private fun showIncoming(alert: IncomingAlert?, foreground: Boolean): Boolean {
        if (alert == null) {
            manager.cancel(ID_INCOMING_BANNER)
            manager.cancel(ID_INCOMING_QUIET)
            return true
        }
        // Two ids, so that changing between them takes the old banner away at once.
        val id = if (alert.loud) ID_INCOMING_BANNER else ID_INCOMING_QUIET
        val other = if (alert.loud) ID_INCOMING_QUIET else ID_INCOMING_BANNER
        if (foreground && startForeground(id, { incoming(alert) })) {
            manager.cancel(other)
            return true
        }
        // Without the foreground, no earlier notification may hold on to it.
        if (foreground) service.stopForeground(Service.STOP_FOREGROUND_REMOVE)
        manager.cancel(other)
        return try {
            manager.notify(id, incoming(alert))
            true
        } catch (refused: RuntimeException) {
            Log.w(TAG, "Incoming call notification refused", refused)
            false
        }
    }

    private fun startForeground(id: Int, notification: () -> Notification): Boolean = try {
        service.startForeground(id, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL)
        true
    } catch (refused: RuntimeException) {
        Log.w(TAG, "Could not run the call in the foreground", refused)
        false
    }

    private fun showOngoing(alert: OngoingAlert?) {
        if (alert == null) return
        if (startForeground(ID_ONGOING) { ongoing(alert, fullScreen = false) }) return
        // Outside a foreground service Android accepts this style only with a full-screen intent.
        // The quiet channel keeps it from opening anything.
        try {
            manager.notify(ID_ONGOING, ongoing(alert, fullScreen = true))
        } catch (alsoRefused: RuntimeException) {
            Log.w(TAG, "Ongoing call notification refused", alsoRefused)
        }
    }

    private fun incoming(alert: IncomingAlert): Notification {
        val call = alert.call
        val channel = if (alert.loud) CHANNEL_INCOMING else CHANNEL_CURRENT
        fun style(caller: Person) = Notification.CallStyle.forIncomingCall(
            caller,
            buttonIntent(NotificationAction.Decline, call.key),
            answerIntent(service, call.key),
        )
        val caller = person(call)
        val named = style(caller)
        verificationText(call.verification)?.let { named.setVerificationText(service.getString(it)) }
        val open = screenIntent(call.key)
        val screen = if (call.canScreen) {
            val action = screeningIntent(service, call.key).also { screenAction = it }
            Notification.Action.Builder(
                null,
                service.getString(R.string.notification_screen_call),
                action,
            ).build()
        } else {
            revokeScreen(call.key)
            null
        }
        fun incomingBuilder() = builder(channel).apply { screen?.let { addAction(it) } }
        return incomingBuilder()
            .setStyle(named)
            // Do Not Disturb looks for the caller here when deciding whom to let through.
            .addPerson(caller)
            // The same buttons, without saying who is calling.
            .setPublicVersion(incomingBuilder().setStyle(style(unnamed())).build())
            .setContentIntent(open)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .setFullScreenIntent(open, true)
            .build()
    }

    private fun revokeScreen(key: Int) {
        LiveCalls.screens.revoke(key)
        runCatching { screenAction?.cancel() }
        screenAction = null
    }

    private fun ongoing(alert: OngoingAlert, fullScreen: Boolean): Notification {
        val call = alert.call
        val open = screenIntent(call.key)
        val text = when (alert.status) {
            OngoingStatus.ChooseSim -> R.string.notification_choose_sim
            OngoingStatus.Calling -> R.string.notification_calling
            OngoingStatus.Active -> R.string.notification_on_call
            OngoingStatus.OnHold -> R.string.notification_on_hold
        }
        val connected = call.connectedAt > 0
        fun shared(caller: Person) = builder(CHANNEL_CURRENT)
            .setStyle(
                Notification.CallStyle.forOngoingCall(
                    caller,
                    buttonIntent(NotificationAction.HangUp, call.key),
                ),
            )
            .setContentText(service.getString(text))
            .setContentIntent(open)
            .setWhen(if (connected) call.connectedAt else System.currentTimeMillis())
            .setShowWhen(connected)
            .setUsesChronometer(connected)
        val caller = person(call)
        return shared(caller)
            .addPerson(caller)
            .setPublicVersion(shared(unnamed()).build())
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .apply { if (fullScreen) setFullScreenIntent(open, false) }
            .build()
    }

    // Private, so that a lock screen set to hide sensitive content shows the public version.
    private fun builder(channel: String) = Notification.Builder(service, channel)
        .setSmallIcon(R.drawable.ic_stat_call)
        .setOngoing(true)
        .setCategory(Notification.CATEGORY_CALL)
        .setVisibility(Notification.VISIBILITY_PRIVATE)

    private fun person(call: CallSnapshot): Person {
        val person = Person.Builder().setName(callerName(call)).setImportant(true)
        // The address is the number as it is; only what is shown is formatted.
        call.number?.let { person.setUri(Uri.fromParts(PhoneAccount.SCHEME_TEL, it, null).toString()) }
        // The still picture of their portrait. The public version of a notification never has it.
        call.picture?.let { person.setIcon(Icon.createWithBitmap(it)) }
        return person.build()
    }

    /** The contact's name, else the number as the user reads it, or why there is none. */
    private fun callerName(call: CallSnapshot): String {
        val number = call.number
        return when {
            call.conference -> service.getString(R.string.notification_conference_call)
            number == null -> service.getString(R.string.notification_hidden_number)
            else -> call.name ?: phoneNumberFormat(service).display(PhoneNumber(number))
        }
    }

    private fun unnamed() =
        Person.Builder().setName(service.getString(R.string.notification_private_caller)).setImportant(true).build()

    private fun screenIntent(key: Int): PendingIntent = screenIntent(service, key)

    private fun buttonIntent(action: NotificationAction, key: Int): PendingIntent =
        buttonIntent(service, action, checkNotNull(LiveCalls.byKey(key)))
}

/**
 * Opens the call screen, and only that: Android sends this by itself as the full-screen intent, so
 * it never answers (see [answerIntent]).
 */
internal fun screenIntent(context: Context, key: Int): PendingIntent = PendingIntent.getActivity(
    context,
    key,
    Intent(context, CallActivity::class.java)
        .putExtra(EXTRA_CALL_KEY, key)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
)

/** The Decline or Hang up button of a notification about this live call. */
internal fun buttonIntent(context: Context, action: NotificationAction, call: LiveCall): PendingIntent {
    val ticket = call.actionTickets.ticketFor(action)
    return PendingIntent.getBroadcast(
        context,
        call.key,
        Intent(context, CallActionReceiver::class.java)
            .setAction(action.name)
            // Extras do not distinguish PendingIntents. An old button must keep its own identity.
            .setData(Uri.fromParts("smartdialer-call-action", ticket, null))
            .putExtra(EXTRA_CALL_KEY, call.key)
            .putExtra(EXTRA_ACTION_TICKET, ticket),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT,
    )
}
