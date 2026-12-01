// What the portrait screens need from whoever copies and decodes the user's pictures. A feature
// may not depend on data:android, so `app` joins the two (see PortraitMediaStore).

package dev.smartdialer.feature.portraits

import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import androidx.compose.runtime.staticCompositionLocalOf
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.PortraitType
import java.io.File
import java.time.Duration

/**
 * What a copied file holds: Photo, Gif or Video, its size as shown, a video's length, and whether
 * a video has a sound track.
 */
data class PictureDetails(
    val type: PortraitType,
    val width: Int,
    val height: Int,
    val duration: Duration = Duration.ZERO,
    val hasSound: Boolean = false,
)

/** Why a picked file was not taken. The names are those of data:android's `ImportFailure`. */
enum class ImportProblem { Unsupported, TooLarge, TooLong, NoSpace, Unreadable }

/** What came of copying a picked file. */
sealed interface ImportOutcome {
    /**
     * The app has its own copy, pending until it is settled. [name] is what the picked file is
     * called, or null when that is not known.
     */
    data class Imported(val file: FileRef, val details: PictureDetails, val name: String? = null) : ImportOutcome

    data class Refused(val problem: ImportProblem) : ImportOutcome
}

/** The app's copies of picked pictures. Every call is safe on the main thread. */
interface PortraitFiles {
    /** Copies the file at [source], the address the system picker returned. */
    suspend fun import(source: String): ImportOutcome

    /** What a copy holds, or null when it is missing or unreadable. */
    suspend fun details(file: FileRef): PictureDetails?

    /** The copy is now referred to by saved data. */
    suspend fun settle(file: FileRef)

    /** The copy is about to lose its owner. */
    suspend fun markPending(file: FileRef)

    /** Deletes a copy. The user's original is never touched. */
    suspend fun delete(file: FileRef)

    /** Deletes old pending copies that are not in [referenced], and unfinished copies. */
    suspend fun sweep(referenced: Set<FileRef>)
}

/** Decoded pictures. Every call is safe on the main thread and gives null when it cannot. */
interface PortraitPictures {
    /** A still picture covering the size in pixels; for a video, its frame at [at]. */
    suspend fun still(file: FileRef, widthPx: Int, heightPx: Int, at: Duration): Bitmap?

    /** A moving image covering the size in pixels, not yet started. */
    suspend fun animation(file: FileRef, widthPx: Int, heightPx: Int): Drawable?

    /** The copy of a video, for the player. */
    suspend fun videoFile(file: FileRef): File?
}

/**
 * Everything the portrait screens do with files. `app` implements it by handing each call to
 * data:android's `AndroidPortraitMedia`, whose functions have these names and parameters; only
 * `ImportResult` and `MediaDetails` need turning into [ImportOutcome] and [PictureDetails]. It
 * makes one for each origin and provides it through [LocalPortraitMedia].
 */
interface PortraitMediaStore :
    PortraitFiles,
    PortraitPictures

/**
 * The media store of the page's origin, provided beside the page's repositories. While it is null,
 * choosing a picture is shown as not available and saved pictures give way to typography.
 */
val LocalPortraitMedia = staticCompositionLocalOf<PortraitMediaStore?> { null }
