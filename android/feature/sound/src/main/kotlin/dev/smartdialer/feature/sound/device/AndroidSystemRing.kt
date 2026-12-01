// Android's own ringing of one call, for when Do Not Disturb would drop all the app plays. A call
// notification is posted, and Android decides by its Do Not Disturb rules whether to sound it. The
// channel's importance is too low for a banner, so the call screen is not covered.

package dev.smartdialer.feature.sound.device

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Person
import android.content.Context
import android.net.Uri
import android.provider.Settings
import android.telecom.PhoneAccount
import dev.smartdialer.feature.sound.R
import dev.smartdialer.model.PhoneNumber

/** Has Android ring for a call. Call it on the main thread. */
interface SystemRing {
    /**
     * Asks Android to sound, vibrate or both for the call from [number], until [cancel]. False when
     * it cannot be asked: notifications or the channel are off. True does not say that it is heard.
     */
    fun start(number: PhoneNumber?, sound: Boolean, vibrate: Boolean): Boolean

    /** Ends what this object started. Safe to repeat. */
    fun cancel()
}

/** For a ringer that cannot ask Android. */
internal object NoSystemRing : SystemRing {
    override fun start(number: PhoneNumber?, sound: Boolean, vibrate: Boolean) = false

    override fun cancel() = Unit
}

/** The [SystemRing] of the phone. It uses the phone's default ringtone, not the person's. */
fun androidSystemRing(context: Context): SystemRing = NotificationSystemRing(context.applicationContext)

private const val NOTIFICATION_TAG = "sound_system_ring"
private const val NOTIFICATION_ID = 1

/** Should the app die while a call rings, Android ends the noise after this long. */
private const val LONGEST_MILLIS = 120_000L

private const val BUZZ_MILLIS = 1_000L

/** A channel's sound and vibration cannot be changed once made, so there is one of each kind. */
private enum class SystemRingChannel(val id: String, val sound: Boolean, val vibrate: Boolean, val title: Int) {
    Both("sound_system_ring", true, true, R.string.sound_system_ring_channel),
    Sound("sound_system_ring_sound", true, false, R.string.sound_system_ring_channel_sound),
    Vibrate("sound_system_ring_vibrate", false, true, R.string.sound_system_ring_channel_vibrate),
}

private class NotificationSystemRing(private val context: Context) : SystemRing {
    private val manager = context.getSystemService(NotificationManager::class.java)

    /** Whether the notification that is up is this object's, so that it ends no other's. */
    private var posted = false

    override fun start(number: PhoneNumber?, sound: Boolean, vibrate: Boolean): Boolean {
        val kind = SystemRingChannel.entries.firstOrNull { it.sound == sound && it.vibrate == vibrate }
        if (manager == null || kind == null || !manager.areNotificationsEnabled()) return false
        manager.createNotificationChannel(channel(kind))
        val importance = manager.getNotificationChannel(kind.id)?.importance
        if (importance == null || importance < NotificationManager.IMPORTANCE_DEFAULT) return false
        return try {
            manager.notify(NOTIFICATION_TAG, NOTIFICATION_ID, notification(kind, number))
            posted = true
            true
        } catch (_: SecurityException) {
            false
        }
    }

    override fun cancel() {
        if (!posted) return
        posted = false
        manager?.cancel(NOTIFICATION_TAG, NOTIFICATION_ID)
    }

    private fun channel(kind: SystemRingChannel) =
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

    private fun notification(kind: SystemRingChannel, number: PhoneNumber?): Notification {
        val title = context.getString(R.string.sound_system_ring_title)
        val builder = Notification.Builder(context, kind.id)
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle(title)
            .setContentText(context.getString(R.string.sound_system_ring_text))
            .setCategory(Notification.CATEGORY_CALL)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setOngoing(true)
            // A group of its own, so that Android does not fold it in with the others.
            .setGroup(NOTIFICATION_TAG)
            .setTimeoutAfter(LONGEST_MILLIS)
        if (number != null) {
            // Do Not Disturb looks for the caller here when deciding whom to let through.
            val address = Uri.fromParts(PhoneAccount.SCHEME_TEL, number.raw, null).toString()
            builder.addPerson(Person.Builder().setName(title).setUri(address).setImportant(true).build())
        }
        // Repeated until the notification goes.
        return builder.build().apply { flags = flags or Notification.FLAG_INSISTENT }
    }
}
