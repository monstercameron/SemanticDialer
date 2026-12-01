package dev.smartdialer.portraits

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import dev.smartdialer.androiddata.media.AndroidPortraitMedia
import dev.smartdialer.androiddata.media.ImportFailure
import dev.smartdialer.androiddata.media.ImportResult
import dev.smartdialer.androiddata.media.MediaDetails
import dev.smartdialer.feature.portraits.ImportOutcome
import dev.smartdialer.feature.portraits.ImportProblem
import dev.smartdialer.feature.portraits.PictureDetails
import dev.smartdialer.feature.portraits.PortraitMediaStore
import dev.smartdialer.model.FileRef
import java.io.File
import java.time.Duration

/** More than a notification shows, and small enough to be sent to the system. */
private const val NOTIFICATION_PICTURE_MAX = 256

/** How large, in pixels each way, the picture in a call notification is made. */
internal fun notificationPictureSide(context: Context): Int = context.resources
    .getDimensionPixelSize(android.R.dimen.notification_large_icon_width)
    .coerceAtMost(NOTIFICATION_PICTURE_MAX)

internal fun pictureDetails(details: MediaDetails) =
    PictureDetails(details.type, details.width, details.height, details.duration, details.hasSound)

internal fun importOutcome(result: ImportResult): ImportOutcome = when (result) {
    is ImportResult.Imported ->
        ImportOutcome.Imported(result.file, pictureDetails(result.details), result.name)

    is ImportResult.Failed -> ImportOutcome.Refused(
        when (result.reason) {
            ImportFailure.Unsupported -> ImportProblem.Unsupported
            ImportFailure.TooLarge -> ImportProblem.TooLarge
            ImportFailure.TooLong -> ImportProblem.TooLong
            ImportFailure.NoSpace -> ImportProblem.NoSpace
            ImportFailure.Unreadable -> ImportProblem.Unreadable
        },
    )
}

/** The portrait pages' media store, over [media]. */
internal class AppPortraitMedia(private val media: AndroidPortraitMedia) : PortraitMediaStore {
    override suspend fun import(source: String): ImportOutcome = importOutcome(media.import(source))

    override suspend fun details(file: FileRef): PictureDetails? = media.details(file)?.let(::pictureDetails)

    override suspend fun settle(file: FileRef) = media.settle(file)

    override suspend fun markPending(file: FileRef) = media.markPending(file)

    override suspend fun delete(file: FileRef) = media.delete(file)

    override suspend fun sweep(referenced: Set<FileRef>) = media.sweep(referenced)

    override suspend fun still(file: FileRef, widthPx: Int, heightPx: Int, at: Duration): Bitmap? =
        media.still(file, widthPx, heightPx, at)

    override suspend fun animation(file: FileRef, widthPx: Int, heightPx: Int): Drawable? =
        media.animation(file, widthPx, heightPx)

    override suspend fun videoFile(file: FileRef): File? = media.videoFile(file)

    /** The copy of a video that can be heard, for the ringer, or null. Safe on the main thread. */
    suspend fun soundFile(file: FileRef): File? = media.soundFile(file)

    /** Gives back the memory of decoded pictures. */
    fun trim() = media.trim()
}
