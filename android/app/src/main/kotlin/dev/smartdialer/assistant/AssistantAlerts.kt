// Getting the user's attention for a call the assistant has answered: Android no longer rings for
// it, so the app plays its own ringtone, shows a full-screen notification and opens the call screen.

package dev.smartdialer.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.content.Context
import android.content.Intent
import android.util.Log
import dev.smartdialer.R
import dev.smartdialer.appGraph
import dev.smartdialer.domain.assistant.RingReason
import dev.smartdialer.domain.assistant.UserAlert
import dev.smartdialer.model.CallId
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.phone.CallActionReceiver
import dev.smartdialer.phone.CallActivity
import dev.smartdialer.phone.DialerInCallService
import dev.smartdialer.phone.EXTRA_CALL_KEY
import dev.smartdialer.phone.LiveCalls
import dev.smartdialer.phone.NotificationAction
import dev.smartdialer.phone.answerIntent
import dev.smartdialer.phone.callKey
import dev.smartdialer.ringing.CallAlertRinger
import dev.smartdialer.ui.format.phoneNumberFormat

private const val TAG = "SmartDialerAssistant"
private const val CHANNEL_ALERT = "assistant_ringing"
private const val ID_ALERT = 40

/** What the phone can do to get attention. Each may fail on its own. */
internal interface AlertDevice {
    /** Starts the ringtone and vibration, as far as the phone's ring mode and Do Not Disturb allow. */
    fun sound(call: CallId)

    fun quiet(call: CallId)

    /** Posts or replaces the notification. False when it cannot be seen. */
    fun show(call: CallId, reason: RingReason): Boolean

    fun hide()

    fun openScreen()
}

/** [UserAlert] by [device]. Main thread only. */
internal class RingingAlert(private val device: AlertDevice, private val log: (String) -> Unit = { Log.w(TAG, it) }) :
    UserAlert {
    private var ringing: CallId? = null

    override fun ring(call: CallId, reason: RingReason) {
        val again = ringing == call
        if (!again) ringing?.let(::stop)
        ringing = call
        val shown = attempt { device.show(call, reason) } == true
        if (again) return
        val sounded = attempt { device.sound(call) } != null
        val opened = attempt { device.openScreen() } != null
        // With no way at all to reach the user, the assistant must not wait for them.
        if (!shown && !sounded && !opened) {
            ringing = null
            error("The user could not be alerted.")
        }
    }

    override fun stop(call: CallId) {
        if (ringing != call) return
        ringing = null
        attempt { device.quiet(call) }
        attempt { device.hide() }
    }

    /** Whatever rings stops: for when the calls are gone. */
    fun stopAll() {
        ringing?.let(::stop)
    }

    @Suppress("TooGenericExceptionCaught")
    private fun <T> attempt(action: () -> T): T? = try {
        action()
    } catch (e: RuntimeException) {
        log("Part of an alert failed: ${e.javaClass.simpleName}")
        null
    }
}

/** The real [AlertDevice]. [ringer] rings as for an incoming call, with what is known of the call. */
internal class AndroidAlertDevice(private val context: Context, private val ringer: CallAlertRinger) : AlertDevice {
    private val manager get() = checkNotNull(context.getSystemService(NotificationManager::class.java))

    override fun sound(call: CallId) = ringer.ring(call)

    override fun quiet(call: CallId) = ringer.stop(call)

    override fun show(call: CallId, reason: RingReason): Boolean {
        val key = callKey(call) ?: return false
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ALERT,
                context.getString(R.string.channel_assistant_ringing),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                // The app rings by itself.
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            },
        )
        val open = activity(key)
        val hangUp = PendingIntent.getBroadcast(
            context,
            key,
            Intent(context, CallActionReceiver::class.java)
                .setAction(NotificationAction.HangUp.name)
                .putExtra(EXTRA_CALL_KEY, key),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val number = LiveCalls.byKey(key)?.number
        val name = number?.let {
            context.appGraph.callNames.nameOf(it) ?: phoneNumberFormat(context).display(PhoneNumber(it))
        } ?: context.getString(R.string.notification_hidden_number)
        fun builder(who: String) = Notification.Builder(context, CHANNEL_ALERT)
            .setSmallIcon(R.drawable.ic_stat_call)
            .setStyle(
                Notification.CallStyle.forIncomingCall(
                    Person.Builder().setName(who).setImportant(true).build(),
                    hangUp,
                    answerIntent(context, key),
                ),
            )
            .setContentText(context.getString(reasonText(reason)))
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_CALL)
        val notification = builder(name)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(builder(context.getString(R.string.notification_private_caller)).build())
            .setContentIntent(open)
            .setFullScreenIntent(open, true)
            .build()
        manager.notify(ID_ALERT, notification)
        val channel = manager.getNotificationChannel(CHANNEL_ALERT)
        return manager.areNotificationsEnabled() &&
            channel != null && channel.importance != NotificationManager.IMPORTANCE_NONE
    }

    override fun hide() = manager.cancel(ID_ALERT)

    override fun openScreen() = DialerInCallService.showCall(context)

    /** Opens the call screen and nothing else: Android sends this by itself as the full-screen intent. */
    private fun activity(key: Int): PendingIntent = PendingIntent.getActivity(
        context,
        key,
        Intent(context, CallActivity::class.java)
            .putExtra(EXTRA_CALL_KEY, key)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun reasonText(reason: RingReason): Int = when (reason) {
        RingReason.CallerAnswered -> R.string.assistant_ring_answered
        RingReason.CallerSilent -> R.string.assistant_ring_silent
        RingReason.TimeLimit -> R.string.assistant_ring_time
        is RingReason.RecordingRefused -> R.string.assistant_ring_not_recorded
        is RingReason.Failed -> R.string.assistant_ring_failed
        RingReason.Emergency -> R.string.assistant_ring_emergency
        RingReason.CouldNotEnd -> R.string.assistant_ring_not_ended
    }
}
