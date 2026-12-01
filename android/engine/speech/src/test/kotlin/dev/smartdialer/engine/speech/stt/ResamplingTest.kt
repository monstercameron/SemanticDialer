package dev.smartdialer.engine.speech.stt

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

class ResamplingTest {
    private fun tone(rate: Int, hertz: Double, samples: Int) =
        FloatArray(samples) { (0.5 * sin(2 * PI * hertz * it / rate)).toFloat() }

    private fun whole(rate: Int, input: FloatArray): FloatArray {
        val resampler = StreamingResampler(rate)
        return resampler.accept(input) + resampler.finish()
    }

    /** The loudness away from the edges, where the filter sees silence. */
    private fun level(samples: FloatArray): Double {
        val middle = samples.copyOfRange(200, samples.size - 200)
        return sqrt(middle.sumOf { it.toDouble() * it } / middle.size)
    }

    @Test
    fun theSameRatePassesSoundThrough() {
        val input = tone(SPEECH_RATE, 440.0, 1000)
        assertArrayEquals(input, whole(SPEECH_RATE, input), 0f)
    }

    @Test
    fun outputLastsAsLongAsInput() {
        for (rate in listOf(8_000, 11_025, 22_050, 24_000, 32_000, 44_100, 48_000)) {
            assertEquals("$rate", SPEECH_RATE, whole(rate, FloatArray(rate)).size)
        }
        assertEquals(1, whole(48_000, FloatArray(1)).size)
        assertEquals(0, whole(48_000, FloatArray(0)).size)
    }

    @Test
    fun aVoiceToneKeepsItsShape() {
        for (rate in listOf(8_000, 24_000, 44_100, 48_000)) {
            val output = whole(rate, tone(rate, 1_000.0, rate / 2))
            val expected = tone(SPEECH_RATE, 1_000.0, output.size)
            for (i in 200 until output.size - 200) {
                assertEquals("$rate at $i", expected[i], output[i], 0.005f)
            }
        }
    }

    @Test
    fun aSteadyLevelStaysSteady() {
        val output = whole(44_100, FloatArray(4_410) { 0.25f })
        for (i in 100 until output.size - 100) assertEquals(0.25f, output[i], 1e-4f)
    }

    @Test
    fun soundTooHighForTheOutputIsRemovedNotFoldedDown() {
        // 12 kHz would come back as 4 kHz without the filter.
        val output = whole(48_000, tone(48_000, 12_000.0, 48_000))
        assertTrue(level(output) < 0.002)
    }

    @Test
    fun howTheInputIsCutMakesNoDifference() {
        val random = Random(7)
        for (rate in listOf(8_000, 16_000, 44_100, 48_000)) {
            val input = FloatArray(5_000) { random.nextFloat() - 0.5f }
            val expected = whole(rate, input)
            val resampler = StreamingResampler(rate)
            var output = FloatArray(0)
            var from = 0
            while (from < input.size) {
                val to = minOf(input.size, from + random.nextInt(0, 90))
                output += resampler.accept(input.copyOfRange(from, to))
                from = to
            }
            output += resampler.finish()
            assertArrayEquals("$rate", expected, output, 0f)
        }
    }

    @Test
    fun anyStretchCanBeMadeOnItsOwn() {
        val input = tone(44_100, 700.0, 44_100)
        val all = whole(44_100, input)
        val kernel = SincKernel(44_100)
        val from = 5_000L
        val first = (kernel.inputIndex(from) - kernel.reach).toInt()
        val part = input.copyOfRange(first, first + 4_000)
        val stretch = kernel.render(part, first.toLong(), from, 1_000)
        for (i in stretch.indices) assertTrue(abs(stretch[i] - all[5_000 + i]) == 0f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun absurdRatesAreRefused() {
        SincKernel(1_000_003)
    }
}
