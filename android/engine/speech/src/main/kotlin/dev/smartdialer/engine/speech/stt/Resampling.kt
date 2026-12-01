/*
 * Brings sound of any usual sample rate to the 16 kHz that both transcription models and the voice
 * activity detector take. Plain arithmetic, no Android.
 */
package dev.smartdialer.engine.speech.stt

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** The sample rate the speech models take. */
internal const val SPEECH_RATE = 16_000

/** The sample rates accepted, well beyond what phones record. */
internal val SOURCE_RATES = 4_000..192_000

/** How many zero crossings of the filter lie on each side of a sample. More is sharper and slower. */
private const val ZERO_CROSSINGS = 16

/** The filter starts to fall a little below the highest frequency the lower rate can hold. */
private const val ROLL_OFF = 0.94

/**
 * A windowed-sinc low-pass filter from [sourceRate] to [targetRate]. Output sample `n` lies at input
 * position `n * sourceRate / targetRate`, so any stretch of the output can be made on its own and
 * comes out the same as when all of it is made in order.
 */
internal class SincKernel(val sourceRate: Int, val targetRate: Int = SPEECH_RATE) {
    init {
        require(sourceRate in SOURCE_RATES && targetRate in SOURCE_RATES) { "Unusable sample rate: $sourceRate" }
    }

    private val divisor = gcd(sourceRate, targetRate)

    /** `up` output samples take the time of `down` input samples. */
    private val up = targetRate / divisor
    private val down = sourceRate / divisor
    private val same = up == down
    private val cutoff = ROLL_OFF * min(1.0, up.toDouble() / down)

    /** How many input samples on each side of an output sample take part in it. */
    val reach: Int = if (same) 0 else ceil(ZERO_CROSSINGS / cutoff).toInt()

    /** The weights for each of the `up` places an output sample can have between two input samples. */
    private val weights: Array<FloatArray> = if (same) emptyArray() else Array(up, ::weightsAt)

    /** How many output samples [inputLength] input samples make. */
    fun outputLength(inputLength: Long): Long = ceilDivide(inputLength * up, down.toLong())

    /** The input sample at or just before output sample [index]. */
    fun inputIndex(index: Long): Long = index * down / up

    /** How many output samples can be made, from the first on, when only [inputLength] samples are known. */
    fun readyLength(inputLength: Long): Long = if (inputLength <= reach) 0 else outputLength(inputLength - reach)

    /**
     * Output samples [from] until `from + count`. [input] holds the input from sample [inputStart]
     * on; anything outside it counts as silence.
     */
    fun render(input: FloatArray, inputStart: Long, from: Long, count: Int): FloatArray {
        val output = FloatArray(count)
        for (n in 0 until count) {
            val position = (from + n) * down
            val before = position / up
            if (same) {
                val at = before - inputStart
                if (at >= 0 && at < input.size) output[n] = input[at.toInt()]
                continue
            }
            val phase = weights[(position % up).toInt()]
            val first = before - reach + 1 - inputStart
            var sum = 0f
            val low = maxOf(0L, -first).toInt()
            val high = minOf(phase.size.toLong(), input.size - first).toInt()
            for (k in low until high) sum += phase[k] * input[(first + k).toInt()]
            output[n] = sum
        }
        return output
    }

    private fun weightsAt(phase: Int): FloatArray {
        val fraction = phase.toDouble() / up
        val raw = DoubleArray(2 * reach) { k ->
            val distance = (k - reach + 1) - fraction
            val x = distance / reach
            // A Blackman window.
            val window = if (x <= -1 || x >= 1) 0.0 else 0.42 + 0.5 * cos(PI * x) + 0.08 * cos(2 * PI * x)
            val angle = PI * cutoff * distance
            val sinc = if (angle == 0.0) 1.0 else sin(angle) / angle
            cutoff * sinc * window
        }
        // A steady level comes out as it went in.
        val total = raw.sum()
        return FloatArray(raw.size) { (raw[it] / total).toFloat() }
    }

    private companion object {
        tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)

        fun ceilDivide(a: Long, b: Long): Long = (a + b - 1) / b
    }
}

/** Resamples sound that arrives in pieces. What comes out does not depend on how it was cut. */
internal class StreamingResampler(val sourceRate: Int, targetRate: Int = SPEECH_RATE) {
    private val kernel = SincKernel(sourceRate, targetRate)

    /** The input still needed, from sample [heldFrom] on. */
    private var held = FloatArray(0)
    private var heldFrom = 0L
    private var received = 0L
    private var produced = 0L

    /** The output that [samples] complete. A little is kept back until more input is known. */
    fun accept(samples: FloatArray): FloatArray {
        held += samples
        received += samples.size
        return produce(kernel.readyLength(received))
    }

    /** The rest of the output, once there is no more input. */
    fun finish(): FloatArray = produce(kernel.outputLength(received))

    private fun produce(until: Long): FloatArray {
        val count = (until - produced).coerceAtLeast(0).toInt()
        val output = kernel.render(held, heldFrom, produced, count)
        produced += count
        val needed = (kernel.inputIndex(produced) - kernel.reach).coerceIn(heldFrom, received)
        if (needed > heldFrom) {
            held = held.copyOfRange((needed - heldFrom).toInt(), held.size)
            heldFrom = needed
        }
        return output
    }
}
