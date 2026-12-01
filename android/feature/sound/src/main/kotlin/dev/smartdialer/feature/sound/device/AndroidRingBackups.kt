// Where the ringer turns besides its own player: the contacts' ringtones and the system's player.

package dev.smartdialer.feature.sound.device

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import android.provider.ContactsContract.PhoneLookup
import android.provider.Settings
import dev.smartdialer.feature.sound.R
import dev.smartdialer.model.PhoneNumber
import java.time.Duration

private const val CHANNEL = "sound_backup_ringtone"
private const val NOTIFICATION_TAG = "sound_backup_ringtone"
private const val NOTIFICATION_ID = 1

/** The notification goes by itself, should the process end while it rings. */
private val LONGEST_RING: Duration = Duration.ofMinutes(1)

/** [ContactRingtones] from the phone's contacts. Reading them needs the contacts permission. */
internal class AndroidContactRingtones(private val context: Context) : ContactRingtones {
    /** Blocks, so call it off the main thread. An empty value counts as no ringtone. */
    override suspend fun of(number: PhoneNumber): String? {
        val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number.raw))
        val columns = arrayOf(PhoneLookup.CUSTOM_RINGTONE)
        return context.contentResolver.query(uri, columns, null, null, null)?.use { cursor ->
            var found: String? = null
            while (found == null && cursor.moveToNext()) found = cursor.getString(0)?.takeIf { it.isNotBlank() }
            found
        }
    }
}

/**
 * [BackupRingtone] as a notification that repeats the default ringtone until it is cancelled. The
 * system plays it, so the limits on an app's own background sound should not apply, while silent
 * mode, Do Not Disturb and the user's notification settings still do. Not yet tried on a phone.
 */
internal class AndroidBackupRingtone(private val context: Context) : BackupRingtone {
    private val notifications = context.getSystemService(NotificationManager::class.java)

    // The app asks for the permission; without it notifications are off, which is checked first.
    @SuppressLint("MissingPermission")
    override fun start(): Boolean {
        val manager = notifications?.takeIf { it.areNotificationsEnabled() } ?: return false
        val channel = NotificationChannel(
            CHANNEL,
            context.getString(R.string.sound_backup_channel),
            NotificationManager.IMPORTANCE_HIGH,
        )
        channel.setSound(Settings.System.DEFAULT_RINGTONE_URI, ringtoneAudio)
        // The ringer vibrates itself.
        channel.enableVibration(false)
        // This changes none of the choices the user has since made about the channel.
        manager.createNotificationChannel(channel)
        val kept = manager.getNotificationChannel(CHANNEL) ?: return false
        // A channel the user quietened makes no sound.
        if (kept.importance < NotificationManager.IMPORTANCE_DEFAULT || kept.sound == null) return false
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle(context.getString(R.string.sound_backup_title))
            .setCategory(Notification.CATEGORY_CALL)
            .setTimeoutAfter(LONGEST_RING.toMillis())
            .build()
        notification.flags = notification.flags or Notification.FLAG_INSISTENT
        manager.notify(NOTIFICATION_TAG, NOTIFICATION_ID, notification)
        return true
    }

    override fun cancel() {
        notifications?.cancel(NOTIFICATION_TAG, NOTIFICATION_ID)
    }
}
