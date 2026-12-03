package dev.smartdialer.recording

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AudioStitcherTest {
    private fun makePcm16Wav(sampleRate: Int, channels: Int, frames: Int, value: Short): ByteArray {
        val samples = ShortArray(frames * channels) { value }
        val dataBytes = samples.size * 2
        val out = ByteArrayOutputStream(44 + dataBytes)
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(36 + dataBytes)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16)
        header.putShort(1)
        header.putShort(channels.toShort())
        header.putInt(sampleRate)
        header.putInt(sampleRate * channels * 2)
        header.putShort((channels * 2).toShort())
        header.putShort(16)
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(dataBytes)
        out.write(header.array())
        val pcm = ByteArray(dataBytes)
        ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(samples)
        out.write(pcm)
        return out.toByteArray()
    }

    @Test
    fun stitchesMonoScreeningWithStereoCallRecordingIntoOneContinuousStereoWav() {
        // 1.0s mono screening at 16kHz + 1.0s stereo call recording at 16kHz + 0.4s gap = 2.4s stereo.
        val screening = makePcm16Wav(sampleRate = 16_000, channels = 1, frames = 16_000, value = 1000)
        val postAnswer = makePcm16Wav(sampleRate = 16_000, channels = 2, frames = 16_000, value = 2000)

        val result = stitchWavBytes(screening, postAnswer)
        assertNotNull(result)
        assertEquals(2_400L, result!!.duration.toMillis())

        val parsed = parsePcm16Wav(result.wavBytes)
        assertNotNull(parsed)
        assertEquals(16_000, parsed!!.sampleRate)
        assertEquals(2, parsed.channels)
        // First frame: mono screening sample on ch 0 (Caller), silence on ch 1 (Me).
        assertEquals(1000.toShort(), parsed.pcm16[0])
        assertEquals(0.toShort(), parsed.pcm16[1])
        // Gap frame at 1.1s (frame 17_600): silence on both channels.
        assertEquals(0.toShort(), parsed.pcm16[17_600 * 2])
        assertEquals(0.toShort(), parsed.pcm16[17_600 * 2 + 1])
        // Post-answer frame at 1.5s (frame 24_000): stereo call audio on both channels.
        assertEquals(2000.toShort(), parsed.pcm16[24_000 * 2])
        assertEquals(2000.toShort(), parsed.pcm16[24_000 * 2 + 1])
    }
}
