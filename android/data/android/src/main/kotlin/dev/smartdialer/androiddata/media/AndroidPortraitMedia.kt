package dev.smartdialer.androiddata.media

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.net.Uri
import android.provider.OpenableColumns
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.SAMPLE_ID_PREFIX
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Duration

/**
 * The user's pictures and videos for portraits: the app's own copies in private storage, decoded
 * with the platform's decoders. It needs no permission, because it reads only what the system
 * picker granted. Every call is safe on the main thread.
 *
 * Make one for each origin and keep it for the life of the process. The [sample] one issues
 * references marked as sample, which real data refuses, keeps its files in the cache and starts
 * empty, because sample portraits are kept only in memory.
 *
 * A new copy is pending until [settle] says it was saved. Before saving something that drops a
 * file, call [markPending]; after saving, [delete]. [sweep] finishes what an interrupted app left.
 */
class AndroidPortraitMedia(
    context: Context,
    private val dispatchers: AppDispatchers,
    sample: Boolean = false,
    limits: MediaLimits = MediaLimits(),
) {
    private val resolver = context.applicationContext.contentResolver

    private val directory = if (sample) {
        File(context.applicationContext.cacheDir, "sample-portraits")
    } else {
        File(context.applicationContext.filesDir, "portraits")
    }

    private val folder = MediaFolder(
        directory,
        prefix = if (sample) "${SAMPLE_ID_PREFIX}portrait/" else "portrait/",
        ephemeral = sample,
    )

    private val importer = MediaImporter(folder, AndroidMediaCodecs(), limits) {
        // The folder may not exist yet; the one around it always does.
        (directory.takeIf { it.isDirectory } ?: directory.parentFile)?.usableSpace ?: 0L
    }

    private val decoder = MediaDecoder(folder, importer, dispatchers.io)

    // One import at a time bounds the memory and storage in use.
    private val importing = Mutex()

    /** Copies the file behind a `content:` address that the picker returned. It can be cancelled. */
    suspend fun import(uri: String): ImportResult = importing.withLock {
        withContext(dispatchers.io) {
            val address = Uri.parse(uri)
            // Only what another app hands over: a file address could point into this app's own data.
            if (address.scheme != ContentResolver.SCHEME_CONTENT) {
                ImportResult.Failed(ImportFailure.Unreadable)
            } else {
                when (val result = importer.import({ resolver.openInputStream(address) }) { ensureActive() }) {
                    is ImportResult.Imported -> result.copy(name = nameOf(address))
                    is ImportResult.Failed -> result
                }
            }
        }
    }

    // Only for showing, so a provider that fails to tell it changes nothing else.
    private fun nameOf(address: Uri): String? = try {
        resolver.query(address, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { row ->
            if (row.moveToFirst() && !row.isNull(0)) shownFileName(row.getString(0)) else null
        }
    } catch (_: RuntimeException) {
        null
    }

    /** What a copy holds, or null when it is missing or unreadable. */
    suspend fun details(file: FileRef): MediaDetails? = withContext(dispatchers.io) { importer.details(file) }

    /** The copy is now referred to by saved data. */
    suspend fun settle(file: FileRef) = withContext(dispatchers.io) { folder.settle(file) }

    /** The copy is about to lose its owner. */
    suspend fun markPending(file: FileRef) = withContext(dispatchers.io) { folder.markPending(file) }

    /** Deletes a copy. The user's original is never touched. */
    suspend fun delete(file: FileRef) = withContext(dispatchers.io) {
        folder.delete(file)
        decoder.forget(file)
    }

    /** Deletes old pending copies that are not in [referenced], and unfinished copies. */
    suspend fun sweep(referenced: Set<FileRef>) = withContext(dispatchers.io) { folder.sweep(referenced) }

    /** A still picture covering the size, at [at] for a video, or null. Memory use is bounded. */
    suspend fun still(file: FileRef, widthPx: Int, heightPx: Int, at: Duration): Bitmap? =
        decoder.still(file, widthPx, heightPx, at)

    /** A moving image covering the size, not yet started, or null. */
    suspend fun animation(file: FileRef, widthPx: Int, heightPx: Int): Drawable? =
        decoder.animation(file, widthPx, heightPx)

    /** Gives back the memory of the decoded pictures kept for reuse, as when calls end. */
    fun trim() = decoder.clear()

    /** The copy of a video, for a player, or null when it is missing. */
    suspend fun videoFile(file: FileRef): File? = withContext(dispatchers.io) { folder.find(file) }

    /** The copy of a video with a sound track, to be heard, or null when there is none. */
    suspend fun soundFile(file: FileRef): File? = withContext(dispatchers.io) { importer.soundFile(file) }
}
