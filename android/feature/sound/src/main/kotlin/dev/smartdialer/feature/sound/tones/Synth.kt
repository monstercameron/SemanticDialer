// A small synthesizer for the app's own tones: struck notes made of sine partials. It uses no random
// numbers, so a tune always gives the same samples.

package dev.smartdialer.feature.sound.tones

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** Samples in a second, of one channel. */
internal const val SAMPLE_RATE = 44_100

/** The loudest sample of every tone: 3 dB under full scale, which leaves room for the phone's player. */
internal const val PEAK = 23_197

private const val CONCERT_A = 440.0
private const val CONCERT_A_KEY = 69
private const val KEYS_PER_OCTAVE = 12.0

/** One sine of a sound: [ratio] times the note's pitch, dying away with the time constant [decay]. */
internal data class Partial(val ratio: Double, val level: Double, val decay: Double)

/** How an instrument sounds. [attack] and [release] are the seconds a note takes to come and go. */
internal data class Voice(val partials: List<Partial>, val attack: Double, val release: Double)

/**
 * One note: the MIDI [key] (69 is the A of 440 Hz) played by [voice] from [at] for [length] seconds,
 * both counted from the start of the tune, at [level] among the other notes.
 */
internal data class Note(val at: Double, val key: Int, val length: Double, val voice: Voice, val level: Double = 1.0)

/** A loop of [length] seconds. Every note ends before it does, so that it repeats without a click. */
internal data class Tune(val length: Double, val notes: List<Note>) {
    val samples: Int get() = sampleAt(length)
}

private fun sampleAt(seconds: Double): Int = (seconds * SAMPLE_RATE).roundToInt()

/** The 16-bit mono samples of this tune, its loudest one at [PEAK]. */
internal fun Tune.render(): ShortArray {
    val mix = DoubleArray(samples)
    notes.forEach { mix.add(it) }
    val loudest = mix.maxOfOrNull { abs(it) } ?: 0.0
    val gain = if (loudest > 0) PEAK / loudest else 0.0
    return ShortArray(mix.size) { (mix[it] * gain).roundToInt().toShort() }
}

private fun DoubleArray.add(note: Note) {
    val first = sampleAt(note.at)
    val count = sampleAt(note.length)
    require(first >= 0 && first + count <= size) { "A note must fit inside its loop." }
    val attack = sampleAt(note.voice.attack).coerceAtLeast(1)
    val release = sampleAt(note.voice.release).coerceAtLeast(1)
    val pitch = CONCERT_A * 2.0.pow((note.key - CONCERT_A_KEY) / KEYS_PER_OCTAVE)
    note.voice.partials.forEach { partial ->
        val turn = 2 * PI * pitch * partial.ratio / SAMPLE_RATE
        val fade = exp(-1.0 / (partial.decay * SAMPLE_RATE))
        var level = note.level * partial.level
        for (i in 0 until count) {
            // The note starts and ends at nothing, along curves without corners.
            val edge = raised(i, attack) * raised(count - 1 - i, release)
            this[first + i] += level * edge * sin(turn * i)
            level *= fade
        }
    }
}

/** From 0 at [position] 0 up to 1 at [length] and after. */
private fun raised(position: Int, length: Int): Double =
    if (position >= length) 1.0 else 0.5 - 0.5 * cos(PI * position / length)
