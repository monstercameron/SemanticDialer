// Android's own ringing of one call, for when Do Not Disturb would drop all the app plays. A call
// notification is posted, and Android decides by its Do Not Disturb rules whether to sound it, and
// plays it itself: the app's players are muted for ringtones in priority mode, Android's are not.
//
// What it takes for Android to ring this on the ring volume, as an incoming call does:
// - Only a notification with the call style keeps the ringtone usage of its channel. Android 16 and
//   later (the notification service's channel extractor) rewrites that usage of any other
//   notification to a plain notification's, which follows the notification volume: it could then be
//   louder than the ring volume, and silent while that volume is nothing.
// - A call style notification is posted only with a full-screen intent or as a foreground
//   service's notification; otherwise Android drops it with a log line. The intent is given with
//   the low flag on a channel too quiet for it to be sent, so it opens nothing by itself. Android
//   also accepts a CallStyle notification when it has stripped a denied full-screen intent.
//
// What it cannot do: Android limits how often one app may alert (its notification cooldown, which
// no setting of the app turns off, and which exempts only alarms and emergency alerts). See
// docs/planning/telecom.md.

package dev.smartdialer.feature.sound.device

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.content.Context
import android.net.Uri
import android.provider.Settings
import android.telecom.PhoneAccount
import dev.smartdialer.feature.sound.R
import dev.smartdialer.model.CallId
import dev.smartdialer.model.PhoneNumber

/** Has Android ring for a call. Call it on the main thread. */
interface SystemRing {
    /**
     * Asks Android to sound, vibrate or both for the call [call] from [number], until [cancel]. False
     * when it cannot be asked: the channel is off, or the call has no buttons
     * ([SystemRingButtonsFor]). True does not say that it is heard, or even that it has been taken:
     * see [isUp].
     */
    fun start(call: CallId, number: PhoneNumber?, sound: Boolean, vibrate: Boolean): Boolean

    /**
     * Whether Android has taken the notification that [start] posted and still shows it. False
     * before it has, and when it dropped the notification, which it does without telling the app.
     */
    val isUp: Boolean

    /** Ends what this object started. Safe to repeat. */
    fun cancel()
}

/** For a ringer that cannot ask Android. */
internal object NoSystemRing : SystemRing {
    override fun start(call: CallId, number: PhoneNumber?, sound: Boolean, vibrate: Boolean) = false

    override val isUp = false

    override fun cancel() = Unit
}

/**
 * What the notification of a ringing call does when it is tapped or its buttons are pressed. Only
 * the call service knows how, so it supplies them.
 */
class SystemRingButtons(val open: PendingIntent, val answer: PendingIntent, val decline: PendingIntent)

/** The buttons of the call [of], or null for a call it does not know. */
fun interface SystemRingButtonsFor {
    fun of(call: CallId): SystemRingButtons?
}

/** The [SystemRing] of the phone. It uses the phone's default ringtone, not the person's. */
fun androidSystemRing(context: Context, buttons: SystemRingButtonsFor = SystemRingButtonsFor { null }): SystemRing =
    NotificationSystemRing(context.applicationContext, buttons)

internal const val SYSTEM_RING_TAG = "sound_system_ring"
private const val NOTIFICATION_ID = 1

/** Should the app die while a call rings, Android ends the noise after this long. */
private const val LONGEST_MILLIS = 120_000L

private const val BUZZ_MILLIS = 1_000L

/** A channel's sound and vibration cannot be changed once made, so there is one of each kind. */
internal enum class SystemRingChannel(val id: String, val sound: Boolean, val vibrate: Boolean, val title: Int) {
    Both("sound_system_ring", true, true, R.string.sound_system_ring_channel),
    Sound("sound_system_ring_sound", true, false, R.string.sound_system_ring_channel_sound),
    Vibrate("sound_system_ring_vibrate", false, true, R.string.sound_system_ring_channel_vibrate),
    ;

