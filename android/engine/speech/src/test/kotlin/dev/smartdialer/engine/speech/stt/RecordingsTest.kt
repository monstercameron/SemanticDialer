package dev.smartdialer.engine.speech.stt

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

class RecordingsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun little(size: Int, fill: ByteBuffer.() -> Unit): ByteArray =
        ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN).apply(fill).array()

    private fun shorts(vararg values: Int) = little(values.size * 2) { values.forEach { putShort(it.toShort()) } }

    private fun wav(
        data: ByteArray,
        code: Int = 1,
        channels: Int = 1,
        rate: Int = 16_000,
        bits: Int = 16,
        declared: Long = data.size.toLong(),
        extensibleCode: Int? = null,
        extra: Boolean = false,
    ): File {
        val out = ByteArrayOutputStream()
        fun text(value: String) = out.write(value.toByteArray())
        fun int(value: Long) = out.write(little(4) { putInt(value.toInt()) })
        text("RIFF")
        int(0)
        text("WAVE")
        if (extra) {
            text("LIST")
            int(3)
            out.write(ByteArray(4))
        }
        text("fmt ")
        val formatSize = if (extensibleCode == null) 16 else 40
        int(formatSize.toLong())
        out.write(
            little(formatSize) {
                putShort(code.toShort())
                putShort(channels.toShort())
                putInt(rate)
                putInt(rate * channels * bits / 8)
                putShort((channels * bits / 8).toShort())
                putShort(bits.toShort())
                if (extensibleCode != null) {
                    putShort(22)
                    putShort(bits.toShort())
                    putInt(0)
                    putShort(extensibleCode.toShort())
                }
            },
        )
        text("data")
        int(declared)
        out.write(data)
        return folder.newFile().apply { writeBytes(out.toByteArray()) }
    }

    private fun samples(file: File): FloatArray = WavRecording(file).use {
        FloatArray(it.frameCount.toInt()).also { into -> it.read(0, into, into.size) }
    }

    @Test
    fun readsSixteenBitSound() {
        val file = wav(shorts(0, 16_384, -32_768), rate = 8_000, extra = true)

        WavRecording(file).use { assertEquals(8_000, it.sampleRate) }
        assertArrayEquals(floatArrayOf(0f, 0.5f, -1f), samples(file), 0f)
    }

    @Test
    fun mixesChannelsAndReadsFromAnywhere() {
        val file = wav(shorts(16_384, 0, -16_384, -16_384, 8_192, 8_192), channels = 2)

        assertArrayEquals(floatArrayOf(0.25f, -0.5f, 0.25f), samples(file), 0f)
        WavRecording(file).use {
            val into = FloatArray(1)
            it.read(1, into, 1)
            assertEquals(-0.5f, into[0])
            assertThrows(IllegalArgumentException::class.java) { it.read(3, into, 1) }
        }
    }

    @Test
    fun readsFloatAndExtensibleSound() {
        val floats = little(12) {
            putFloat(0.25f)
            putFloat(Float.NaN)
            putFloat(7f)
        }

        assertArrayEquals(floatArrayOf(0.25f, 0f, 1f), samples(wav(floats, code = 3, bits = 32)), 0f)
        val extensible = wav(shorts(16_384), code = 0xFFFE, extensibleCode = 1)
        assertArrayEquals(floatArrayOf(0.5f), samples(extensible), 0f)
    }

    @Test
    fun aRecordingThatWasNeverFinishedKeepsItsSound() {
        for (declared in listOf(0L, 0xFFFF_FFFFL, 1_000_000L)) {
            // The last half frame is dropped.
            val file = wav(shorts(1, 2, 3) + byteArrayOf(9), declared = declared)
            assertEquals(3, samples(file).size)
        }
        assertEquals(1, samples(wav(shorts(1, 2, 3), declared = 2)).size)
    }

    @Test
    fun refusesWhatItCannotRead() {
        val bad = listOf(
            folder.newFile().apply { writeText("not sound at all") },
            folder.newFile(),
            wav(shorts(1), bits = 8),
            wav(shorts(1), code = 6),
            wav(shorts(1), channels = 0),
            wav(shorts(1), rate = 100),
            File(folder.root, "missing.wav"),
        )

        for (file in bad) assertThrows(file.name, IOException::class.java) { WavRecording(file) }
    }

    @Test
    fun speechAudioReadsTheSameWhereverItStarts() {
        val data = shorts(*IntArray(4_800) { (it * 37) % 2_000 - 1_000 })
        SpeechAudio(WavRecording(wav(data, rate = 48_000))).use { audio ->
            assertEquals(1_600, audio.length)
            val all = audio.read(0, 1_600)
            assertArrayEquals(all.copyOfRange(700, 900), audio.read(700, 200), 0f)
            val past = audio.read(1_500, 200)
            assertArrayEquals(all.copyOfRange(1_500, 1_600), past.copyOfRange(0, 100), 0f)
            assertArrayEquals(FloatArray(100), past.copyOfRange(100, 200), 0f)
        }
    }
}
