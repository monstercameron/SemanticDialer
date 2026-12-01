// The color a picture lends to the call screens, as Android takes theme colors from a wallpaper:
// the most telling hue of the picture.

package dev.smartdialer.feature.portraits

import android.graphics.Bitmap
import dev.smartdialer.designsystem.SeedColor
import dev.smartdialer.designsystem.canTint
import dev.smartdialer.designsystem.hueAndChroma
import dev.smartdialer.model.FileRef
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.time.Duration
import kotlin.math.PI
import kotlin.math.roundToLong

/** The width and height, in pixels, a picture is read at. */
private const val SAMPLE_SIDE = 96

/** How finely hues are told apart, and how many bins to each side belong to one color. */
private const val HUE_BINS = 36
private const val NEIGHBORS = 1

/** A hue that covers less of the picture than this is too little to speak for it. */
private const val LEAST_SHARE = 0.01

/** Pixels more transparent than this are not part of the picture. */
private const val OPAQUE_ENOUGH = 250

/** The color of a picture without any, such as a black and white one: Android's own fallback. */
internal val NO_COLOR_FALLBACK: Long = SeedColor.Blue.argb

/** A color's hue bin, or -1 for a grey, and how strong the hue is. */
private data class Hue(val bin: Int, val chroma: Double)

private fun hueOf(rgb: Int): Hue {
    val argb = rgb.toLong() or 0xFF000000
    if (!canTint(argb)) return Hue(-1, 0.0)
    val color = hueAndChroma(argb)
    val turn = (color.hue + PI) / (2 * PI)
    return Hue((turn * HUE_BINS).toInt().coerceIn(0, HUE_BINS - 1), color.chroma)
}

/**
 * The color, as 0xFFRRGGBB, of the pixels given as 0xAARRGGBB: of the hue that is both common and
 * strong among them, the average of the pixels that have it. [NO_COLOR_FALLBACK] when no hue covers
 * enough of the picture.
 */
internal fun callColorOf(pixels: IntArray): Long {
    val weight = DoubleArray(HUE_BINS)
    val count = IntArray(HUE_BINS)
    val red = DoubleArray(HUE_BINS)
    val green = DoubleArray(HUE_BINS)
    val blue = DoubleArray(HUE_BINS)
    var all = 0
    // Pictures repeat colors, so each is measured once.
    val measured = HashMap<Int, Hue>()
    for (pixel in pixels) {
        if (pixel ushr 24 < OPAQUE_ENOUGH) continue
        all++
        val rgb = pixel and 0xFFFFFF
        val (bin, chroma) = measured.getOrPut(rgb) { hueOf(rgb) }
        if (bin < 0) continue
        weight[bin] += chroma
        count[bin]++
        red[bin] += chroma * (rgb shr 16 and 0xFF)
        green[bin] += chroma * (rgb shr 8 and 0xFF)
        blue[bin] += chroma * (rgb and 0xFF)
    }

    // Hues go round, so the last bin is beside the first.
    fun window(center: Int) = (-NEIGHBORS..NEIGHBORS).map { (center + it).mod(HUE_BINS) }
    val best = (0 until HUE_BINS)
        .filter { center -> window(center).sumOf { count[it] } > all * LEAST_SHARE }
        .maxByOrNull { center -> window(center).sumOf { weight[it] } }
        ?: return NO_COLOR_FALLBACK
    val bins = window(best)
    val total = bins.sumOf { weight[it] }
    fun average(sums: DoubleArray) = (bins.sumOf { sums[it] } / total).roundToLong().coerceIn(0, 255)
    return 0xFF000000 or (average(red) shl 16) or (average(green) shl 8) or average(blue)
}

/**
 * The call color of the copy [file], a video's taken at [at], or null when it cannot be read. Safe
 * to call on the main thread: [pictures] decodes elsewhere, and the pixels are read on [computing].
 */
internal suspend fun pictureColor(
    pictures: PortraitPictures,
    file: FileRef,
    at: Duration,
    computing: CoroutineDispatcher,
): Long? {
    val picture = pictures.still(file, SAMPLE_SIDE, SAMPLE_SIDE, at) ?: return null
    return withContext(computing) {
        try {
            samplePixels(picture)?.let(::callColorOf)
        } catch (_: OutOfMemoryError) {
            null
        }
    }
}

/** [picture] squeezed into a small square, which is enough to tell its colors. */
private fun samplePixels(picture: Bitmap): IntArray? {
    // A picture kept in graphics memory cannot be read.
    val readable = if (picture.config == Bitmap.Config.HARDWARE) {
        picture.copy(Bitmap.Config.ARGB_8888, false) ?: return null
    } else {
        picture
    }
    val small = Bitmap.createScaledBitmap(readable, SAMPLE_SIDE, SAMPLE_SIDE, true)
    val pixels = IntArray(SAMPLE_SIDE * SAMPLE_SIDE)
    small.getPixels(pixels, 0, SAMPLE_SIDE, 0, 0, SAMPLE_SIDE, SAMPLE_SIDE)
    return pixels
}
