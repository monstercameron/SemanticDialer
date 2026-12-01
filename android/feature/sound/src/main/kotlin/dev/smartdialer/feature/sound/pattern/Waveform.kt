package dev.smartdialer.feature.sound.pattern

import dev.smartdialer.model.VibrationPattern

/** The strongest amplitude Android's vibrator takes. */
internal const val FULL_AMPLITUDE = 255

/** The amplitude for each strength of a melody, from still to strong. */
private val amplitudeFor = listOf(0, 80, 160, FULL_AMPLITUDE)

/**
 * What the vibrator is asked to do: hold [amplitudes]`[i]`, from 0 (still) to [FULL_AMPLITUDE], for
 * [timings]`[i]` milliseconds.
 */
internal data class Waveform(val timings: List<Long>, val amplitudes: List<Int>)

/** Whether this melody ever vibrates. */
internal val VibrationPattern.vibrates: Boolean get() = steps.any { it > 0 }

/**
 * This melody as one repetition of a waveform, or null when every step is still. Neighbouring steps
 * of one amplitude are joined. Without [strengthControl] every strength is simply "on", so that a
 * phone that cannot vary the strength still plays the rhythm.
 */
internal fun VibrationPattern.toWaveform(strengthControl: Boolean): Waveform? {
    if (!vibrates) return null
    val millis = step.toMillis().coerceAtLeast(1)
    val timings = mutableListOf<Long>()
    val amplitudes = mutableListOf<Int>()
    steps.forEach { level ->
        val amplitude = when {
            strengthControl -> amplitudeFor[level]
            level > 0 -> FULL_AMPLITUDE
            else -> 0
        }
        if (amplitudes.lastOrNull() == amplitude) {
            timings[timings.lastIndex] += millis
        } else {
            timings += millis
            amplitudes += amplitude
        }
    }
    return Waveform(timings, amplitudes)
}
