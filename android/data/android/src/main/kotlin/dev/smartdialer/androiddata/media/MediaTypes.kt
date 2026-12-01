// What goes into and comes out of the media package. Only platform and model types are used, so
// that `app` can hand these to a screen's own interface with a few lines of mapping.

package dev.smartdialer.androiddata.media

import dev.smartdialer.model.FileRef
import dev.smartdialer.model.PortraitType
import java.time.Duration

/**
 * A copied file: [type] is Photo, Gif (any moving image) or Video. [width] and [height] are as
 * shown, after rotation. [duration] is zero for anything but a video, and [hasSound] is true only
 * for a video with a sound track.
 */
data class MediaDetails(
    val type: PortraitType,
    val width: Int,
    val height: Int,
    val duration: Duration = Duration.ZERO,
    val hasSound: Boolean = false,
)

/** Why a picked file was not taken. */
enum class ImportFailure {
    /** Not a picture or video this phone can read, or a damaged one. */
    Unsupported,

    /** The file or its picture is larger than [MediaLimits] allows. */
    TooLarge,

    /** The video is longer than [MediaLimits] allows. */
    TooLong,

    /** The phone's storage is nearly full. */
    NoSpace,

    /** The file could not be opened or read to its end. */
    Unreadable,
}

/** What came of an import. */
sealed interface ImportResult {
    /**
     * The app now has its own copy. It stays marked as pending until it is settled. [name] is what
     * the picked file is called, made safe to show, or null when that cannot be told.
     */
    data class Imported(val file: FileRef, val details: MediaDetails, val name: String? = null) : ImportResult

    /** Nothing was kept. */
    data class Failed(val reason: ImportFailure) : ImportResult
}

/** The longest file name kept, and how much of its end stays when a longer one is cut. */
private const val NAME_MAX = 80
private const val NAME_END = 20

/**
 * A file's name as another app tells it, made safe to keep and show: one line without control or
 * direction characters, and cut in the middle when long, so that the ending stays. Null when
 * nothing is left.
 */
internal fun shownFileName(raw: String?): String? {
    if (raw == null) return null
    val plain = raw.filterNot { it.isISOControl() || it.category == CharCategory.FORMAT }
        .replace(' ', ' ')
        .replace(' ', ' ')
        .trim()
    if (plain.isEmpty()) return null
    if (plain.length <= NAME_MAX) return plain
    var start = NAME_MAX - NAME_END - 1
    var end = plain.length - NAME_END
    // Not between the two halves of one character.
    if (plain[start - 1].isHighSurrogate()) start--
    if (plain[end].isLowSurrogate()) end++
    return plain.substring(0, start) + "…" + plain.substring(end)
}

private const val MEGABYTE = 1024L * 1024

/**
 * How large picked files may be. Photos are written again within [photoMaxEdge] and
 * [photoMaxPixels]; GIFs and videos are copied as they are, so their limits are checks.
 */
data class MediaLimits(
    val photoBytes: Long = 40 * MEGABYTE,
    val photoSourcePixels: Long = 200_000_000,
    val photoMaxEdge: Int = 3200,
    val photoMaxPixels: Long = 7_000_000,
    val gifBytes: Long = 20 * MEGABYTE,
    val gifPixels: Long = 2048L * 2048,
    val videoBytes: Long = 150 * MEGABYTE,
    val videoPixels: Long = 4096L * 2304,
    val videoDuration: Duration = Duration.ofMinutes(10),
    /** Storage that must stay free. */
    val spareBytes: Long = 50 * MEGABYTE,
)
