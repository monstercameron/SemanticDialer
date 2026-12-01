// Where a framed picture lies on a screen. This is the one place that gives Framing its meaning,
// shared by the editor, the previews and the call screen.

package dev.smartdialer.feature.portraits

import dev.smartdialer.model.Framing
import dev.smartdialer.model.PortraitMedia
import dev.smartdialer.model.ScreenShape
import java.time.Duration
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/** What lies around a picture shown whole where it does not reach the edges, as 0xAARRGGBB. */
internal const val LETTERBOX_COLOR = 0xFF10141AL

/** The most a picture can be magnified beyond its size on the screen. */
internal const val MAX_ZOOM = 4f

/** Less room than this, in pixels, counts as none, so that rounding never makes a drag jump. */
private const val NO_SLACK = 0.5f

/** A screen's size in pixels, whose [ratio] (width divided by height) is what matters. */
internal val ScreenShape.pixels: Pair<Int, Int>
    get() = when (this) {
        ScreenShape.Phone -> 1272 to 2772
        ScreenShape.FoldClosed -> 1248 to 1972
        ScreenShape.FoldOpen -> 2448 to 1848
    }

internal val ScreenShape.ratio: Float get() = pixels.first.toFloat() / pixels.second

/** The shape closest to a [width] by [height] area; [ScreenShape.Phone] for an empty one. */
internal fun screenShapeFor(width: Int, height: Int): ScreenShape {
    if (width <= 0 || height <= 0) return ScreenShape.Phone
    val wanted = width.toFloat() / height
    return ScreenShape.entries.minBy { abs(ln(wanted / it.ratio)) }
}

/** Where the whole picture is drawn, relative to the view's top left corner. */
internal data class Placement(val left: Float, val top: Float, val width: Float, val height: Float)

/**
 * The picture covering the view, or with [showAll] just fitting inside it, magnified by the
 * framing's zoom. An offset of -1 puts the left or top edge of the picture on that of the view, 1
 * the right or bottom edge on that of the view. So where the picture is larger than the view, the
 * point of it at `(offset + 1) / 2` of its width stays on screen for every screen shape: framing
 * once keeps the chosen spot in all of them. Where it is smaller, the offset says where in the room
 * left over it lies. Pictures are never mirrored, also in right-to-left languages.
 */
internal fun placement(
    pictureWidth: Int,
    pictureHeight: Int,
    viewWidth: Float,
    viewHeight: Float,
    framing: Framing,
    showAll: Boolean = false,
): Placement {
    if (pictureWidth <= 0 || pictureHeight <= 0 || viewWidth <= 0f || viewHeight <= 0f) {
        return Placement(0f, 0f, max(0f, viewWidth), max(0f, viewHeight))
    }
    val across = viewWidth / pictureWidth
    val down = viewHeight / pictureHeight
    val scale = (if (showAll) min(across, down) else max(across, down)) * framing.zoom
    val width = pictureWidth * scale
    val height = pictureHeight * scale
    return Placement(
        left = (viewWidth - width) * (framing.offsetX + 1f) / 2f,
        top = (viewHeight - height) * (framing.offsetY + 1f) / 2f,
        width = width,
        height = height,
    )
}

/** A framing with every value brought into range; anything not a number becomes the default. */
internal fun framingOf(zoom: Float, offsetX: Float, offsetY: Float): Framing {
    fun within(value: Float, from: Float, to: Float, otherwise: Float) =
        if (value.isNaN()) otherwise else value.coerceIn(from, to)
    return Framing(within(zoom, 1f, MAX_ZOOM, 1f), within(offsetX, -1f, 1f, 0f), within(offsetY, -1f, 1f, 0f))
}

/**
 * The framing after a finger moves the picture by [dx] and [dy] pixels over the view and a pinch
 * scales it by [zoomBy]. The picture follows the finger; a direction without room does not change.
 */
internal fun Framing.moved(
    dx: Float,
    dy: Float,
    zoomBy: Float,
    pictureWidth: Int,
    pictureHeight: Int,
    viewWidth: Float,
    viewHeight: Float,
    showAll: Boolean = false,
): Framing {
    val zoomed = framingOf(zoom * zoomBy, offsetX, offsetY)
    val placed = placement(pictureWidth, pictureHeight, viewWidth, viewHeight, zoomed, showAll)

    // The slack is negative where the picture is smaller than the view, which turns the sign round.
    fun offset(old: Float, finger: Float, slack: Float) = if (abs(slack) > NO_SLACK) old - 2f * finger / slack else old

    return framingOf(
        zoomed.zoom,
        offset(zoomed.offsetX, dx, placed.width - viewWidth),
        offset(zoomed.offsetY, dy, placed.height - viewHeight),
    )
}

/** The framing used on [shape]. */
internal fun PortraitMedia.framingFor(shape: ScreenShape): Framing = framing[shape] ?: Framing()

/** This picture framed once for every screen shape. The default framing needs no entries. */
internal fun PortraitMedia.framedForAll(framing: Framing): PortraitMedia = copy(
    framing = if (framing == Framing()) emptyMap() else ScreenShape.entries.associateWith { framing },
)

/** How much larger than the view a picture must be decoded to stay sharp: 1, 2 or 4. */
internal fun detailFor(zoom: Float): Int = when (ceil(zoom).toInt()) {
    1 -> 1
    2 -> 2
    else -> 4
}

/** The latest moment a video of this [length] can start: half a second must be left to loop. */
internal fun latestStart(length: Duration): Duration = length.minusMillis(500).coerceAtLeast(Duration.ZERO)

/** A start moment within the video. */
internal fun startWithin(start: Duration, length: Duration): Duration =
    start.coerceIn(Duration.ZERO, latestStart(length))
