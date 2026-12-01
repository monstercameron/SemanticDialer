// From a sound's samples to a vibration melody that follows it, as plain functions.

package dev.smartdialer.feature.sound.pattern

import dev.smartdialer.model.VibrationPattern
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

private const val MICROS_PER_MILLI = 1_000L
private const val MICROS_PER_SECOND = 1_000_000L

/** The loudness under which a whole window counts as silent: 60 dB under full scale. */
private const val SILENCE = 0.001

// Shares of the loudest step from which a step vibrates softly, at medium strength and strongly.
private const val SOFT_FROM = 0.25
private const val MEDIUM_FROM = 0.45
private const val STRONG_FROM = 0.7

/**
 * Adds up how loud a sound is in each of [steps] spans of [stepMillis]. Give it samples from -1 to
 * 1 with their time after the start of the first span; those outside the spans are ignored.
 */
internal class LoudnessMeter(stepMillis: Int, private val steps: Int) {
    private val stepMicros = stepMillis * MICROS_PER_MILLI
    private val energy = DoubleArray(steps)
    private val count = LongArray(steps)

    /** The length of all the spans together. */
    val windowMicros: Long = stepMicros * steps

    fun add(micros: Long, sample: Float) {
        // A decoder of a damaged file may give values that are not numbers.
        if (micros < 0 || micros >= windowMicros || !sample.isFinite()) return
        val step = (micros / stepMicros).toInt()
        energy[step] += sample.toDouble() * sample
        count[step]++
    }

    /**
     * The root mean square of each span, 0 for a span the sound did not reach. Null when no sample
     * fell inside any.
     */
    fun loudness(): List<Double>? {
        if (count.all { it == 0L }) return null
        return List(steps) { if (count[it] == 0L) 0.0 else sqrt(energy[it] / count[it]) }
    }
}

/** How the numbers of decoded audio are written. [bytes] is the size of one sample. */
internal enum class PcmFormat(val bytes: Int) { Unsigned8(1), Signed16(2), Signed24(3), Signed32(4), Float32(4) }

private const val EIGHT_BIT_MIDDLE = 128
private const val SCALE_8 = 128f
private const val SCALE_16 = 32_768f
private const val SCALE_24 = 8_388_608f
private const val SCALE_32 = 2_147_483_648f

private fun ByteBuffer.sample(format: PcmFormat): Float = when (format) {
    PcmFormat.Unsigned8 -> ((get().toInt() and 0xFF) - EIGHT_BIT_MIDDLE) / SCALE_8

    PcmFormat.Signed16 -> short / SCALE_16

    PcmFormat.Signed24 -> {
        val low = get().toInt() and 0xFF
        val middle = get().toInt() and 0xFF
        // The top byte keeps its sign.
        val high = get().toInt()
        ((high shl 16) or (middle shl 8) or low) / SCALE_24
    }

    PcmFormat.Signed32 -> int / SCALE_32

    PcmFormat.Float32 -> float
}

/**
 * Adds the little-endian samples between [pcm]'s position and limit, which hold [channels]
 * interleaved channels of [sampleRate] frames a second, the first frame [startMicros] after the
 * start of the first span. [pcm] itself is not moved.
 */
internal fun LoudnessMeter.addPcm(
    pcm: ByteBuffer,
    format: PcmFormat,
    channels: Int,
    sampleRate: Int,
    startMicros: Long,
) {
    require(channels > 0 && sampleRate > 0) { "Not a sound." }
    val data = pcm.slice().order(ByteOrder.LITTLE_ENDIAN)
    var index = 0L
    while (data.remaining() >= format.bytes) {
        val frame = index / channels
        add(startMicros + frame * MICROS_PER_SECOND / sampleRate, data.sample(format))
        index++
    }
}

/**
 * A melody's strengths for these loudness values: each step by its share of the loudest, so that a
 * quiet sound is followed as closely as a loud one. All still when the sound is silent throughout.
 */
internal fun stepsFollowing(loudness: List<Double>): List<Int> {
    val top = loudness.maxOrNull() ?: 0.0
    if (top < SILENCE) return List(loudness.size) { 0 }
    return loudness.map { value ->
        val share = value / top
        when {
            share < SOFT_FROM -> 0
            share < MEDIUM_FROM -> 1
            share < STRONG_FROM -> 2
            else -> VibrationPattern.MAX_STRENGTH
        }
    }
}