    companion object {
        /** The channel for what is wanted, or null when nothing is. */
        fun of(sound: Boolean, vibrate: Boolean) = entries.firstOrNull { it.sound == sound && it.vibrate == vibrate }
    }
}

/** The tag of the notification for [call]: one for each call, so that no call updates another's. */
internal fun systemRingTag(call: CallId) = "$SYSTEM_RING_TAG:${call.value}"

private class NotificationSystemRing(private val context: Context, private val buttons: SystemRingButtonsFor) :
    SystemRing {
    private val manager = context.getSystemService(NotificationManager::class.java)

    /** The tag of the notification that is up and is this object's, so that it ends no other's. */
    private var posted: String? = null

    override val isUp: Boolean
        get() {
            val tag = posted ?: return false
            return try {
                manager?.activeNotifications?.any { it.tag == tag && it.id == NOTIFICATION_ID } == true
            } catch (_: RuntimeException) {
                false
            }
        }

    // A notification that cannot be made or taken, for whatever reason, only means no ringing.
    @Suppress("TooGenericExceptionCaught")
    override fun start(call: CallId, number: PhoneNumber?, sound: Boolean, vibrate: Boolean): Boolean {
        val kind = SystemRingChannel.of(sound, vibrate)
        val actions = buttons.of(call)
        if (manager == null || kind == null || actions == null) return false
        // Android accepts CallStyle when a full-screen intent was requested but denied.
        // It can also exempt a managed call from the app's notification permission.
        return try {
            manager.createNotificationChannel(channel(kind))
            val channel = manager.getNotificationChannel(kind.id) ?: return false
            val canSound = kind.sound && channel.sound != null
            val canVibrate = kind.vibrate && channel.shouldVibrate()
            if (channel.importance < NotificationManager.IMPORTANCE_DEFAULT || (!canSound && !canVibrate)) return false
            cancel()
            val tag = systemRingTag(call)
            manager.notify(tag, NOTIFICATION_ID, notification(kind, number, actions))
            posted = tag
            true
        } catch (_: Exception) {
            false
        }
    }

    override fun cancel() {
        val tag = posted ?: return
        posted = null
        manager?.cancel(tag, NOTIFICATION_ID)
    }

    private fun channel(kind: SystemRingChannel) =
        // Default importance: no banner over the call screen, and Android sends no full-screen intent.
        NotificationChannel(kind.id, context.getString(kind.title), NotificationManager.IMPORTANCE_DEFAULT).apply {
            if (kind.sound) {
                setSound(Settings.System.DEFAULT_RINGTONE_URI, ringtoneAudio)
            } else {
                setSound(null, null)
            }
            enableVibration(kind.vibrate)
            if (kind.vibrate) vibrationPattern = longArrayOf(0, BUZZ_MILLIS, BUZZ_MILLIS)
            setShowBadge(false)
        }

    private fun notification(kind: SystemRingChannel, number: PhoneNumber?, actions: SystemRingButtons): Notification {
        val title = context.getString(R.string.sound_system_ring_title)
        val caller = Person.Builder().setName(title).setImportant(true).apply {
            // Do Not Disturb looks for the caller here when deciding whom to let through.
            number?.let { setUri(Uri.fromParts(PhoneAccount.SCHEME_TEL, it.raw, null).toString()) }
        }.build()
        val builder = Notification.Builder(context, kind.id)
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setStyle(Notification.CallStyle.forIncomingCall(caller, actions.decline, actions.answer))
            .setContentText(context.getString(R.string.sound_system_ring_text))
            .setContentIntent(actions.open)
            .setFullScreenIntent(actions.open, false)
            .setCategory(Notification.CATEGORY_CALL)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setOngoing(true)
            // A group of its own, so that Android does not fold it in with the others.
            .setGroup(SYSTEM_RING_TAG)
            .setTimeoutAfter(LONGEST_MILLIS)
        if (number != null) builder.addPerson(caller)
        // Repeated until the notification goes.
        return builder.build().apply { flags = flags or Notification.FLAG_INSISTENT }
    }
}
