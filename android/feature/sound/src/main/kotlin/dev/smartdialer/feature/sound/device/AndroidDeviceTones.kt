package dev.smartdialer.feature.sound.device

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.provider.OpenableColumns
import dev.smartdialer.domain.platform.AppDispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Where the copies of picked sounds are, inside the app's private files. */
private const val PICKED_FOLDER = "sounds/picked"

/**
 * [DeviceTones] from the ringtone list and the system file picker. A picked file is copied into the
 * app, so that it goes on ringing when the original is moved or removed. Files picked before copies
 * were made are those Android still lets the app read; they stay listed until removed.
 */
internal class AndroidDeviceTones(private val context: Context, private val dispatchers: AppDispatchers) :
    DeviceTones {
    private val resolver get() = context.contentResolver
    private val copies by lazy { PickedSounds(File(context.filesDir, PICKED_FOLDER)) }

    @Suppress("TooGenericExceptionCaught")
    override suspend fun phoneTones(): List<DeviceTone> = withContext(dispatchers.io) {
        try {
            val manager = RingtoneManager(context).apply { setType(RingtoneManager.TYPE_RINGTONE) }
            manager.cursor.use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        val name = cursor.getString(RingtoneManager.TITLE_COLUMN_INDEX).orEmpty()
                        val uri = manager.getRingtoneUri(cursor.position)
                        add(DeviceTone(uri.toString(), name, ToneOrigin.Phone))
                    }
                }
            }
        } catch (_: Exception) {
            // Some phones' media providers fail here; the built-in and picked sounds still work.
            emptyList()
        }
    }

    override suspend fun pickedFiles(): List<DeviceTone> = withContext(dispatchers.io) {
        val linked = resolver.persistedUriPermissions
            .filter { it.isReadPermission }
            .mapNotNull { describe(it.uri) }
        (copies.list() + linked).sortedBy { it.name.lowercase() }
    }

    override suspend fun keep(uri: String): DeviceTone? = withContext(dispatchers.io) {
        val parsed = Uri.parse(uri)
        // Only what another app hands over: a file address could point into this app's own data.
        if (parsed.scheme != ContentResolver.SCHEME_CONTENT) return@withContext null
        val picked = describe(parsed) ?: return@withContext null
        copies.add(picked.name) { resolver.openInputStream(parsed) }
    }

    override suspend fun remove(uri: String): Boolean = withContext(dispatchers.io) {
        val parsed = Uri.parse(uri)
        if (parsed.scheme != ContentResolver.SCHEME_CONTENT) {
            copies.remove(uri)
        } else {
            try {
                resolver.releasePersistableUriPermission(parsed, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                true
            } catch (_: SecurityException) {
                // There was no lasting access to give up.
                resolver.persistedUriPermissions.none { it.uri == parsed }
            }
        }
    }

    /** The audio file at [uri], or null when it is gone, unreadable or something else. */
    @Suppress("TooGenericExceptionCaught")
    private fun describe(uri: Uri): DeviceTone? = try {
        if (resolver.getType(uri)?.startsWith("audio/") != true) {
            null
        } else {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) {
                    null
                } else {
                    val name = cursor.getString(0).orEmpty().substringBeforeLast('.')
                    DeviceTone(uri.toString(), name, ToneOrigin.File)
                }
            }
        }
    } catch (_: Exception) {
        // A provider that has gone away throws all sorts of things.
        null
    }
}
