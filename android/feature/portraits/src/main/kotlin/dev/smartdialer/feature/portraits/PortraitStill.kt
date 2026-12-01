// The small still picture that stands for a portrait outside the call screens, such as in the call
// notification.

package dev.smartdialer.feature.portraits

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.ScreenShape
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * A square picture, [sidePx] pixels each way, of the file [portrait] shows, framed as on a phone:
 * the photo, a moving picture's first frame, or the video at its chosen moment. Null for a portrait
 * without a file, and when the file is missing or cannot be decoded. It is safe to call on the main
 * thread: [pictures] decodes elsewhere, and the picture is drawn on [drawing].
 */
suspend fun portraitStill(
    portrait: Portrait,
    pictures: PortraitPictures,
    sidePx: Int,
    drawing: CoroutineDispatcher,
): Bitmap? {
    val media = portrait.media
    if (!portrait.type.usesFile || media == null || sidePx <= 0) return null
    val framing = media.framingFor(ScreenShape.Phone)
    val decodeSide = sidePx * detailFor(framing.zoom)
    val picture = pictures.still(media.file, decodeSide, decodeSide, media.videoStart) ?: return null
    return withContext(drawing) {
        try {
            // A picture kept in graphics memory cannot be drawn by a software canvas.
            val readable = if (picture.config == Bitmap.Config.HARDWARE) {
                picture.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                picture
            } ?: return@withContext null
            val at = placement(readable.width, readable.height, sidePx.toFloat(), sidePx.toFloat(), framing)
            val square = Bitmap.createBitmap(sidePx, sidePx, Bitmap.Config.ARGB_8888)
            Canvas(square).drawBitmap(
                readable,
                null,
                RectF(at.left, at.top, at.left + at.width, at.top + at.height),
                Paint(Paint.FILTER_BITMAP_FLAG),
            )
            square
        } catch (_: OutOfMemoryError) {
            null
        }
    }
}
