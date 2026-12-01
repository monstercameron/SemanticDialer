// Themes in a color that none of the generated schemes was made from, such as one taken from a
// picture. A generated scheme is turned to the color's hue, and every role keeps its lightness, so
// that the contrast the generated colors are tested for holds for any color.

package dev.smartdialer.designsystem

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

/** The hue of a color in radians and how colorful it is, both measured in Oklab. */
class HueChroma(val hue: Double, val chroma: Double)

/** The least chroma of a color whose hue says anything; below it the color is a grey. */
private const val LEAST_CHROMA = 0.025

/*
 * Colors darker than the line between a scheme's grounds and what is written on them are rounded
 * down and lighter ones up, which never lowers a contrast. In a dark scheme the grounds are the
 * darker side of that line, in a light one the lighter.
 */
private const val DARK_SCHEME_LINE = 0.1
private const val LIGHT_SCHEME_LINE = 0.3

private const val RED = 0.2126
private const val GREEN = 0.7152
private const val BLUE = 0.0722

/** The hue and chroma of [argb], a color as 0xAARRGGBB whose transparency is ignored. */
fun hueAndChroma(argb: Long): HueChroma {
    val lab = oklab(opaque(argb))
    return HueChroma(atan2(lab[2], lab[1]), hypot(lab[1], lab[2]))
}

/** Whether a theme can be tinted with [argb]: it has a hue, so it is not a grey, black or white. */
fun canTint(argb: Long): Boolean = hueAndChroma(argb).chroma >= LEAST_CHROMA

/**
 * [scheme], generated from [SeedColor.Blue], with its colors turned by the difference between that
 * seed's hue and the hue of [tint]. Each keeps its luminance. The error colors and the scrim stay,
 * because red means something.
 */
internal fun tintedScheme(scheme: ColorScheme, tint: Long): ColorScheme {
    val by = hueAndChroma(tint).hue - hueAndChroma(SeedColor.Blue.argb).hue
    val dark = scheme.surface.relativeLuminance() < 0.5
    val line = if (dark) DARK_SCHEME_LINE else LIGHT_SCHEME_LINE
    fun Color.t() = turned(by, line)
    return scheme.copy(
        primary = scheme.primary.t(),
        onPrimary = scheme.onPrimary.t(),
        primaryContainer = scheme.primaryContainer.t(),
        onPrimaryContainer = scheme.onPrimaryContainer.t(),
        inversePrimary = scheme.inversePrimary.t(),
        secondary = scheme.secondary.t(),
        onSecondary = scheme.onSecondary.t(),
        secondaryContainer = scheme.secondaryContainer.t(),
        onSecondaryContainer = scheme.onSecondaryContainer.t(),
        tertiary = scheme.tertiary.t(),
        onTertiary = scheme.onTertiary.t(),
        tertiaryContainer = scheme.tertiaryContainer.t(),
        onTertiaryContainer = scheme.onTertiaryContainer.t(),
        background = scheme.background.t(),
        onBackground = scheme.onBackground.t(),
        surface = scheme.surface.t(),
        onSurface = scheme.onSurface.t(),
        surfaceVariant = scheme.surfaceVariant.t(),
        onSurfaceVariant = scheme.onSurfaceVariant.t(),
        surfaceTint = scheme.surfaceTint.t(),
        inverseSurface = scheme.inverseSurface.t(),
        inverseOnSurface = scheme.inverseOnSurface.t(),
        outline = scheme.outline.t(),
        outlineVariant = scheme.outlineVariant.t(),
        surfaceBright = scheme.surfaceBright.t(),
        surfaceDim = scheme.surfaceDim.t(),
        surfaceContainer = scheme.surfaceContainer.t(),
        surfaceContainerHigh = scheme.surfaceContainerHigh.t(),
        surfaceContainerHighest = scheme.surfaceContainerHighest.t(),
        surfaceContainerLow = scheme.surfaceContainerLow.t(),
        surfaceContainerLowest = scheme.surfaceContainerLowest.t(),
        primaryFixed = scheme.primaryFixed.t(),
        primaryFixedDim = scheme.primaryFixedDim.t(),
        onPrimaryFixed = scheme.onPrimaryFixed.t(),
        onPrimaryFixedVariant = scheme.onPrimaryFixedVariant.t(),
        secondaryFixed = scheme.secondaryFixed.t(),
        secondaryFixedDim = scheme.secondaryFixedDim.t(),
        onSecondaryFixed = scheme.onSecondaryFixed.t(),
        onSecondaryFixedVariant = scheme.onSecondaryFixedVariant.t(),
        tertiaryFixed = scheme.tertiaryFixed.t(),
        tertiaryFixedDim = scheme.tertiaryFixedDim.t(),
        onTertiaryFixed = scheme.onTertiaryFixed.t(),
        onTertiaryFixedVariant = scheme.onTertiaryFixedVariant.t(),
    )
}

