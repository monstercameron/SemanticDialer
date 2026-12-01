package dev.smartdialer.androiddata.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import java.io.File
import java.io.IOException
import java.time.Duration

/** A size in pixels. */
internal data class PixelSize(val width: Int, val height: Int) {
    val pixels: Long get() = width.toLong() * height
}

/** A video's size as shown, its length, and whether it has a sound track. */
internal data class VideoInfo(val size: PixelSize, val duration: Duration, val hasSound: Boolean = false)

/** The platform's decoders, as far as importing needs them. All calls block. */
internal interface MediaCodecs {
    /** The size of an image, read from its header, or null when it is not one. */
    fun imageSize(file: File): PixelSize?

    /**
     * Writes the photo in [source] to [target] within [limits], upright and without the camera's
     * details such as where it was taken. Returns the new size, or null when it cannot be decoded.
     *
     * @throws IOException when [target] cannot be written.
     */
    fun rewritePhoto(source: File, target: File, limits: MediaLimits): PixelSize?

    /** What a video file holds, or null when it has no video this phone can read. */
    fun video(file: File): VideoInfo?
}

private const val PHOTO_QUALITY = 92

/** [MediaCodecs] with `ImageDecoder`, `BitmapFactory` and `MediaMetadataRetriever`. */
internal class AndroidMediaCodecs : MediaCodecs {
    override fun imageSize(file: File): PixelSize? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        return if (bounds.outWidth > 0 && bounds.outHeight > 0) PixelSize(bounds.outWidth, bounds.outHeight) else null
    }

    override fun rewritePhoto(source: File, target: File, limits: MediaLimits): PixelSize? {
        val bitmap = try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(source)) { decoder, info, _ ->
                val size = PixelSize(info.size.width, info.size.height)
                val fitted = fitWithin(size, limits.photoMaxEdge, limits.photoMaxPixels)
                decoder.setTargetSize(fitted.width, fitted.height)
                // A hardware bitmap cannot be read back to be written.
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } catch (_: IOException) {
            // A damaged or truncated picture.
            return null
        }
        try {
            target.outputStream().use {
                if (!bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, PHOTO_QUALITY, it)) {
                    throw IOException("The photo cannot be written.")
                }
            }
            return PixelSize(bitmap.width, bitmap.height)
        } finally {
            bitmap.recycle()
        }
    }

    override fun video(file: File): VideoInfo? = MediaMetadataRetriever().use { retriever ->
        try {
            retriever.setDataSource(file.path)
            fun number(key: Int) = retriever.extractMetadata(key)?.toLongOrNull() ?: 0L
            val width = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH).toInt()
            val height = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT).toInt()
            val length = number(MediaMetadataRetriever.METADATA_KEY_DURATION)
            val turned = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 != 0L
            if (width <= 0 || height <= 0 || length <= 0) {
                null
            } else {
                val size = if (turned) PixelSize(height, width) else PixelSize(width, height)
                val sound = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) != null
                VideoInfo(size, Duration.ofMillis(length), sound)
            }
        } catch (_: RuntimeException) {
            // The retriever reports every unreadable file this way.
            null
        }
    }
}
