package dev.smartdialer.feature.sound.device

import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.provider.OpenableColumns
import dev.smartdialer.domain.platform.AppDispatchers
import kotlinx.coroutines.withContext

/**
 * [DeviceTones] from the ringtone list and the system file picker. The list of picked files is the
 * lasting read access Android keeps for the app, limited to audio, so nothing is copied or saved.
 */
internal class AndroidDeviceTones(private val context: Context, private val dispatchers: AppDispatchers) :
    DeviceTones {
    private val resolver get() = context.contentResolver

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
        resolver.persistedUriPermissions
            .filter { it.isReadPermission }
            .mapNotNull { describe(it.uri) }
            .sortedBy { it.name.lowercase() }
    }

    override suspend fun keep(uri: String): DeviceTone? = withContext(dispatchers.io) {
        val parsed = Uri.parse(uri)
        try {
            resolver.takePersistableUriPermission(parsed, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            describe(parsed)
        } catch (_: SecurityException) {
            null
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
