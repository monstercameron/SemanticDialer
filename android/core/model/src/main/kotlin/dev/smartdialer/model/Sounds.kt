package dev.smartdialer.model

import java.time.Duration

/** How a call announces itself. */
enum class RingMode { Both, Ring, Vibrate, Silent }

/** A ringtone: built in, or the user's own [file]. */
data class Tone(
    val id: ToneId,
    val name: String,
    /** Null for a built-in tone. */
    val file: FileRef? = null,
    /** Where playing starts. */
    val startAt: Duration = Duration.ZERO,
) {
    val builtIn: Boolean get() = file == null
}

/** A vibration melody: one strength for each [step] of time, from 0 (still) to [MAX_STRENGTH]. */
data class VibrationPattern(
    val id: PatternId,
    val name: String,
    val step: Duration,
    val steps: List<Int>,
    val builtIn: Boolean = false,
) {
    init {
        require(step > Duration.ZERO) { "A step must take time." }
        require(steps.all { it in 0..MAX_STRENGTH }) { "Strengths run from 0 to $MAX_STRENGTH." }
    }

    /** The time one repetition takes. */
    val length: Duration get() = step.multipliedBy(steps.size.toLong())

    companion object {
        const val MAX_STRENGTH = 3
    }
}

/** The tones and patterns that can be chosen. */
data class SoundCatalog(val tones: List<Tone> = emptyList(), val patterns: List<VibrationPattern> = emptyList())

/** One person's ringing choices. A null choice means "same as everyone". */
data class PersonSound(
    val mode: RingMode? = null,
    val tone: ToneId? = null,
    val pattern: PatternId? = null,
    /** Ring even when the phone is silent. Do Not Disturb is still respected. */
    val ringThroughSilent: Boolean = false,
)

/** How calls ring for everyone without their own choice. */
data class RingSettings(
    val mode: RingMode = RingMode.Both,
    val tone: ToneId = ToneId("chime"),
    val pattern: PatternId = PatternId("pulse"),
    val startQuiet: Boolean = true,
) {
    /** These settings with [person]'s own choices of mode, tone and pattern in place of them. */
    fun withChoicesOf(person: PersonSound): RingSettings = copy(
        mode = person.mode ?: mode,
        tone = person.tone ?: tone,
        pattern = person.pattern ?: pattern,
    )
}
