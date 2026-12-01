package dev.smartdialer.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.RandomAccessFile

class VoicemailAudioTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `sound is read from any position, to its end`() {
        val file = folder.newFile().apply { writeBytes(byteArrayOf(1, 2, 3, 4, 5)) }
        RandomAccessFile(file, "r").use { opened ->
            val buffer = ByteArray(8)
            assertEquals(2, readSound(opened.channel, 3, buffer, 1, 4))
            assertArrayEquals(byteArrayOf(0, 4, 5, 0, 0, 0, 0, 0), buffer)
            assertEquals(-1, readSound(opened.channel, 5, buffer, 0, 4))
            assertEquals(0, readSound(opened.channel, 0, buffer, 0, 0))
        }
    }
}
