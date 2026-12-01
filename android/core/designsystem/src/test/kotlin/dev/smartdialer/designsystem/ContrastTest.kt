package dev.smartdialer.designsystem

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Contrast of the generated colors, for every seed, light and dark. Wallpaper colors come from the
 * phone and are not covered here.
 */
class ContrastTest {
    private class Pair(val name: String, val text: Color, val ground: Color, val least: Float)

    private fun pairs(c: ColorScheme, call: CallColors): List<Pair> {
        fun text(name: String, on: Color, ground: Color) = Pair(name, on, ground, MIN_TEXT_CONTRAST)
        fun large(name: String, on: Color, ground: Color) = Pair(name, on, ground, MIN_LARGE_CONTRAST)
        val grounds = listOf(
            "surface" to c.surface,
            "surfaceBright" to c.surfaceBright,
            "surfaceContainer" to c.surfaceContainer,
            "surfaceContainerHigh" to c.surfaceContainerHigh,
        )
        return grounds.flatMap { (name, ground) ->
            listOf(
                text("onSurface on $name", c.onSurface, ground),
                text("onSurfaceVariant on $name", c.onSurfaceVariant, ground),
                // Group titles and text buttons.
                text("primary on $name", c.primary, ground),
                // The Decline hint of the answer control.
                text("error on $name", c.error, ground),
                large("outline on $name", c.outline, ground),
            )
        } + listOf(
            text("onPrimary", c.onPrimary, c.primary),
            text("onPrimaryContainer", c.onPrimaryContainer, c.primaryContainer),
            text("onSecondary", c.onSecondary, c.secondary),
            text("onSecondaryContainer", c.onSecondaryContainer, c.secondaryContainer),
            text("onTertiaryContainer", c.onTertiaryContainer, c.tertiaryContainer),
            text("onError", c.onError, c.error),
            text("onErrorContainer", c.onErrorContainer, c.errorContainer),
            text("inverseOnSurface", c.inverseOnSurface, c.inverseSurface),
            text("onCall", call.onCall, call.call),
            text("onWarnContainer", call.onWarnContainer, call.warnContainer),
            // The answer handle against its track.
            large("call on surfaceBright", call.call, c.surfaceBright),
        )
    }

    @Test
    fun theMeasureRunsFromOneToTwentyOne() {
        assertEquals(21f, contrastRatio(Color.Black, Color.White), 0.01f)
        assertEquals(1f, contrastRatio(Color.White, Color.White), 0.01f)
    }

    @Test
    fun everySchemeKeepsItsTextAndControlsReadable() {
        val low = mutableListOf<String>()
        for (key in GeneratedColors.schemes.keys) {
            val scheme = generatedScheme(key, key.endsWith("-dark"))
            for (pair in pairs(scheme, callColors(key))) {
                val ratio = contrastRatio(pair.text, pair.ground)
                if (ratio < pair.least) low += "$key: ${pair.name} is %.2f".format(ratio)
            }
        }
        assertTrue(low.size.toString() + " too low:\n" + low.joinToString("\n"), low.isEmpty())
    }

    // A portrait that fills the screen is shown in a dark theme, over a picture that may be white.
    @Test
    fun textOnAPictureIsReadableEvenWhenThePictureIsWhite() {
        for (key in GeneratedColors.schemes.keys.filter { it.endsWith("-dark") }) {
            val scheme = generatedScheme(key, dark = true)
            val ground = scheme.scrim.copy(alpha = PICTURE_SCRIM_ALPHA).compositeOver(Color.White)
            val ratio = contrastRatio(scheme.onSurface, ground)
            assertTrue("$key is $ratio", ratio >= MIN_TEXT_CONTRAST)
        }
        // The names under the portraits in the gallery.
        val dark = Color.Black.copy(alpha = PICTURE_SCRIM_ALPHA).compositeOver(Color.White)
        assertTrue(contrastRatio(Color.White.copy(alpha = 0.85f), dark) >= MIN_TEXT_CONTRAST)
    }
}
