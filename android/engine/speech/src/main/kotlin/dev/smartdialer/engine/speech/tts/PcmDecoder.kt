package dev.smartdialer.engine.speech.tts

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** How one sample is written in the bytes of a text-to-speech engine, little end first. */
internal enum class PcmEncoding(val bytes: Int) { Pcm8(1), Pcm16(2), Float32(4) }

/**
 * Turns a stream of interleaved PCM bytes into mono samples from -1 to 1. A piece may end in the
 * middle of a sample; the rest is kept for the next.
 */
internal class PcmDecoder(private val encoding: PcmEncoding, private val channels: Int) {
    private val frame = encoding.bytes * channels
    private var rest = ByteArray(0)

    init {
        require(channels > 0) { "Audio needs a channel." }
    }

    fun decode(bytes: ByteArray): FloatArray {
        val all = if (rest.isEmpty()) bytes else rest + bytes
        val frames = all.size / frame
        rest = all.copyOfRange(frames * frame, all.size)
        val buffer = ByteBuffer.wrap(all).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(frames) {
            var sum = 0f
            repeat(channels) { sum += sample(buffer) }
            (sum / channels).coerceIn(-1f, 1f)
        }
    }

    private fun sample(buffer: ByteBuffer): Float = when (encoding) {
        // Eight-bit audio has no sign: silence is 128.
        PcmEncoding.Pcm8 -> ((buffer.get().toInt() and 0xff) - 128) / 128f

        PcmEncoding.Pcm16 -> buffer.getShort() / 32768f

        PcmEncoding.Float32 -> buffer.getFloat().takeUnless { it.isNaN() } ?: 0f
    }
}
