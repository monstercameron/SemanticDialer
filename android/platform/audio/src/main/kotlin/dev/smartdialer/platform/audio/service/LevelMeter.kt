package dev.smartdialer.platform.audio.service

import dev.smartdialer.platform.audio.privileged.Measurement
import java.io.OutputStream
import kotlin.math.log10

/**
 * Takes 16-bit mono PCM, keeps only the loudness of each tenth of a second and forgets the sound.
 * [onFull] runs once, when [millis] of sound has arrived.
 */
internal class LevelMeter(sampleRate: Int, millis: Int, private val onFull: () -> Unit) : OutputStream() {
    private val windowSamples = sampleRate / WINDOWS_PER_SECOND
    private val wanted = sampleRate.toLong() * millis / 1_000
    private val windows = mutableListOf<Double>()
    private var sum = 0.0
    private var inWindow = 0
    private var samples = 0L

    /** The first byte of a sample whose second has not arrived. */
    private var low: Int? = null

    override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

    override fun write(b: ByteArray, off: Int, len: Int) {
        for (index in off until off + len) {
            val first = low
            if (first == null) {
                low = b[index].toInt() and 0xFF
                continue
            }
            low = null
            if (samples >= wanted) return
            val sample = ((b[index].toInt() shl 8) or first) / FULL_SCALE
            sum += sample * sample
            inWindow++
            samples++
            if (inWindow == windowSamples) {
                windows += decibels(sum / inWindow)
                sum = 0.0
                inWindow = 0
            }
            if (samples == wanted) onFull()
        }
    }

    /** True when all of the wanted sound arrived. */
    val full: Boolean get() = samples >= wanted

    /** The level that only a tenth of the windows are louder than. */
    fun loudDb(): Double {
        if (windows.isEmpty()) return Measurement.SILENT_DB
        val sorted = windows.sorted()
        return sorted[(sorted.size - 1) * 9 / 10]
    }

    private fun decibels(meanSquare: Double): Double =
        if (meanSquare <= 0) Measurement.SILENT_DB else maxOf(10 * log10(meanSquare), Measurement.SILENT_DB)

    private companion object {
        const val WINDOWS_PER_SECOND = 10
        const val FULL_SCALE = 32_768.0
    }
}
