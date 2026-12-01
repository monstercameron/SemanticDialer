package dev.smartdialer.designsystem

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Themes tinted with colors that no scheme was generated from, such as colors of pictures. */
class TintTest {
    /** Every hue at several strengths and lightnesses, as a picture could give. */
    private val tints: List<Long> = buildList {
        for (hue in 0 until 360 step 10) {
            for (saturation in listOf(0.35f, 0.7f, 1f)) {
                for (value in listOf(0.35f, 0.7f, 1f)) {
                    add(Color.hsv(hue.toFloat(), saturation, value).toArgb().toLong() and 0xFFFFFFFF)
                }
            }
        }
    }

    private val bases = ColorStyle.entries.flatMap { style ->
        listOf(false, true).map { dark -> schemeKey(style, SeedColor.Blue, SeedColor.Blue, dark) to dark }
    }

    private class Pair(val name: String, val text: Color, val ground: Color, val least: Float)

    /** The pairs ContrastTest asks of the generated schemes. */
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
                text("primary on $name", c.primary, ground),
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
            large("call on surfaceBright", call.call, c.surfaceBright),
        )
    }

    @Test
    fun everyTintedSchemeKeepsItsTextAndControlsReadable() {
        val low = mutableListOf<String>()
        for ((key, dark) in bases) {
            val base = generatedScheme(key, dark)
            val call = callColors(key)
            for (tint in tints) {
                for (pair in pairs(tintedScheme(base, tint), call)) {
                    val ratio = contrastRatio(pair.text, pair.ground)
                    if (ratio < pair.least) low += "$key ${tint.toString(16)}: ${pair.name} is %.2f".format(ratio)
                }
            }
        }
        assertTrue(low.size.toString() + " too low:\n" + low.take(40).joinToString("\n"), low.isEmpty())
    }

    // A portrait that fills the screen has pills under its text, over what may be a white picture.
    @Test
    fun tintedTextOnAPictureIsReadableEvenWhenThePictureIsWhite() {
        for ((key, dark) in bases.filter { it.second }) {
            val base = generatedScheme(key, dark)
            for (tint in tints) {
                val tinted = tintedScheme(base, tint)
                val pill = tinted.scrim.copy(alpha = PICTURE_SCRIM_ALPHA).compositeOver(Color.White)
                assertTrue(contrastRatio(tinted.onSurface, pill) >= MIN_TEXT_CONTRAST)
            }
        }
    }

    @Test
    fun theHueFollowsTheTintAndTheErrorColorsStay() {
        val base = generatedScheme("tonal-blue-dark", dark = true)
        for (tint in listOf(0xFFB00020, 0xFF2E7D32, 0xFF7B1E3A, 0xFFE8710A)) {
            val tinted = tintedScheme(base, tint)
            val wanted = hueAndChroma(tint).hue
            val got = hueAndChroma(tinted.primary.toArgb().toLong() and 0xFFFFFFFF).hue
            val apart = abs(Math.atan2(Math.sin(wanted - got), Math.cos(wanted - got)))
            // Within 25 degrees: keeping the lightness may move a color's hue a little.
            assertTrue("${tint.toString(16)} is $apart apart", apart < Math.toRadians(25.0))
            assertNotEquals(base.primary, tinted.primary)
            assertEquals(base.error, tinted.error)
            assertEquals(base.errorContainer, tinted.errorContainer)
            assertEquals(base.scrim, tinted.scrim)
        }
    }

    @Test
    fun greysBlackAndWhiteHaveNoHueToTintWith() {
        for (grey in listOf(0xFF000000, 0xFFFFFFFF, 0xFF777777, 0xFF010203)) {
            assertFalse(grey.toString(16), canTint(grey))
        }
        for (color in SeedColor.entries.map { it.argb } + listOf(0xFF4A5D70, 0xFF2D6A62, 0xFF7B1E3A)) {
            assertTrue(color.toString(16), canTint(color))
        }
    }
}
