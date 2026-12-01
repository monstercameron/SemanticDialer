package dev.smartdialer.feature.sound.pattern

import dev.smartdialer.model.PatternId
import dev.smartdialer.model.RingSettings
import dev.smartdialer.model.SoundCatalog
import dev.smartdialer.model.Tone
import dev.smartdialer.model.ToneId
import dev.smartdialer.model.VibrationPattern
import java.time.Duration

private fun melody(id: String, name: String, millis: Long, steps: String) = VibrationPattern(
    id = PatternId(id),
    name = name,
    step = Duration.ofMillis(millis),
    steps = steps.map { it.digitToInt() },
    builtIn = true,
)

/**
 * The tones and melodies that come with the app, for the real sound repository to start from. The
 * names are fallbacks: screens translate them by id. The tones have no audio of their own yet, so a
 * call that chose one rings with the phone's default ringtone.
 */
val builtInSoundCatalog = SoundCatalog(
    tones = listOf(
        Tone(ToneId("chime"), "Chime"),
        Tone(ToneId("marimba"), "Marimba"),
        Tone(ToneId("bell"), "Classic bell"),
        Tone(ToneId("lullaby"), "Lullaby"),
        Tone(ToneId("beacon"), "Beacon"),
    ),
    patterns = listOf(
        melody("pulse", "Pulse", 125, "3333000033330000"),
        melody("heartbeat", "Heartbeat", 110, "3020000030200000"),
        melody("knock", "Double knock", 100, "3030000000303000"),
        melody("waltz", "Waltz", 140, "333010103330101000000000"),
        melody("sos", "SOS", 90, "10101003330333033301010100000000"),
        melody("rise", "Rising", 130, "1111222233330000"),
    ),
)

/** The melody used when a chosen one is gone, so that a call is never silent by failure. */
internal val fallbackPattern: VibrationPattern =
    builtInSoundCatalog.patterns.first { it.id == RingSettings().pattern }

/** The melody [id] names among these, or among the built-in ones, or [fallbackPattern]. */
internal fun List<VibrationPattern>.chosen(id: PatternId): VibrationPattern = firstOrNull { it.id == id }
    ?: builtInSoundCatalog.patterns.firstOrNull { it.id == id }
    ?: fallbackPattern
