package dev.smartdialer.feature.portraits

import dev.smartdialer.designsystem.hueAndChroma
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

private const val RED = 0xFFC62828.toInt()
private const val GREEN = 0xFF2E7D32.toInt()
private const val BLUE = 0xFF1565C0.toInt()
private const val GREY = 0xFF808080.toInt()
private const val DARK = 0xFF050505.toInt()
private const val CLEAR_RED = 0x20C62828

/** The color a picture gives the call screens. */
class PictureColorTest {
    private fun pixels(vararg parts: Pair<Int, Int>): IntArray =
        parts.flatMap { (color, count) -> List(count) { color } }.toIntArray()

    private fun assertHueOf(expected: Int, found: Long) {
        val wanted = hueAndChroma(expected.toLong() and 0xFFFFFFFF).hue
        val got = hueAndChroma(found).hue
        val apart = abs(atan2(sin(wanted - got), cos(wanted - got)))
        assertTrue("${found.toString(16)} is $apart from ${expected.toUInt().toString(16)}", apart < 0.2)
    }

    @Test
    fun `a picture of one color gives that color`() {
        assertEquals(RED.toLong() and 0xFFFFFFFF, callColorOf(pixels(RED to 100)))
    }

    @Test
    fun `the common strong hue wins over greys and a smaller one`() {
        val found = callColorOf(pixels(GREY to 600, DARK to 200, GREEN to 150, RED to 50))

        assertHueOf(GREEN, found)
        assertEquals(0xFF, (found shr 24).toInt())
    }

    @Test
    fun `shades of one hue count together`() {
        val shades = pixels(0xFF1565C0.toInt() to 30, 0xFF1E73D2.toInt() to 30, RED to 45)

        assertHueOf(BLUE, callColorOf(shades))
    }

    @Test
    fun `a picture without color gives the fallback`() {
        assertEquals(NO_COLOR_FALLBACK, callColorOf(pixels(GREY to 100, DARK to 100, -1 to 100)))
        assertEquals(NO_COLOR_FALLBACK, callColorOf(IntArray(0)))
    }

    @Test
    fun `a speck of color and see-through pixels say nothing`() {
        assertEquals(NO_COLOR_FALLBACK, callColorOf(pixels(GREY to 1000, RED to 5)))
        assertHueOf(BLUE, callColorOf(pixels(CLEAR_RED to 900, BLUE to 100)))
    }
}
