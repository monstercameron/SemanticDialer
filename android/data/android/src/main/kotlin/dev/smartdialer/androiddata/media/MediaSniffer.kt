package dev.smartdialer.androiddata.media

import dev.smartdialer.model.PortraitType

/** A file format, recognised by its first bytes rather than by what its name or sender claims. */
internal enum class MediaFormat(val type: PortraitType, val extension: String) {
    Jpeg(PortraitType.Photo, "jpg"),
    Png(PortraitType.Photo, "png"),
    Webp(PortraitType.Photo, "webp"),
    Heif(PortraitType.Photo, "heic"),
    Avif(PortraitType.Photo, "avif"),
    Gif(PortraitType.Gif, "gif"),
    AnimatedWebp(PortraitType.Gif, "webp"),
    Mp4(PortraitType.Video, "mp4"),
    Webm(PortraitType.Video, "webm"),
}

/** How many leading bytes [sniffMedia] looks at. */
internal const val SNIFF_BYTES = 32

private const val WEBP_FLAGS = 20
private const val WEBP_ANIMATED = 0x02

private val heifBrands = setOf("heic", "heix", "heim", "heis", "hevc", "hevx", "mif1", "msf1")
private val avifBrands = setOf("avif", "avis")

/**
 * The format a file starting with [header] is in, or null for one that is not taken. Any other ISO
 * media file (`ftyp`) counts as a video; whether it holds a video track is checked afterwards.
 */
internal fun sniffMedia(header: ByteArray): MediaFormat? {
    fun startsWith(vararg bytes: Int) =
        header.size >= bytes.size && bytes.indices.all { header[it] == bytes[it].toByte() }

    fun text(at: Int, length: Int) =
        if (header.size >= at + length) String(header, at, length, Charsets.ISO_8859_1) else ""

    return when {
        startsWith(0xFF, 0xD8, 0xFF) -> MediaFormat.Jpeg

        startsWith(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) -> MediaFormat.Png

        text(0, 6) == "GIF87a" || text(0, 6) == "GIF89a" -> MediaFormat.Gif

        text(0, 4) == "RIFF" && text(8, 4) == "WEBP" -> {
            val animated = text(12, 4) == "VP8X" && header.size > WEBP_FLAGS &&
                header[WEBP_FLAGS].toInt() and WEBP_ANIMATED != 0
            if (animated) MediaFormat.AnimatedWebp else MediaFormat.Webp
        }

        text(4, 4) == "ftyp" -> when (text(8, 4)) {
            in avifBrands -> MediaFormat.Avif
            in heifBrands -> MediaFormat.Heif
            else -> MediaFormat.Mp4
        }

        startsWith(0x1A, 0x45, 0xDF, 0xA3) -> MediaFormat.Webm

        else -> null
    }
}
