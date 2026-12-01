package dev.smartdialer.androiddata.media

import dev.smartdialer.model.FileRef
import dev.smartdialer.model.PortraitType
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.SequenceInputStream
import java.time.Duration

/**
 * Copies one picked file into [folder]: recognises it, enforces [limits] while copying, checks
 * that the phone can read it, and writes photos again at a bounded size. Nothing is left behind
 * when it fails or is stopped. It blocks, so call it off the main thread.
 */
internal class MediaImporter(
    private val folder: MediaFolder,
    private val codecs: MediaCodecs,
    private val limits: MediaLimits,
    private val usableBytes: () -> Long,
) {
    private class Refused(val reason: ImportFailure) : Exception()

    /** [open] gives the picked file's bytes, or null. [checkActive] throws to stop the import. */
    fun import(open: () -> InputStream?, checkActive: () -> Unit = {}): ImportResult {
        val parts = mutableListOf<File>()
        fun newPart() = folder.newPart().also(parts::add)
        return try {
            if (usableBytes() < limits.spareBytes) throw Refused(ImportFailure.NoSpace)
            val part = newPart()
            val format = copy(open, part, checkActive)
            checkActive()
            when (format.type) {
                PortraitType.Photo -> photo(part, newPart())
                PortraitType.Video -> video(part, format)
                else -> movingImage(part, format)
            }
        } catch (refused: Refused) {
            ImportResult.Failed(refused.reason)
        } catch (_: TooLargeException) {
            ImportResult.Failed(ImportFailure.TooLarge)
        } catch (_: IOException) {
            val full = usableBytes() < limits.spareBytes
            ImportResult.Failed(if (full) ImportFailure.NoSpace else ImportFailure.Unreadable)
        } catch (_: SecurityException) {
            // The permission to read a picked file ran out.
            ImportResult.Failed(ImportFailure.Unreadable)
        } catch (_: OutOfMemoryError) {
            ImportResult.Failed(ImportFailure.TooLarge)
        } finally {
            // A kept part has been renamed, so only leftovers are deleted.
            parts.forEach { it.delete() }
        }
    }

    private fun copy(open: () -> InputStream?, part: File, checkActive: () -> Unit): MediaFormat {
        val input = open() ?: throw Refused(ImportFailure.Unreadable)
        return input.use { source ->
            val header = ByteArray(SNIFF_BYTES)
            var length = 0
            while (length < header.size) {
                val read = source.read(header, length, header.size - length)
                if (read < 0) break
                length += read
            }
            val format = sniffMedia(header.copyOf(length)) ?: throw Refused(ImportFailure.Unsupported)
            val limit = when (format.type) {
                PortraitType.Photo -> limits.photoBytes
                PortraitType.Video -> limits.videoBytes
                else -> limits.gifBytes
            }
            // Stops before the phone is full, even when the file is within its own limit.
            val room = usableBytes() - limits.spareBytes
            val whole = SequenceInputStream(ByteArrayInputStream(header, 0, length), source)
            part.outputStream().use { output ->
                try {
                    copyAtMost(whole, output, minOf(limit, room), checkActive)
                } catch (tooLarge: TooLargeException) {
                    if (room < limit) throw Refused(ImportFailure.NoSpace)
                    throw tooLarge
                }
            }
            format
        }
    }

    private fun photo(source: File, target: File): ImportResult {
        val size = codecs.imageSize(source) ?: throw Refused(ImportFailure.Unsupported)
        if (size.pixels > limits.photoSourcePixels) throw Refused(ImportFailure.TooLarge)
        val written = codecs.rewritePhoto(source, target, limits) ?: throw Refused(ImportFailure.Unsupported)
        return imported(folder.keep(target, MediaFormat.Webp.extension), PortraitType.Photo, written)
    }

    private fun movingImage(part: File, format: MediaFormat): ImportResult {
        val size = codecs.imageSize(part) ?: throw Refused(ImportFailure.Unsupported)
        if (size.pixels > limits.gifPixels) throw Refused(ImportFailure.TooLarge)
        return imported(folder.keep(part, format.extension), format.type, size)
    }

    private fun video(part: File, format: MediaFormat): ImportResult {
        val info = codecs.video(part) ?: throw Refused(ImportFailure.Unsupported)
        if (info.size.pixels > limits.videoPixels) throw Refused(ImportFailure.TooLarge)
        if (info.duration > limits.videoDuration) throw Refused(ImportFailure.TooLong)
        val file = folder.keep(part, format.extension)
        return ImportResult.Imported(file, videoDetails(format.type, info))
    }

    private fun imported(file: FileRef, type: PortraitType, size: PixelSize) =
        ImportResult.Imported(file, MediaDetails(type, size.width, size.height))

    private fun videoDetails(type: PortraitType, info: VideoInfo) =
        MediaDetails(type, info.size.width, info.size.height, info.duration, info.hasSound)

    /** The copy of a video that can be heard, or null for anything else, a silent video included. */
    fun soundFile(ref: FileRef): File? = if (details(ref)?.hasSound == true) folder.find(ref) else null

    /** What a copied file holds, or null when it is gone or can no longer be read. */
    fun details(ref: FileRef): MediaDetails? {
        val file = folder.find(ref) ?: return null
        return try {
            val header = ByteArray(SNIFF_BYTES)
            val length = file.inputStream().use { it.read(header) }
            val format = sniffMedia(header.copyOf(maxOf(0, length))) ?: return null
            if (format.type == PortraitType.Video) {
                codecs.video(file)?.let { videoDetails(format.type, it) }
            } else {
                codecs.imageSize(file)?.let { MediaDetails(format.type, it.width, it.height) }
            }
        } catch (_: IOException) {
            null
        }
    }
}
