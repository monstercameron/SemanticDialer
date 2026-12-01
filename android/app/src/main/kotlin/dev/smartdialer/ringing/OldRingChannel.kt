// Earlier builds had Android play a backup ringtone from a notification, whose banner could cover
// the ringing screen. feature:sound posts it no longer, so its channel is taken out of the phone's
// settings.

package dev.smartdialer.ringing

import android.app.NotificationManager
import android.content.Context
import android.util.Log

/** The channel the backup ringtone's notification used. */
internal const val OLD_RING_CHANNEL = "sound_backup_ringtone"

/** Deletes that channel, once for each ringer made. Deleting one that is not there does nothing. */
internal fun deleteOldRingChannel(context: Context) = deleteOldRingChannel { channel ->
    context.getSystemService(NotificationManager::class.java)?.deleteNotificationChannel(channel)
}

/** It never fails: a call is about to ring. */
internal fun deleteOldRingChannel(delete: (String) -> Unit) {
    try {
        delete(OLD_RING_CHANNEL)
    } catch (e: RuntimeException) {
        runCatching { Log.w("SmartDialerRinging", "An old channel stays: ${e.javaClass.simpleName}") }
    }
}
