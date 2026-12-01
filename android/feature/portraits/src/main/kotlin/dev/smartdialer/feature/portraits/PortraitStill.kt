// The still picture that stands for a portrait outside the call screens: in the call notification,
// and as a contact's picture.

package dev.smartdialer.feature.portraits

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.ScreenShape
import dev.smartdialer.ui.components.portraitArtStill
import dev.smartdialer.ui.data.PortraitCard
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/** The width and height of the full-size pictures Android keeps for contacts. */
private const val CONTACT_PICTURE_SIDE = 720

private const val CONTACT_PICTURE_QUALITY = 90

/**
 * A square picture, [sidePx] pixels each way, of what [portrait] shows. Typography, which draws
 * [name], and a built-in background are drawn by [artwork]. A file is framed as on a phone: the
 * photo, a moving picture's first frame, or the video at its chosen moment; null when it is missing
 * or cannot be decoded, or there are no [pictures] to decode it. It is safe to call on the main
 * thread: [pictures] decodes elsewhere, and the picture is drawn on [drawing].
 */
suspend fun portraitStill(
    portrait: Portrait,
    name: String,
    pictures: PortraitPictures?,
    sidePx: Int,
    drawing: CoroutineDispatcher,
    artwork: (PortraitCard, Int) -> Bitmap? = ::portraitArtStill,
): Bitmap? {
    if (sidePx <= 0) return null
    if (!portrait.type.usesFile) {
        return withContext(drawing) {
            try {
                artwork(portrait.card(name), sidePx)
            } catch (_: OutOfMemoryError) {
                null
            }
        }
    }
    val media = portrait.media
    if (media == null || pictures == null) return null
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
            val side = sidePx.toFloat()
            val at = placement(readable.width, readable.height, side, side, framing, media.showAll)
            val square = Bitmap.createBitmap(sidePx, sidePx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(square)
            if (media.showAll) canvas.drawColor(LETTERBOX_COLOR.toInt())
            canvas.drawBitmap(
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

/**
 * The [portraitStill] of [portrait] as an image file for a contact's picture, or null when there
 * is no picture to give. Safe to call on the main thread: it is made on [drawing].
 */
suspend fun contactPictureFile(
    portrait: Portrait,
    name: String,
    pictures: PortraitPictures?,
    drawing: CoroutineDispatcher,
): ByteArray? {
    val picture = portraitStill(portrait, name, pictures, CONTACT_PICTURE_SIDE, drawing) ?: return null
    return withContext(drawing) {
        try {
            val bytes = ByteArrayOutputStream()
            val written = picture.compress(Bitmap.CompressFormat.JPEG, CONTACT_PICTURE_QUALITY, bytes)
            if (written) bytes.toByteArray() else null
        } catch (_: OutOfMemoryError) {
            null
        }
    }
}
