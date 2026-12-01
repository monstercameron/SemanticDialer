package dev.smartdialer.engine.speech.stt

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** Decoded sound held in memory. The decoding itself needs a device. */
class SampledRecordingTest {
    private val sound = SampledRecording(
        8_000,
        listOf(floatArrayOf(0f, 1f, 2f), floatArrayOf(3f), floatArrayOf(4f, 5f)),
    )

    private fun read(from: Long, count: Int) = FloatArray(count).also { sound.read(from, it, count) }

    @Test
    fun anyStretchCanBeReadAcrossThePiecesItCameIn() {
        assertEquals(6L, sound.frameCount)
        assertArrayEquals(floatArrayOf(0f, 1f, 2f, 3f, 4f, 5f), read(0, 6), 0f)
        assertArrayEquals(floatArrayOf(2f, 3f, 4f), read(2, 3), 0f)
        assertArrayEquals(floatArrayOf(3f), read(3, 1), 0f)
        assertArrayEquals(floatArrayOf(5f), read(5, 1), 0f)
        assertArrayEquals(floatArrayOf(), read(6, 0), 0f)
    }

    @Test
    fun nothingOutsideItIsRead() {
        assertThrows(IllegalArgumentException::class.java) { read(5, 2) }
        assertThrows(IllegalArgumentException::class.java) { read(-1, 1) }
    }
}
