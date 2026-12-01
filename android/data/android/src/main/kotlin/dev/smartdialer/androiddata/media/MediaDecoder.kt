package dev.smartdialer.androiddata.media

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.drawable.Drawable
import android.media.MediaMetadataRetriever
import android.util.LruCache
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.PortraitType
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.Duration

/** A little more than the largest screen the app is made for. */
private const val DECODE_PIXELS = 4_700_000L
private const val CACHE_BYTES = 32 * 1024 * 1024
private const val CONCURRENT_DECODES = 2

/**
 * Decodes copied files at the size they are shown. Few decodes run at once, recent still pictures
 * are kept within a byte limit, and a picture too large for the memory left gives null rather than
 * a crash. Bitmaps are never recycled here: a screen may still be drawing one.
 */
internal class MediaDecoder(
    private val folder: MediaFolder,
    private val importer: MediaImporter,
    private val dispatcher: CoroutineDispatcher,
) {
    private data class Key(val file: FileRef, val width: Int, val height: Int, val at: Duration)

    private val cache = object : LruCache<Key, Bitmap>(CACHE_BYTES) {
        override fun sizeOf(key: Key, value: Bitmap) = value.allocationByteCount
    }

    private val permits = Semaphore(CONCURRENT_DECODES)

    /**
     * A still picture covering [width] by [height] pixels: the photo, a moving image's first frame,
     * or the video's frame at [at]. Null when the file is gone or cannot be decoded.
     */
    suspend fun still(ref: FileRef, width: Int, height: Int, at: Duration): Bitmap? {
        if (width <= 0 || height <= 0) return null
        val key = Key(ref, width, height, at)
        return withContext(dispatcher) {
            // Looked for first, so that a deleted file does not live on in the cache.
            val file = folder.find(ref) ?: return@withContext null
            cache.get(key) ?: permits.withPermit {
                guarded {
                    val details = importer.details(ref) ?: return@guarded null
                    val size = coverSize(PixelSize(details.width, details.height), width, height, DECODE_PIXELS)
                    if (details.type == PortraitType.Video) frame(file, size, at) else bitmap(file, size)
                }?.also {
                    // Nobody waits for a cancelled decode, so nothing of it is kept.
                    ensureActive()
                    cache.put(key, it)
                }
            }
        }
    }

    /** A moving image ready to be started, covering [width] by [height] pixels, or null. */
    suspend fun animation(ref: FileRef, width: Int, height: Int): Drawable? {
        if (width <= 0 || height <= 0) return null
        return withContext(dispatcher) {
            val file = folder.find(ref) ?: return@withContext null
            permits.withPermit {
                guarded {
                    ImageDecoder.decodeDrawable(ImageDecoder.createSource(file)) { decoder, info, _ ->
                        val source = PixelSize(info.size.width, info.size.height)
                        val size = coverSize(source, width, height, DECODE_PIXELS)
                        decoder.setTargetSize(size.width, size.height)
                    }
                }
            }
        }
    }

    /** Drops every kept picture, to give the memory back. A screen still drawing one keeps it. */
    fun clear() = cache.evictAll()

    /** Drops what is kept of a deleted file. */
    fun forget(ref: FileRef) {
        cache.snapshot().keys.filter { it.file == ref }.forEach { cache.remove(it) }
    }

    private fun bitmap(file: File, size: PixelSize): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, _, _ ->
            decoder.setTargetSize(size.width, size.height)
        }

    private fun frame(file: File, size: PixelSize, at: Duration): Bitmap? = MediaMetadataRetriever().use {
        it.setDataSource(file.path)
        it.getScaledFrameAtTime(
            at.toMillis() * 1000,
            MediaMetadataRetriever.OPTION_CLOSEST,
            size.width,
            size.height,
        )
    }

    private inline fun <T> guarded(decode: () -> T?): T? = try {
        decode()
    } catch (_: IOException) {
        null
    } catch (_: RuntimeException) {
        // The platform's decoders report some damaged files this way.
        null
    } catch (_: OutOfMemoryError) {
        cache.evictAll()
        null
    }
}
