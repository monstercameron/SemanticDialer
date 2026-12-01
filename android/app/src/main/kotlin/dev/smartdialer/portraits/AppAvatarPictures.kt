// The avatars' pictures over the saved portraits, the contacts and Android's decoders.

package dev.smartdialer.portraits

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.feature.portraits.PortraitPictures
import dev.smartdialer.feature.portraits.portraitStill
import dev.smartdialer.model.FileRef
import dev.smartdialer.ui.components.AvatarPictures
import dev.smartdialer.ui.components.AvatarSubject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** Room for the pictures of a few screens of rows, whatever the number of contacts. */
private const val AVATAR_CACHE_BYTES = 8L * 1024 * 1024

/** How long the contacts are still followed after the last avatar has gone. */
private const val KEPT_MILLIS = 5_000L

/** The size a picture is decoded at, and the side of the square cut from its middle. */
internal data class SquareCrop(val width: Int, val height: Int, val side: Int)

/**
 * How a picture of [width] by [height] pixels is decoded for a square of [wanted] pixels: only as
 * large as covers the square, never larger than it is.
 */
internal fun squareCrop(width: Int, height: Int, wanted: Int): SquareCrop {
    val scale = min(1.0, wanted.toDouble() / max(1, min(width, height)))

    // Rounded up, so that the short side still covers the square.
    fun scaled(length: Int) = max(1, ceil(length * scale - ROUNDING).toInt())
    val across = scaled(width)
    val down = scaled(height)
    return SquareCrop(across, down, minOf(wanted, across, down))
}

private const val ROUNDING = 1e-6

/** The middle of the picture in [bytes] as a square of at most [sidePx], or null. It blocks. */
private fun squarePicture(bytes: ByteArray, sidePx: Int): Bitmap? = try {
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
        val crop = squareCrop(info.size.width, info.size.height, sidePx)
        decoder.setTargetSize(crop.width, crop.height)
        val left = (crop.width - crop.side) / 2
        val top = (crop.height - crop.side) / 2
        decoder.crop = Rect(left, top, left + crop.side, top + crop.side)
    }
} catch (_: IOException) {
    null
} catch (_: RuntimeException) {
    // The platform's decoders report some damaged files this way.
    null
} catch (_: OutOfMemoryError) {
    null
}

/**
 * The avatar pictures of the people in [repositories]. [pictures] gives the store of their portrait
 * files, and [contactPhoto] the bytes of a contact's photo, or null; both are asked off the main
 * thread. [scope] runs for as long as the pictures are kept.
 */
internal class AppAvatarPictures(
    repositories: Repositories,
    private val pictures: () -> PortraitPictures,
    private val contactPhoto: suspend (FileRef) -> ByteArray?,
    private val dispatchers: AppDispatchers,
    scope: CoroutineScope,
) : AvatarPictures {
    private val library = AvatarLibrary<ImageBitmap>(
        // Contacts or portraits that cannot be read give no pictures of their own.
        index = combine(
            repositories.portraits.saved().catch { emit(emptyMap()) },
            repositories.contacts.contacts().catch { emit(emptyList()) },
            ::AvatarIndex,
        )
            .flowOn(dispatchers.compute)
            .stateIn(scope, SharingStarted.WhileSubscribed(KEPT_MILLIS), null),
        maxBytes = AVATAR_CACHE_BYTES,
        bytesOf = { it.asAndroidBitmap().allocationByteCount.toLong() },
        render = ::render,
    )

    override fun cached(subject: AvatarSubject, sidePx: Int): ImageBitmap? = library.cached(subject.person, sidePx)

    override fun picture(subject: AvatarSubject, sidePx: Int): Flow<ImageBitmap?> =
        library.picture(subject.person, sidePx)

    private suspend fun render(image: AvatarImage, sidePx: Int): ImageBitmap? = withContext(dispatchers.io) {
        when (image) {
            // An avatar draws no name, so a built-in background and a file need none.
            is AvatarImage.OfPortrait ->
                portraitStill(image.portrait, "", pictures(), sidePx, dispatchers.compute)

            is AvatarImage.OfContact -> contactPhoto(image.photo)?.let { squarePicture(it, sidePx) }
        }?.asImageBitmap()
    }
}
