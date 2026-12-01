// The narrow door between portraits and the incoming call screen. It uses only model and Compose
// types, so it can move to core:ui unchanged for the calls feature to see it.

package dev.smartdialer.feature.portraits

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.smartdialer.model.Portrait

/** What the drawn portrait is, which decides what the screen writes over it. */
enum class CallArtwork {
    /** Typography, also as the stand-in for a picture: the name is already part of the artwork. */
    Name,

    /** A picture or background without the name, which the screen writes over it. */
    Picture,
}

/** Draws a caller's portrait. Get one from [callPortraitRenderer]. */
interface CallPortraitRenderer {
    /**
     * Fills [modifier]'s bounds with [portrait], cropped for the screen shape closest to them.
     * [name] is what typography draws. It draws at once: typography stands in until a picture is
     * decoded, and stays when the file is missing or unreadable, so ringing never waits.
     *
     * A video is silent and loops from its chosen moment. Movement runs only while [playing] is
     * true and Android's "remove animations" is off; otherwise a still is shown. Give the user a
     * way to turn [playing] off. [onArtwork] reports what is on screen, again when it changes.
     *
     * The drawing has no content description: the screen's own caller text names the caller.
     */
    @Composable
    fun CallPortrait(
        portrait: Portrait,
        name: String,
        playing: Boolean,
        modifier: Modifier,
        onArtwork: (CallArtwork) -> Unit,
    )
}
