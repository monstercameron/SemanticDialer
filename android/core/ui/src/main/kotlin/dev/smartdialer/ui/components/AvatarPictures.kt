// Where avatars get pictures from. Screens say whom an avatar stands for; the app decides what
// picture that person has, so a new kind of picture needs no change to any screen.

package dev.smartdialer.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import dev.smartdialer.model.PersonId
import kotlinx.coroutines.flow.Flow

/** Whom an avatar stands for. More about them can be added here as sources come to need it. */
@Immutable
data class AvatarSubject(val person: PersonId)

/**
 * The pictures of avatars. Implementations keep a bounded number in memory and decode off the main
 * thread, at the size asked for, so that lists can ask for every row they draw.
 */
@Stable
interface AvatarPictures {
    /**
     * The picture of [subject], [sidePx] pixels each way, when it is in memory now; otherwise null.
     * It is called while drawing a list, so it must return at once.
     */
    fun cached(subject: AvatarSubject, sidePx: Int): ImageBitmap?

    /**
     * The picture of [subject] at that size, as it is and as it changes: null while there is none.
     * Collecting is safe on the main thread, and stopping it stops work nobody else waits for.
     */
    fun picture(subject: AvatarSubject, sidePx: Int): Flow<ImageBitmap?>
}

/** Provided by the app beside the page's data. Without it, avatars show initials. */
val LocalAvatarPictures = staticCompositionLocalOf<AvatarPictures?> { null }

/** The picture of [subject] for an avatar of [size], or null while there is none to show. */
@Composable
internal fun avatarPicture(subject: AvatarSubject, size: Dp): ImageBitmap? {
    val pictures = LocalAvatarPictures.current ?: return null
    val side = with(LocalDensity.current) { size.roundToPx() }
    // Keyed, so that a row now showing someone else never shows the last one's picture.
    return key(pictures, subject, side) {
        // What is in memory shows in the first frame, as when a row scrolls back into view.
        val picture by produceState(pictures.cached(subject, side)) {
            pictures.picture(subject, side).collect { value = it }
        }
        picture
    }
}
