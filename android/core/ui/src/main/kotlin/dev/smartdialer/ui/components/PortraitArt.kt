package dev.smartdialer.ui.components

import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.DrawResult
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import dev.smartdialer.ui.data.PortraitCard
import dev.smartdialer.ui.data.PortraitType
import dev.smartdialer.ui.data.PresetArt
import dev.smartdialer.ui.data.TypeLayout
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

// ---- Preset backgrounds ----

private const val AURORA_SECONDS = 8f

/** A top-to-bottom gradient; moving presets drift a slanted, oversized gradient back and forth. */
internal fun CacheDrawScope.presetPortrait(preset: PresetArt, clock: FloatState): DrawResult {
    val colors = preset.gradient().map { Color(it) }
    if (!preset.moving) {
        val brush = Brush.verticalGradient(colors)
        return onDrawBehind { drawRect(brush) }
    }
    return onDrawBehind {
        val (start, end) = drift(size, clock.floatValue)
        drawRect(Brush.linearGradient(colors, start = start, end = end))
    }
}

/** The colors along the gradient. A moving one ends on its first color, so both edges look alike. */
private fun PresetArt.gradient(): List<Long> = if (moving) colors + colors.first() else colors

/** Where a moving gradient starts and ends over [bounds], [seconds] into its movement. */
private fun drift(bounds: Size, seconds: Float): Pair<Offset, Offset> {
    val swing = swing(seconds / AURORA_SECONDS + 0.5f)
    // The gradient covers three times the bounds, slanted down to the right.
    val big = Size(bounds.width * 3f, bounds.height * 3f)
    val shift = Offset((bounds.width - big.width) * swing, (bounds.height - big.height) * (0.3f + 0.4f * swing))
    val dx = 0.866f
    val dy = 0.5f
    val reach = (big.width * dx + big.height * dy) / 2f
    val center = Offset(big.width / 2f, big.height / 2f) + shift
    val along = Offset(dx * reach, dy * reach)
    return (center - along) to (center + along)
}

// ---- Still pictures ----

/**
 * [card] as a picture of [sidePx] pixels each way, as it looks before it moves: what stands for a
 * typography or preset portrait outside the screens, such as in a notification. It needs no window
 * and is safe to call off the main thread, where it belongs.
 */
