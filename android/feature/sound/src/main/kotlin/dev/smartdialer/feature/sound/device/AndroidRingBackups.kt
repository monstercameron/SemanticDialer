// Where the ringer turns besides its own player: the contacts' ringtones and the system's ringtone.

package dev.smartdialer.feature.sound.device

import android.content.Context
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.provider.ContactsContract.PhoneLookup
import android.provider.Settings
import dev.smartdialer.model.PhoneNumber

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
 * [BackupRingtone] as the platform's [android.media.Ringtone] of the default ringtone, on the
 * ringtone stream, so the ring volume, silent mode and Do Not Disturb apply as to any ringtone. It
 * can hand a sound the app cannot open to the system to play. It posts no notification. Not yet
 * tried on a phone.
 */
internal class AndroidBackupRingtone(private val context: Context) : BackupRingtone {
    private var ringtone: Ringtone? = null

    override val isPlaying: Boolean get() = ringtone?.isPlaying == true

    override fun start(asAlarm: Boolean, volume: Float): Boolean {
        cancel()
        val next = RingtoneManager.getRingtone(context, Settings.System.DEFAULT_RINGTONE_URI) ?: return false
        next.audioAttributes = if (asAlarm) alarmAudio else ringtoneAudio
        next.volume = volume
        next.isLooping = true
        ringtone = next
        next.play()
        return true
    }

    override fun cancel() {
        val old = ringtone ?: return
        ringtone = null
        old.stop()
    }
}
