// The picture layer of the call screens: the veil that keeps text readable over a portrait, the
// theme of a page a portrait fills, and the portrait kept behind a call under way.

package dev.smartdialer.feature.calls.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.res.stringResource
import dev.smartdialer.designsystem.ColorSource
import dev.smartdialer.designsystem.MIN_TEXT_CONTRAST
import dev.smartdialer.designsystem.PICTURE_SCRIM_ALPHA
import dev.smartdialer.designsystem.SeedColor
import dev.smartdialer.designsystem.SmartDialerTheme
import dev.smartdialer.designsystem.ThemeMode
import dev.smartdialer.designsystem.ThemeSettings
import dev.smartdialer.designsystem.canTint
import dev.smartdialer.designsystem.contrastRatio
import dev.smartdialer.feature.calls.CallerPicture
import dev.smartdialer.feature.calls.R
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.PortraitType
import dev.smartdialer.model.mayMove
import dev.smartdialer.ui.a11y.rememberAnimationsRemoved
import dev.smartdialer.ui.components.PortraitView

/**
 * How strongly artwork is veiled, so that the dark theme's text stays readable on any picture, a
 * white one included. Each number is the share of the veil's color.
 */
internal object PortraitScrim {
    /** The dark pill behind a short line of text on a ringing screen. */
    const val PILL = PICTURE_SCRIM_ALPHA

    /** The pill behind the large name, which needs less contrast than small text. */
    const val NAME_PILL = 0.55f

    /** Where the ringing screen's veil lies: the share of the height, and how dark it is there. */
    val ringing: List<Pair<Float, Float>> = listOf(0f to 0.55f, 0.32f to 0f, 0.45f to 0f, 0.72f to 0.6f, 1f to 0.7f)

    /**
     * The even veil over a portrait behind a call under way, where text and controls lie anywhere,
     * for a page in [colors]. Artwork made of [letters] competes with the text more than a picture
     * does. In colors whose text would be hard to read over a white picture, the veil is as much
     * stronger as that takes.
     */
    fun backdrop(letters: Boolean, colors: ColorScheme): Float {
        val texts = listOf(colors.onSurface, colors.onSurfaceVariant, colors.primary)
        var percent = if (letters) LETTERS_VEIL else PICTURE_VEIL
        while (percent < FULL && texts.any { overWhite(it, colors.surfaceContainer, percent) < MIN_TEXT_CONTRAST }) {
            percent++
        }
        return percent / FULL.toFloat()
    }

    /** The contrast of [text] on the [veil] at [percent] over the brightest picture there can be. */
    private fun overWhite(text: Color, veil: Color, percent: Int): Float =
        contrastRatio(text, veil.copy(alpha = percent / FULL.toFloat()).compositeOver(Color.White))

    private const val LETTERS_VEIL = 90
    private const val PICTURE_VEIL = 82
    private const val FULL = 100
}

/** A page's colors: [settings], or those made from [tint] in the settings' style. */
@Immutable
internal data class CallTheme(val settings: ThemeSettings, val tint: Long? = null)

/**
 * [base] in the colors of [portrait] where it asks for matching call colors: of the offered color
 * it names, else tinted with the color it carries, such as that of its picture or built-in
 * background. A grey says nothing, so the user's colors stay.
 */
internal fun matchedTheme(base: ThemeSettings, portrait: Portrait?): CallTheme {
    if (portrait == null || !portrait.matchColors) return CallTheme(base)
    val seed = SeedColor.entries.firstOrNull { it.argb == portrait.seedColor }
    return when {
        seed != null -> CallTheme(base.copy(source = ColorSource.Seed, seed = seed, secondSeed = seed))
        canTint(portrait.seedColor) -> CallTheme(base, tint = portrait.seedColor)
        else -> CallTheme(base)
    }
}

/**
 * The theme of a page that [portrait] fills: dark, whatever the user's choice, and matched to the
 * portrait where it asks.
 */
internal fun portraitTheme(base: ThemeSettings, portrait: Portrait): CallTheme =
    matchedTheme(base.copy(mode = ThemeMode.Dark), portrait)

/**
 * [content] in [theme], or in the theme around it when that is null. The content is moved, not made
 * again, when a portrait arrives or goes, so nothing on the page starts over.
 */
@Composable
internal fun PortraitThemed(theme: CallTheme?, content: @Composable () -> Unit) {
    val current by rememberUpdatedState(content)
    val page = remember { movableContentOf { current() } }
    if (theme == null) page() else SmartDialerTheme(theme.settings, theme.tint, page)
}

/** [picture] filling the page behind a call under way, veiled. It moves only while [playing]. */
@Composable
internal fun PortraitBackdrop(picture: CallerPicture, playing: Boolean, modifier: Modifier = Modifier) {
    var nameDrawn by remember(picture.portrait.person) { mutableStateOf(true) }
    val colors = MaterialTheme.colorScheme
    val page = colors.surfaceContainer
    val draw = picture.draw
    Box(modifier.background(page)) {
        if (draw == null) {
            PortraitView(picture.portrait.toCard(picture.name), Modifier.fillMaxSize(), paused = !playing)
        } else {
            draw(playing, Modifier.fillMaxSize()) { nameDrawn = it }
        }
        val letters = if (draw == null) picture.portrait.type != PortraitType.Preset else nameDrawn
        val veil = remember(colors, letters) { PortraitScrim.backdrop(letters, colors) }
        Box(Modifier.fillMaxSize().background(page.copy(alpha = veil)))
    }
}

/**
 * The way to stop what moves in [portrait], and to start it again. Nothing is shown where nothing
 * moves, which includes a phone set to remove animations.
 */
@Composable
internal fun PortraitPauseButton(
    portrait: Portrait,
    playing: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!portrait.mayMove || rememberAnimationsRemoved()) return
    IconButton(
        onClick = onToggle,
        modifier = modifier,
        colors = IconButtonDefaults.iconButtonColors(
            containerColor = MaterialTheme.colorScheme.scrim.copy(alpha = PortraitScrim.PILL),
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Icon(
            if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            contentDescription = stringResource(
                if (playing) R.string.calls_portrait_pause else R.string.calls_portrait_play,
            ),
        )
    }
}
