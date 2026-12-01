package dev.smartdialer.androiddata.contacts

import android.Manifest
import android.content.Context
import android.net.Uri
import dev.smartdialer.androiddata.DataResult
import dev.smartdialer.androiddata.UnavailableReason
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.model.FileRef
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

/** The largest photo read into memory. Android's own full-size contact photos are far smaller. */
internal const val MAX_PHOTO_BYTES = 8 * 1024 * 1024

/** Whether a file name is one the contacts repository issued. Nothing else is opened. */
internal fun isContactPhoto(photo: FileRef): Boolean = photo.value.startsWith("content://com.android.contacts/")

/** All of [input], or null when it is more than [most] bytes. */
internal fun readAtMost(input: InputStream, most: Int): ByteArray? {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (true) {
        val count = input.read(buffer)
        if (count < 0) return out.toByteArray()
        if (out.size() + count > most) return null
        out.write(buffer, 0, count)
    }
}

/** Opens the photos that contacts name. */
class ContactPhotos internal constructor(private val context: Context, private val dispatchers: AppDispatchers) {
    /** The picture file's bytes, still to be decoded at the size needed; null when there is none. */
    suspend fun read(photo: FileRef): DataResult<ByteArray?> = withContext(dispatchers.io) {
        if (!isContactPhoto(photo)) return@withContext DataResult.Ready(null)
        try {
            val bytes = context.contentResolver.openInputStream(Uri.parse(photo.value))
                ?.use { readAtMost(it, MAX_PHOTO_BYTES) }
            DataResult.Ready(bytes)
        } catch (gone: IOException) {
            DataResult.Ready(null)
        } catch (denied: SecurityException) {
            DataResult.Unavailable(UnavailableReason.PermissionMissing(Manifest.permission.READ_CONTACTS))
        } catch (failed: RuntimeException) {
            DataResult.Unavailable(UnavailableReason.ProviderFailed)
        }
    }
}
