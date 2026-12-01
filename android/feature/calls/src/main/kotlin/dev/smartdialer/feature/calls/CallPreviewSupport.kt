// What the app lends the previews on the call pages: the user's real pictures and the sound a
// caller would ring with. The app provides it, because this module may not depend on portraits or
// sounds.

package dev.smartdialer.feature.calls

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import dev.smartdialer.designsystem.ThemeSettings
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Portrait
import kotlinx.coroutines.flow.StateFlow

/** What a preview of the ringing is doing. */
@Immutable
data class PreviewRingState(
    /** Something is heard or felt now. */
    val playing: Boolean = false,
    /** Why less happens than was asked, such as that the phone is silent. */
    @param:StringRes val notice: Int? = null,
)

/**
 * Plays what one person's calls ring with: their ringtone, or their portrait video's sound where
 * chosen, with their vibration. It makes no noise until [toggle] is called.
 */
interface PreviewRing {
    val state: StateFlow<PreviewRingState>

    /** Starts the ringing of [person], who calls from [number], and stops it when it is playing. */
    fun toggle(person: PersonId?, number: PhoneNumber?)

    /** Ends it. Safe to repeat. */
    fun stop()
}

/** What the previews have beyond the repositories. */
@Immutable
class CallPreviewSupport(
    /** A portrait ready to be drawn, files included. Null draws only what needs no file. */
    val picture: ((Portrait, String) -> CallerPicture)? = null,
    /** Null where a preview cannot be heard. */
    val ring: PreviewRing? = null,
    /** The user's theme, from which that of a previewed portrait is made. */
    val theme: ThemeSettings = ThemeSettings(),
)

/** Provided by the app around the call pages. Without it, previews show no files and are silent. */
val LocalCallPreviewSupport = staticCompositionLocalOf { CallPreviewSupport() }
