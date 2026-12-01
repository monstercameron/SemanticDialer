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
 * service while a call is under way. The system plays the ringtone, so both channels are silent.
 */
internal class CallNotifications(private val service: Service) {
    private val manager = service.getSystemService(NotificationManager::class.java)
    private val power = service.getSystemService(PowerManager::class.java)
    private val keyguard = service.getSystemService(KeyguardManager::class.java)
    private var shown: AlertPlan? = null

    init {
        createChannels()
        clearCallNotifications(service)
    }

    /** Brings the notifications up to date, and opens the call screen if only that can show a call. */
    fun update(calls: List<CallSnapshot>, callScreenShown: Boolean) {
        val screen = ScreenSituation(callScreenShown, power.isInteractive, keyguard.isKeyguardLocked)
        val canAlert = incomingCanAlert()
        val before = shown
        val plan = planAlerts(calls, screen, before, canAlert)
        shown = plan
        var open = mustOpenScreen(before, plan, screen, canAlert)
        if (plan.ongoing != before?.ongoing) showOngoing(plan.ongoing)
        if (plan.incoming != before?.incoming && !showIncoming(plan.incoming) && !callScreenShown) open = true
        if (open) DialerInCallService.showCall(service)
    }

    /** Takes every call notification down. */
    fun clear() {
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
    private fun showIncoming(alert: IncomingAlert?): Boolean {
        if (alert == null) {
            manager.cancel(ID_INCOMING_BANNER)
            manager.cancel(ID_INCOMING_QUIET)
            return true
        }
        // Two ids, so that changing between them takes the old banner away at once.
        val id = if (alert.loud) ID_INCOMING_BANNER else ID_INCOMING_QUIET
        manager.cancel(if (alert.loud) ID_INCOMING_QUIET else ID_INCOMING_BANNER)
        return try {
            manager.notify(id, incoming(alert))
            true
        } catch (refused: RuntimeException) {
            Log.w(TAG, "Incoming call notification refused", refused)
            false
        }
    }

    private fun showOngoing(alert: OngoingAlert?) {
        if (alert == null) {
            service.stopForeground(Service.STOP_FOREGROUND_REMOVE)
            manager.cancel(ID_ONGOING)
            return
        }
        try {
            service.startForeground(
                ID_ONGOING,
                ongoing(alert, fullScreen = false),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL,
            )
        } catch (refused: RuntimeException) {
            Log.w(TAG, "Could not run the call in the foreground", refused)
            // Outside a foreground service Android accepts this style only with a full-screen
            // intent. The quiet channel keeps it from opening anything.
            try {
                manager.notify(ID_ONGOING, ongoing(alert, fullScreen = true))
            } catch (alsoRefused: RuntimeException) {
                Log.w(TAG, "Ongoing call notification refused", alsoRefused)
            }
        }
    }

    private fun incoming(alert: IncomingAlert): Notification {
        val call = alert.call
        val channel = if (alert.loud) CHANNEL_INCOMING else CHANNEL_CURRENT
        fun style(caller: Person) = Notification.CallStyle.forIncomingCall(
            caller,
            buttonIntent(NotificationAction.Decline, call.key),
            screenIntent(call.key, CallActivity.ACTION_ANSWER),
        )
        val caller = person(call)
        val named = style(caller)
        verificationText(call.verification)?.let { named.setVerificationText(service.getString(it)) }
        val open = screenIntent(call.key)
        return builder(channel)
            .setStyle(named)
            // Do Not Disturb looks for the caller here when deciding whom to let through.
            .addPerson(caller)
            // The same buttons, without saying who is calling.
            .setPublicVersion(builder(channel).setStyle(style(unnamed())).build())
            .setContentIntent(open)
            .setFullScreenIntent(open, true)
            .build()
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
        return person.build()
    }

    /** The number as the user reads it, or why there is none. */
    private fun callerName(call: CallSnapshot): String {
        val number = call.number
        return when {
            call.conference -> service.getString(R.string.notification_conference_call)
            number == null -> service.getString(R.string.notification_hidden_number)
            else -> phoneNumberFormat(service).display(PhoneNumber(number))
        }
    }

    private fun unnamed() =
        Person.Builder().setName(service.getString(R.string.notification_private_caller)).setImportant(true).build()

    /** Opens the call screen. Answering must open it directly, not by way of a receiver. */
    private fun screenIntent(key: Int, action: String? = null): PendingIntent = PendingIntent.getActivity(
        service,
        key,
        Intent(service, CallActivity::class.java)
            .setAction(action)
            .putExtra(EXTRA_CALL_KEY, key)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun buttonIntent(action: NotificationAction, key: Int): PendingIntent = PendingIntent.getBroadcast(
        service,
        key,
        Intent(service, CallActionReceiver::class.java).setAction(action.name).putExtra(EXTRA_CALL_KEY, key),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
