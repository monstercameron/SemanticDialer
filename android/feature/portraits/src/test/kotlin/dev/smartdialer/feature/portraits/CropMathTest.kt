package dev.smartdialer.feature.portraits

import dev.smartdialer.model.FileRef
import dev.smartdialer.model.Framing
import dev.smartdialer.model.PortraitMedia
import dev.smartdialer.model.ScreenShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration

private const val CLOSE = 0.001f

class CropMathTest {
    @Test
    fun `a wide picture covers a tall view and is centred`() {
        val at = placement(400, 200, 100f, 200f, Framing())

        assertEquals(400f, at.width, CLOSE)
        assertEquals(200f, at.height, CLOSE)
        assertEquals(-150f, at.left, CLOSE)
        assertEquals(0f, at.top, CLOSE)
    }

    @Test
    fun `offsets show the edges of the picture`() {
        val left = placement(400, 200, 100f, 200f, Framing(offsetX = -1f))
        val right = placement(400, 200, 100f, 200f, Framing(offsetX = 1f))

        assertEquals(0f, left.left, CLOSE)
        assertEquals(100f, right.left + right.width, CLOSE)
    }

    @Test
    fun `zoom magnifies about the framed point`() {
        val at = placement(100, 100, 100f, 100f, Framing(zoom = 2f))

        assertEquals(Placement(-50f, -50f, 200f, 200f), at)
    }

    @Test
    fun `the picture always covers the view`() {
        val framings = listOf(Framing(), Framing(2.5f, -1f, 1f), Framing(MAX_ZOOM, 0.3f, -0.7f))
        val pictures = listOf(4000 to 3000, 300 to 4000, 1 to 1)
        for (framing in framings) {
            for ((width, height) in pictures) {
                for (shape in ScreenShape.entries) {
                    val (viewWidth, viewHeight) = shape.pixels
                    val at = placement(width, height, viewWidth.toFloat(), viewHeight.toFloat(), framing)
                    assertTrue(at.left <= CLOSE && at.top <= CLOSE)
                    assertTrue(at.left + at.width >= viewWidth - 0.5f)
                    assertTrue(at.top + at.height >= viewHeight - 0.5f)
                }
            }
        }
    }

    @Test
    fun `framing once keeps the chosen spot on every screen`() {
        for (offset in listOf(-1f, -0.6f, 0f, 0.4f, 1f)) {
            val spot = (offset + 1f) / 2f
            for (shape in ScreenShape.entries) {
                val (viewWidth, viewHeight) = shape.pixels
                val framing = Framing(1.5f, offset, offset)
                val at = placement(4000, 3000, viewWidth.toFloat(), viewHeight.toFloat(), framing)
                val x = at.left + at.width * spot
                val y = at.top + at.height * spot
                assertTrue("$shape $offset x=$x", x >= -0.5f && x <= viewWidth + 0.5f)
                assertTrue("$shape $offset y=$y", y >= -0.5f && y <= viewHeight + 0.5f)
            }
        }
    }

    @Test
    fun `a picture shown whole fits inside every screen and is centred`() {
        val pictures = listOf(4000 to 3000, 300 to 4000, 1 to 1)
        for ((width, height) in pictures) {
            for (shape in ScreenShape.entries) {
                val (viewWidth, viewHeight) = shape.pixels
                val at = placement(width, height, viewWidth.toFloat(), viewHeight.toFloat(), Framing(), showAll = true)
                assertTrue(at.left >= -0.5f && at.top >= -0.5f)
                assertTrue(at.width <= viewWidth + 0.5f && at.height <= viewHeight + 0.5f)
                // It fills one direction, keeps its shape and has equal room on both sides.
                assertTrue(at.width >= viewWidth - 0.5f || at.height >= viewHeight - 0.5f)
                assertEquals(width.toFloat() / height, at.width / at.height, CLOSE)
                assertEquals(at.left, viewWidth - at.left - at.width, 0.5f)
                assertEquals(at.top, viewHeight - at.top - at.height, 0.5f)
            }
        }
    }

    @Test
    fun `a picture shown whole can be moved within the room left over and zoomed past it`() {
        val top = placement(400, 200, 100f, 200f, Framing(offsetY = -1f), showAll = true)
        val bottom = placement(400, 200, 100f, 200f, Framing(offsetY = 1f), showAll = true)
        assertEquals(Placement(0f, 0f, 100f, 50f), top)
        assertEquals(Placement(0f, 150f, 100f, 50f), bottom)

        val zoomed = placement(400, 200, 100f, 200f, Framing(zoom = 2f), showAll = true)
        assertEquals(Placement(-50f, 50f, 200f, 100f), zoomed)
    }

