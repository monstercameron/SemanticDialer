/*
 * The sound inside a recording's file: a 16-bit WAV with one channel for each side of the call, so
 * that the sides stay apart and in step. The sizes in its header are left as unknown, so a file cut
 * short by the app stopping is still readable.
 */
package dev.smartdialer.platform.audio.store

import dev.smartdialer.domain.recording.AudioSide
import dev.smartdialer.domain.recording.CallAudioChunk
import dev.smartdialer.platform.audio.speech.putSample
import dev.smartdialer.platform.audio.speech.sampleAt
import java.io.Closeable
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Duration

internal const val WAV_HEADER_BYTES = 44
private const val UNKNOWN_SIZE = -1

/** How far one side may run ahead of another before the other is filled with silence. */
private const val MAX_SKEW_SECONDS = 2

private fun wavHeader(channels: Int, sampleRate: Int): ByteArray =
    ByteBuffer.allocate(WAV_HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        .put("RIFF".toByteArray()).putInt(UNKNOWN_SIZE).put("WAVE".toByteArray())
        .put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(channels.toShort())
        .putInt(sampleRate).putInt(sampleRate * channels * 2).putShort((channels * 2).toShort()).putShort(16)
        .put("data".toByteArray()).putInt(UNKNOWN_SIZE)
        .array()

/** The samples of one side that have not been written yet. */
private class Waiting {
    private val pieces = ArrayDeque<ByteArray>()
    private var used = 0
    var samples = 0
        private set

    fun add(pcm: ByteArray) {
        if (pcm.size < 2) return
        pieces.addLast(pcm)
        samples += pcm.size / 2
    }

    /** The next sample, or silence when there is none. */
    fun take(): Int {
        val piece = pieces.firstOrNull() ?: return 0
        val sample = sampleAt(piece, used++)
        samples--
        if (used == piece.size / 2) {
            pieces.removeFirst()
            used = 0
        }
        return sample
    }
}

/** Joins the sides of a call into [out] as they arrive. [close] writes the rest and closes [out]. */
internal class SidesWriter(
    private val out: OutputStream,
    private val sides: List<AudioSide>,
    private val sampleRate: Int,
) : Closeable {
    private val waiting = sides.map { Waiting() }
    private val heard = BooleanArray(sides.size)
    private var frames = 0L
    private var closed = false

    init {
        require(sides.isNotEmpty() && sides.toSet().size == sides.size) { "Each side once." }
        out.write(wavHeader(sides.size, sampleRate))
    }

    val duration: Duration get() = Duration.ofNanos(frames * 1_000_000_000L / sampleRate)

    /** The sides of which nothing but exact silence has arrived. */
    val silentSides: Set<AudioSide> get() = sides.filterIndexed { index, _ -> !heard[index] }.toSet()

    fun add(chunk: CallAudioChunk) {
        val index = sides.indexOf(chunk.side)
        if (index < 0 || chunk.sampleRateHz != sampleRate || chunk.channels != 1) {
            throw IOException("Sound that does not belong in this recording.")
        }
        if (!heard[index]) heard[index] = chunk.pcm.any { it != 0.toByte() }
        waiting[index].add(chunk.pcm)
        val shortest = waiting.minOf { it.samples }
        val longest = waiting.maxOf { it.samples }
        write(maxOf(shortest, longest - MAX_SKEW_SECONDS * sampleRate))
    }

    private fun write(count: Int) {
        if (count <= 0) return
        val block = ByteArray(count * sides.size * 2)
        var position = 0
        repeat(count) {
            for (side in waiting) putSample(block, position++, side.take())
        }
        out.write(block)
        frames += count
    }

    override fun close() {
        if (closed) return
        closed = true
        out.use { write(waiting.maxOf { it.samples }) }
    }
}

/** Where the plain bytes of a stored recording can be read from any position. */
internal interface RandomBytes : Closeable {
    val length: Long

    /** Reads into [into] from [position], and returns how much, or -1 past the end. */
    fun read(position: Long, into: ByteArray, offset: Int, count: Int): Int
}

/**
 * A stored recording read side by side, from any place: what a transcriber or player needs. Channel
 * 0 is the first side it was recorded with (the caller, for calls).
 */
class RecordedSound internal constructor(private val bytes: RandomBytes) : Closeable {
    val sampleRate: Int
    val channels: Int
    val frameCount: Long

    init {
        val header = ByteArray(WAV_HEADER_BYTES)
        if (!readFully(0, header)) throw IOException("Not a recording.")
        val fields = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        if (String(header, 0, 4) != "RIFF" || String(header, 8, 4) != "WAVE") throw IOException("Not a recording.")
        channels = fields.getShort(22).toInt()
        sampleRate = fields.getInt(24)
        if (channels !in 1..2 || sampleRate <= 0) throw IOException("Not a recording.")
        frameCount = (bytes.length - WAV_HEADER_BYTES) / (channels * 2)
    }

    /** Puts [count] samples of [channel] from [firstFrame] on at the start of [into], from -1 to 1. */
    @Throws(IOException::class)
    fun read(channel: Int, firstFrame: Long, into: FloatArray, count: Int) {
        require(channel in 0 until channels) { "No such channel." }
        require(firstFrame >= 0 && count >= 0 && firstFrame + count <= frameCount && count <= into.size) {
            "Outside the recording."
        }
        val block = ByteArray(count * channels * 2)
        if (!readFully(WAV_HEADER_BYTES + firstFrame * channels * 2, block)) throw IOException("Cut short.")
        for (frame in 0 until count) into[frame] = sampleAt(block, frame * channels + channel) / 32_768f
    }

    /** The stored frames from [first] on, all sides interleaved, filling [into]. */
    internal fun frames(first: Long, into: ByteArray): Boolean =
        readFully(WAV_HEADER_BYTES + first * channels * 2, into)

    private fun readFully(position: Long, into: ByteArray): Boolean {
        var done = 0
        while (done < into.size) {
            val read = bytes.read(position + done, into, done, into.size - done)
            if (read < 0) return false
            done += read
        }
        return true
    }

    override fun close() = bytes.close()
}

private const val RIFF_SIZE_AT = 4
private const val DATA_SIZE_AT = 40

/**
 * A stored recording as one mono 16-bit WAV with both sides mixed, read from any place, which is
 * what a media player needs. Unlike the stored form, its header gives the real sizes.
 */
class PlayableSound internal constructor(private val sound: RecordedSound) : Closeable {
    private val header: ByteArray

    /** How many bytes the whole WAV has. */
    val size: Long = WAV_HEADER_BYTES + sound.frameCount * 2

    init {
        header = wavHeader(1, sound.sampleRate)
        ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(RIFF_SIZE_AT, (size - 8).toInt())
            .putInt(DATA_SIZE_AT, (size - WAV_HEADER_BYTES).toInt())
    }

    /** Reads into [into] from [position], and returns how much, or -1 past the end. */
    @Synchronized
    @Throws(IOException::class)
    fun read(position: Long, into: ByteArray, offset: Int, count: Int): Int {
        require(position >= 0 && offset >= 0 && count >= 0 && count <= into.size - offset)
        if (position >= size) return -1
        if (count == 0) return 0
        if (position < WAV_HEADER_BYTES) {
            val take = minOf(count, WAV_HEADER_BYTES - position.toInt())
            header.copyInto(into, offset, position.toInt(), position.toInt() + take)
            return take
        }
        val start = position - WAV_HEADER_BYTES
        val take = minOf(count.toLong(), size - position).toInt()
        val first = start / 2
        val frames = ((start + take + 1) / 2 - first).toInt()
        val stored = ByteArray(frames * sound.channels * 2)
        if (!sound.frames(first, stored)) throw IOException("Cut short.")
        val mixed = ByteArray(frames * 2)
        for (frame in 0 until frames) {
            var sum = 0
            repeat(sound.channels) { sum += sampleAt(stored, frame * sound.channels + it) }
            putSample(mixed, frame, sum.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()))
        }
        val skipped = (start % 2).toInt()
        mixed.copyInto(into, offset, skipped, skipped + take)
        return take
    }

    override fun close() = sound.close()
}