fun portraitArtStill(card: PortraitCard, sidePx: Int): Bitmap {
    val picture = Bitmap.createBitmap(sidePx, sidePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(picture)
    val side = sidePx.toFloat()
    when (card.type) {
        PortraitType.Typography -> {
            val art = typeArt(card, side, side, mutableFloatStateOf(0f))
            canvas.drawColor(art.ground)
            art.letters(canvas)
        }

        PortraitType.Preset -> {
            val bounds = Size(side, side)
            val (start, end) = if (card.preset.moving) {
                drift(bounds, 0f)
            } else {
                Offset.Zero to Offset(0f, side)
            }
            val paint = Paint().apply {
                shader = LinearGradient(
                    start.x,
                    start.y,
                    end.x,
                    end.y,
                    card.preset.gradient().map { Color(it).toArgb() }.toIntArray(),
                    null,
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(0f, 0f, side, side, paint)
        }
    }
    return picture
}

/** Maps a running phase to 0..1..0 with easing at both ends. */
private fun swing(phase: Float): Float = ((1.0 - cos(PI * phase)) / 2.0).toFloat()

// ---- Typography ----

private class Inks(val ground: Int, val deep: Int, val main: Int, val accent: Int)

/** Four tones of the seed color: a dark ground, a deep ink, a light ink and a turned-hue accent. */
private fun inksFor(seed: Long): Inks {
    val color = Color(seed or 0xFF000000)
    val r = linear(color.red)
    val g = linear(color.green)
    val b = linear(color.blue)
    // Oklab hue and chroma of the seed.
    val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
    val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
    val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
    val a = 1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s
    val bb = 0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s
    val hue = atan2(bb, a)
    val mainChroma = max(hypot(a, bb), 0.13)
    val accentHue = hue + 70.0 * PI / 180.0
    return Inks(
        ground = tone(14.0, mainChroma, hue),
        deep = tone(28.0, mainChroma, hue),
        main = tone(80.0, mainChroma, hue),
        accent = tone(72.0, 0.13, accentHue),
    )
}

private fun linear(channel: Float): Double =
    if (channel <= 0.04045f) channel / 12.92 else ((channel + 0.055) / 1.055).pow(2.4)

private fun gamma(channel: Double): Float =
    (if (channel <= 0.0031308) channel * 12.92 else 1.055 * channel.pow(1 / 2.4) - 0.055)
        .toFloat().coerceIn(0f, 1f)

/** A color of the given lightness (0 to 100), losing chroma until it fits the screen's gamut. */
private fun tone(lightness: Double, chroma: Double, hue: Double): Int {
    val luminance = if (lightness > 8) ((lightness + 16) / 116).pow(3) else lightness / 903.3
    val okL = cbrt(luminance)
    var c = chroma
    while (true) {
        val a = c * cos(hue)
        val b = c * sin(hue)
        val l = (okL + 0.3963377774 * a + 0.2158037573 * b).pow(3)
        val m = (okL - 0.1055613458 * a - 0.0638541728 * b).pow(3)
        val s = (okL - 0.0894841775 * a - 1.2914855480 * b).pow(3)
        val red = 4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s
        val green = -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s
        val blue = -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s
        val fits = red in -0.001..1.001 && green in -0.001..1.001 && blue in -0.001..1.001
        if (fits || c < 0.004) return Color(gamma(red), gamma(green), gamma(blue)).toArgb()
        c *= 0.94
    }
}

/** The system font at any weight, made once per weight. Still pictures ask from other threads. */
private object PortraitFonts {
    private val faces = ConcurrentHashMap<Int, Typeface>()

    fun weight(weight: Int): Typeface = faces.getOrPut(weight) {
        val probe = Paint().apply { typeface = Typeface.DEFAULT }
        val varied = probe.setFontVariationSettings("'wght' $weight")
        (if (varied) probe.typeface else null) ?: Typeface.create(Typeface.DEFAULT, weight, false)
    }
}

private fun inkPaint(weight: Int) =
    Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
        typeface = PortraitFonts.weight(weight)
        textAlign = Paint.Align.CENTER
    }

/** Height of a capital letter as a share of the text size, used to center lines optically. */
private fun Paint.capRatio(): Float {
    val bounds = Rect()
    textSize = 100f
    textScaleX = 1f
    getTextBounds("H", 0, 1, bounds)
    return -bounds.top / 100f
}

/** Width of [text] at the given size and horizontal stretch. */
private fun Paint.widthOf(text: String, size: Float, stretch: Float): Float {
    textSize = size
    textScaleX = stretch
    return measureText(text)
}

private fun String.firstLetter(): String = substring(0, offsetByCodePoints(0, 1))

private fun String.letterCount(): Int = codePointCount(0, length)

/** Wide landscape bounds hold several columns of a repeating design, so the letters stay tall. */
private fun columnsFor(width: Float, height: Float): Int = (width / (height * 0.7f)).roundToInt().coerceAtLeast(1)

/** The person's name as artwork, laid out from the width and height of the bounds. */
internal fun CacheDrawScope.typePortrait(card: PortraitCard, clock: FloatState): DrawResult {
    val art = typeArt(card, size.width, size.height, clock)
    return onDrawBehind {
        drawRect(Color(art.ground))
        drawIntoCanvas { art.letters(it.nativeCanvas) }
    }
}

/** Typography laid out for some bounds: the color behind it and what draws the letters over that. */
private class TypeArt(val ground: Int, val letters: (Canvas) -> Unit)

private fun typeArt(card: PortraitCard, width: Float, height: Float, clock: FloatState): TypeArt {
    val inks = inksFor(card.seed)
    val words = card.name.uppercase().split(' ').filter { it.isNotBlank() }.ifEmpty { listOf("?") }
    // Letter style: wide, bold or light.
    val weight = when (card.letterStyle) {
        1 -> 900
        2 -> 200
        else -> 800
    }
    val stretch = when (card.letterStyle) {
        1 -> 0.65f
        2 -> 1f
        else -> 1.25f
    }
    val paint = inkPaint(weight)
    val cap = paint.capRatio()

    val art: (Canvas) -> Unit = if (width < 1f || height < 1f) {
        { }
    } else {
        when (card.layout) {
            TypeLayout.Initials -> initialsArt(words, width, height, stretch, cap, paint, inks)
            TypeLayout.Stack -> stackArt(words.first(), width, height, cap, paint, inks)
            TypeLayout.Poster -> posterArt(words.take(4), width, height, cap, paint, inks)
            TypeLayout.Vertical -> verticalArt(words.first(), width, height, stretch, cap, paint, inks)
            TypeLayout.Flow -> flowArt(words.first(), width, height, cap, paint, inks, clock)
        }
    }
    return TypeArt(inks.ground, art)
}

/** Two giant, overlapping initials. */
private fun initialsArt(
    words: List<String>,
    width: Float,
    height: Float,
    stretch: Float,
    cap: Float,
    paint: Paint,
    inks: Inks,
): (Canvas) -> Unit {
    val letters = words.take(2).map { it.firstLetter() }
    val pair = letters.size == 2
    val textSize = min(width * 0.92f, height * 0.52f)
    val widest = letters.maxOf { paint.widthOf(it, textSize, stretch) }
    // A pair is shifted apart by 16% of each letter, so it needs 1.32 letter widths.
    val room = if (pair) width / 1.32f else width * 0.96f
    val fitted = if (widest > room) stretch * room / widest else stretch
    val widths = letters.map { paint.widthOf(it, textSize, fitted) }
    val second = Paint(paint).apply { blendMode = BlendMode.SCREEN }
    val top = (height - textSize * if (pair) 1.48f else 0.82f) / 2f
    return { canvas ->
        letters.forEachIndexed { i, letter ->
            val ink = if (i == 0) paint else second
            ink.textSize = textSize
            ink.textScaleX = fitted
            ink.color = if (i == 0) inks.main else inks.accent
            val shift = if (!pair) 0f else widths[i] * if (i == 0) -0.16f else 0.16f
            val middle = top + textSize * (0.41f + 0.66f * i)
            canvas.drawText(letter, width / 2f + shift, middle + cap * textSize / 2f, ink)
        }
    }
}

/** One line of [text] stretched across [lineWidth]; short words are stretched less. */
private fun Canvas.drawSpread(
    text: String,
    centerX: Float,
    middle: Float,
    lineWidth: Float,
    lineHeight: Float,
    cap: Float,
    paint: Paint,
) {
    val span = min(0.96f, text.letterCount() * 0.22f) * lineWidth
    val natural = paint.widthOf(text, lineHeight, 1f)
    if (natural <= 0f) return
    paint.textScaleX = span / natural
    drawText(text, centerX, middle + cap * lineHeight / 2f, paint)
}

/** The first name repeated down the screen. */
private fun stackArt(
    word: String,
    width: Float,
    height: Float,
    cap: Float,
    paint: Paint,
    inks: Inks,
): (Canvas) -> Unit {
    val columns = columnsFor(width, height)
    val columnWidth = width / columns
    val lineHeight = columnWidth * 0.27f
    val rows = ceil(height / lineHeight).toInt()
    val colors = intArrayOf(inks.main, inks.deep, inks.accent)
    return { canvas ->
        for (column in 0 until columns) {
            for (row in 0 until rows) {
                paint.color = colors[(row + column) % colors.size]
                canvas.drawSpread(
                    word,
                    columnWidth * (column + 0.5f),
                    lineHeight * (row + 0.5f),
                    columnWidth,
                    lineHeight,
                    cap,
                    paint,
                )
            }
        }
    }
}

/** Each part of the name as wide as the screen. */
private fun posterArt(
    words: List<String>,
    width: Float,
    height: Float,
    cap: Float,
    paint: Paint,
    inks: Inks,
): (Canvas) -> Unit {
    val fullWidth = width * 0.96f
    val gap = height * 0.01f
    val tallest = (height * 0.96f - gap * (words.size - 1)) / words.size
    val lineHeight = min(fullWidth * 0.27f, tallest)
    // In short, wide bounds the letters may widen somewhat, but not without limit.
    val lineWidth = min(fullWidth, lineHeight / 0.27f * 1.6f)
    val top = (height - lineHeight * words.size - gap * (words.size - 1)) / 2f
    return { canvas ->
        words.forEachIndexed { i, word ->
            paint.color = if (i % 2 == 0) inks.main else inks.accent
            val middle = top + (lineHeight + gap) * i + lineHeight / 2f
            canvas.drawSpread(word, width / 2f, middle, lineWidth, lineHeight, cap, paint)
        }
    }
}

/** One word running up the screen. */
private fun verticalArt(
    word: String,
    width: Float,
    height: Float,
    stretch: Float,
    cap: Float,
    paint: Paint,
    inks: Inks,
): (Canvas) -> Unit {
    val textSize = min(width * 0.78f, height * 1.08f / word.letterCount())
    val length = paint.widthOf(word, textSize, stretch)
    val room = height * 0.96f
    val fitted = if (length > room) stretch * room / length else stretch
    return { canvas ->
        paint.textSize = textSize
        paint.textScaleX = fitted
        paint.color = inks.main
        val saved = canvas.save()
        canvas.rotate(-90f, width / 2f, height / 2f)
        canvas.drawText(word, width / 2f, height / 2f + cap * textSize / 2f, paint)
        canvas.restoreToCount(saved)
    }
}

private const val FLOW_SECONDS = 3.6f
private const val FLOW_ROW_DELAY = 0.35f
private const val FLOW_LIGHT = 150
private const val FLOW_HEAVY = 950
private const val FLOW_NARROW = 0.4f
private const val FLOW_WIDE = 1.4f

/** Rows whose width and weight breathe, each a little behind the one above. */
private fun flowArt(
    word: String,
    width: Float,
    height: Float,
    cap: Float,
    paint: Paint,
    inks: Inks,
    clock: FloatState,
): (Canvas) -> Unit {
    val columns = columnsFor(width, height)
    val columnWidth = width / columns
    // Size the text so that even the widest, heaviest frame stays inside its column.
    paint.typeface = PortraitFonts.weight(FLOW_HEAVY)
    val widest = paint.widthOf(word, 100f, FLOW_WIDE) / 100f
    val textSize = if (widest > 0f) min(columnWidth * 0.19f, columnWidth * 0.96f / widest) else columnWidth * 0.19f
    val rowHeight = textSize * 0.92f
    val rows = ceil(height / rowHeight).toInt() + 1
    val top = (height - rows * rowHeight) / 2f
    val colors = intArrayOf(inks.main, inks.accent, inks.deep)
    return { canvas ->
        val seconds = clock.floatValue
        paint.textSize = textSize
        for (row in 0 until rows) {
            val amount = swing(abs(seconds + row * FLOW_ROW_DELAY) / FLOW_SECONDS)
            // Weights are rounded to steps of 25 so that only a few font instances are made.
            val weight = ((FLOW_LIGHT + (FLOW_HEAVY - FLOW_LIGHT) * amount) / 25f).roundToInt() * 25
            paint.typeface = PortraitFonts.weight(weight)
            paint.textScaleX = FLOW_NARROW + (FLOW_WIDE - FLOW_NARROW) * amount
            paint.color = colors[row % colors.size]
            val baseline = top + rowHeight * (row + 0.5f) + cap * textSize / 2f
            for (column in 0 until columns) {
                canvas.drawText(word, columnWidth * (column + 0.5f), baseline, paint)
            }
        }
    }
}