private fun opaque(argb: Long) = Color(argb or 0xFF000000)

private fun Color.relativeLuminance() = luminanceOf(linear(red), linear(green), linear(blue))

/** This color with its hue turned [by] radians, and the same luminance, rounded away from [line]. */
private fun Color.turned(by: Double, line: Double): Color {
    val wanted = relativeLuminance()
    val lab = oklab(this)
    val chroma = hypot(lab[1], lab[2])
    val hue = atan2(lab[2], lab[1]) + by
    val rgb = linearRgb(lab[0], chroma * cos(hue), chroma * sin(hue))
    val got = luminanceOf(rgb[0], rgb[1], rgb[2])
    for (i in rgb.indices) {
        rgb[i] = when {
            // Darkened evenly, or mixed with white, until the luminance is the wanted one.
            got > wanted -> rgb[i] * wanted / got

            got < wanted -> rgb[i] + (1 - rgb[i]) * (wanted - got) / (1 - got)

            else -> rgb[i]
        }
    }
    val dark = wanted < line
    val steps = IntArray(rgb.size) {
        val exact = gamma(rgb[it]) * 255
        // A hair of tolerance, so that a value that is whole already is not moved by rounding errors.
        val rounded = if (dark) floor(exact + ROUNDING) else ceil(exact - ROUNDING)
        rounded.toInt().coerceIn(0, 255)
    }
    return Color(steps[0], steps[1], steps[2], alpha = toArgb() ushr 24)
}

private const val ROUNDING = 1e-3

private fun luminanceOf(r: Double, g: Double, b: Double) = RED * r + GREEN * g + BLUE * b

private fun linear(channel: Float): Double =
    if (channel <= 0.04045f) channel / 12.92 else ((channel + 0.055) / 1.055).pow(2.4)

private fun gamma(channel: Double): Double {
    val held = channel.coerceIn(0.0, 1.0)
    return if (held <= 0.0031308) held * 12.92 else 1.055 * held.pow(1 / 2.4) - 0.055
}

/** Lightness, green to red and blue to yellow in Oklab. */
private fun oklab(color: Color): DoubleArray {
    val r = linear(color.red)
    val g = linear(color.green)
    val b = linear(color.blue)
    val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
    val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
    val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
    return doubleArrayOf(
        0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
        1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
        0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s,
    )
}

/** Linear red, green and blue of an Oklab color, held within what a screen can show. */
private fun linearRgb(lightness: Double, a: Double, b: Double): DoubleArray {
    val l = (lightness + 0.3963377774 * a + 0.2158037573 * b).pow(3)
    val m = (lightness - 0.1055613458 * a - 0.0638541728 * b).pow(3)
    val s = (lightness - 0.0894841775 * a - 1.2914855480 * b).pow(3)
    return doubleArrayOf(
        (4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s).coerceIn(0.0, 1.0),
        (-1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s).coerceIn(0.0, 1.0),
        (-0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s).coerceIn(0.0, 1.0),
    )
}
