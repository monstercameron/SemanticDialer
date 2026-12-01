/* Reading recorded sound from storage. */
package dev.smartdialer.engine.speech.stt

import dev.smartdialer.model.FileRef
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** One recorded sound, read as mono samples from -1 to 1. Reading may start anywhere. */
interface RecordingAudio : Closeable {
    val sampleRate: Int
    val frameCount: Long

    /** Puts [count] samples from [firstFrame] on, all within [frameCount], at the start of [into]. */
    @Throws(IOException::class)
    fun read(firstFrame: Long, into: FloatArray, count: Int)
}

/** Opens the recording a [FileRef] names. Throws [IOException] when it cannot be read. */
fun interface RecordingOpener {
    @Throws(IOException::class)
    fun open(file: FileRef): RecordingAudio
}

/** Opens WAV files, found by [resolve]. */
fun wavRecordings(resolve: (FileRef) -> File): RecordingOpener = RecordingOpener { WavRecording(resolve(it)) }

private const val PCM = 1
private const val FLOAT = 3
private const val EXTENSIBLE = 0xFFFE
private const val MAX_CHANNELS = 8

/** Chunk sizes of a recorder that never got to write them. */
private const val UNKNOWN_SIZE = 0xFFFF_FFFFL

/**
 * A WAV file of 16-bit or float samples. Several channels are mixed into one. A data size that was
 * never filled in, because the recording process died, means all the sound that is there.
 */
class WavRecording(file: File) : RecordingAudio {
    private val input = RandomAccessFile(file, "r")
    private val format: Format

    init {
        var parsed: Format? = null
        try {
            parsed = parse()
        } finally {
            if (parsed == null) input.close()
        }
        format = checkNotNull(parsed)
    }

    override val sampleRate: Int get() = format.sampleRate
    override val frameCount: Long get() = format.frames

    override fun read(firstFrame: Long, into: FloatArray, count: Int) {
        require(firstFrame >= 0 && count >= 0 && firstFrame + count <= frameCount && count <= into.size) {
            "Outside the recording."
        }
        val bytes = ByteArray(count * format.frameBytes)
        input.seek(format.dataStart + firstFrame * format.frameBytes)
        input.readFully(bytes)
        val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        for (frame in 0 until count) {
            var sum = 0f
            repeat(format.channels) {
                sum += if (format.isFloat) data.float.finite() else data.short / 32_768f
            }
            into[frame] = sum / format.channels
        }
    }

    override fun close() = input.close()

    private fun Float.finite(): Float = if (isFinite()) coerceIn(-1f, 1f) else 0f

    private fun parse(): Format {
        val length = input.length()
        if (length < 12 || tag() != "RIFF") throw IOException("Not a WAV file.")
        input.skipBytes(4)
        if (tag() != "WAVE") throw IOException("Not a WAV file.")
        var found: Triple<Int, Int, Boolean>? = null
        var position = 12L
        while (position + 8 <= length) {
            input.seek(position)
            val name = tag()
            val size = unsigned(4)
            val body = position + 8
            if (name == "fmt ") {
                if (size < 16 || body + size > length) throw IOException("A damaged WAV header.")
                var code = unsigned(2).toInt()
                val channels = unsigned(2).toInt()
                val rate = unsigned(4).toInt()
                input.skipBytes(6)
                val bits = unsigned(2).toInt()
                if (code == EXTENSIBLE && size >= 26) {
                    input.skipBytes(8)
                    code = unsigned(2).toInt()
                }
                val isFloat = code == FLOAT && bits == 32
                if (!(isFloat || (code == PCM && bits == 16))) throw IOException("Not 16-bit or float sound.")
                if (channels !in 1..MAX_CHANNELS || rate !in SOURCE_RATES) throw IOException("Unusable sound.")
                found = Triple(channels, rate, isFloat)
            } else if (name == "data") {
                val (channels, rate, isFloat) = found ?: throw IOException("Sound before its format.")
                val there = length - body
                val used = if (size == 0L || size == UNKNOWN_SIZE) there else minOf(size, there)
                val frameBytes = channels * if (isFloat) 4 else 2
                return Format(rate, channels, isFloat, frameBytes, body, used / frameBytes)
            }
            // Chunks of odd length are followed by a spare byte.
            position = body + size + (size and 1)
        }
        throw IOException("The WAV file holds no sound.")
    }

    private fun tag(): String = ByteArray(4).also(input::readFully).decodeToString()

    private fun unsigned(bytes: Int): Long {
        var value = 0L
        repeat(bytes) { value = value or (input.readUnsignedByte().toLong() shl (8 * it)) }
        return value
    }

    private class Format(
        val sampleRate: Int,
        val channels: Int,
        val isFloat: Boolean,
        val frameBytes: Int,
        val dataStart: Long,
        val frames: Long,
    )
}

/** A recording heard at 16 kHz. Any stretch can be read on its own, and always comes out the same. */
internal class SpeechAudio(private val recording: RecordingAudio) : Closeable {
    private val kernel = SincKernel(recording.sampleRate)

    /** In 16 kHz samples. */
    val length: Long = kernel.outputLength(recording.frameCount)

    /** [count] samples from [from] on; past the end there is silence. */
    @Throws(IOException::class)
    fun read(from: Long, count: Int): FloatArray {
        val first = (kernel.inputIndex(from) - kernel.reach).coerceIn(0, recording.frameCount)
        val end = (kernel.inputIndex(from + count) + kernel.reach + 1).coerceIn(first, recording.frameCount)
        val input = FloatArray((end - first).toInt())
        recording.read(first, input, input.size)
        val output = kernel.render(input, first, from, count)
        val inside = (length - from).coerceIn(0, count.toLong()).toInt()
        output.fill(0f, inside, count)
        return output
    }

    override fun close() = recording.close()
}