    @Test
    fun `a picture shown whole follows the finger too`() {
        val before = placement(400, 200, 100f, 200f, Framing(), showAll = true)
        val moved = Framing().moved(0f, 30f, 1f, 400, 200, 100f, 200f, showAll = true)
        val after = placement(400, 200, 100f, 200f, moved, showAll = true)

        assertEquals(before.top + 30f, after.top, CLOSE)
        assertEquals(0.4f, moved.offsetY, CLOSE)
        // Across there is no room at this size, so nothing changes.
        assertEquals(0f, moved.offsetX, CLOSE)
    }

    @Test
    fun `an empty view or picture places nothing odd`() {
        assertEquals(Placement(0f, 0f, 0f, 0f), placement(100, 100, 0f, 0f, Framing()))
        assertEquals(Placement(0f, 0f, 50f, 60f), placement(0, 0, 50f, 60f, Framing()))
    }

    @Test
    fun `the picture follows the finger`() {
        val before = placement(400, 200, 100f, 200f, Framing())
        val moved = Framing().moved(30f, 0f, 1f, 400, 200, 100f, 200f)
        val after = placement(400, 200, 100f, 200f, moved)

        assertEquals(before.left + 30f, after.left, CLOSE)
        assertEquals(-0.2f, moved.offsetX, CLOSE)
    }

    @Test
    fun `a direction without room does not change`() {
        val start = Framing(offsetY = 0.5f)
        val moved = start.moved(0f, 80f, 1f, 400, 200, 100f, 200f)

        assertEquals(0.5f, moved.offsetY, CLOSE)
    }

    @Test
    fun `dragging stops at the edges and zoom within its limits`() {
        val far = Framing().moved(10_000f, -10_000f, 100f, 400, 200, 100f, 200f)

        assertEquals(Framing(MAX_ZOOM, -1f, 1f), far)
        assertEquals(1f, Framing(2f).moved(0f, 0f, 0.1f, 400, 200, 100f, 200f).zoom, CLOSE)
    }

    @Test
    fun `values outside the range are brought in`() {
        assertEquals(Framing(1f, -1f, 1f), framingOf(0f, -7f, 7f))
        assertEquals(Framing(), framingOf(Float.NaN, Float.NaN, Float.NaN))
    }

    @Test
    fun `each target screen is recognised, also by a window a little smaller`() {
        assertEquals(ScreenShape.Phone, screenShapeFor(1272, 2772))
        assertEquals(ScreenShape.FoldClosed, screenShapeFor(1248, 1972))
        assertEquals(ScreenShape.FoldOpen, screenShapeFor(2448, 1848))
        assertEquals(ScreenShape.FoldOpen, screenShapeFor(2772, 1272))
        assertEquals(ScreenShape.Phone, screenShapeFor(1080, 2300))
        assertEquals(ScreenShape.Phone, screenShapeFor(0, 0))
    }

    @Test
    fun `one framing is stored for every screen and the default for none`() {
        val media = PortraitMedia(FileRef("portrait/a"))
        val framing = Framing(2f, 0.5f, -0.5f)
        val framed = media.framedForAll(framing)

        ScreenShape.entries.forEach { assertEquals(framing, framed.framingFor(it)) }
        assertTrue(framed.framedForAll(Framing()).framing.isEmpty())
        assertEquals(Framing(), media.framingFor(ScreenShape.Phone))
    }

    @Test
    fun `zoomed pictures are decoded in more detail`() {
        assertEquals(1, detailFor(1f))
        assertEquals(2, detailFor(1.1f))
        assertEquals(2, detailFor(2f))
        assertEquals(4, detailFor(2.5f))
        assertEquals(4, detailFor(MAX_ZOOM))
    }

    @Test
    fun `a video starts early enough to loop`() {
        val length = Duration.ofSeconds(10)

        assertEquals(Duration.ofMillis(9_500), startWithin(Duration.ofSeconds(30), length))
        assertEquals(Duration.ZERO, startWithin(Duration.ofSeconds(-2), length))
        assertEquals(Duration.ofSeconds(4), startWithin(Duration.ofSeconds(4), length))
        assertEquals(Duration.ZERO, latestStart(Duration.ofMillis(200)))
    }
}
