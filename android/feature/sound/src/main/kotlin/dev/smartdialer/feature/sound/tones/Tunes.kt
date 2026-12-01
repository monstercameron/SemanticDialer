// The five tones that come with the app. All are original, written for it. Pitches are MIDI keys:
// 60 is middle C, 72 the C above it.

package dev.smartdialer.feature.sound.tones

import dev.smartdialer.model.ToneId

/** Glassy and clear. */
private val glass = Voice(
    partials = listOf(
        Partial(ratio = 1.0, level = 1.0, decay = 0.65),
        Partial(ratio = 2.0, level = 0.28, decay = 0.35),
        Partial(ratio = 3.0, level = 0.10, decay = 0.2),
        Partial(ratio = 4.2, level = 0.06, decay = 0.1),
    ),
    attack = 0.006,
    release = 0.25,
)

/** A wooden bar over its tube: a round note with a short knock. */
private val wood = Voice(
    partials = listOf(
        Partial(ratio = 1.0, level = 1.0, decay = 0.2),
        Partial(ratio = 3.93, level = 0.25, decay = 0.05),
        Partial(ratio = 9.2, level = 0.05, decay = 0.015),
    ),
    attack = 0.004,
    release = 0.06,
)

/** A small metal gong, whose overtones are not in tune with each other. */
private val gong = Voice(
    partials = listOf(
        Partial(ratio = 0.5, level = 0.18, decay = 0.3),
        Partial(ratio = 1.0, level = 1.0, decay = 0.16),
        Partial(ratio = 2.76, level = 0.3, decay = 0.07),
        Partial(ratio = 5.4, level = 0.08, decay = 0.03),
    ),
    attack = 0.002,
    release = 0.08,
)

/** Soft and warm, like a music box under a blanket. */
private val soft = Voice(
    partials = listOf(
        Partial(ratio = 1.0, level = 1.0, decay = 0.9),
        Partial(ratio = 2.0, level = 0.18, decay = 0.4),
        Partial(ratio = 3.0, level = 0.05, decay = 0.2),
    ),
    attack = 0.025,
    release = 0.2,
)

/** An almost pure ping. */
private val ping = Voice(
    partials = listOf(
        Partial(ratio = 1.0, level = 1.0, decay = 0.22),
        Partial(ratio = 2.0, level = 0.12, decay = 0.1),
        Partial(ratio = 3.0, level = 0.04, decay = 0.06),
    ),
    attack = 0.008,
    release = 0.12,
)

/** Two rising and settling figures in D major, each left to ring. */
private fun chime() = Tune(
    length = 3.8,
    notes = listOf(
        Note(0.00, 81, 1.4, glass, 0.8),
        Note(0.22, 86, 1.4, glass, 0.85),
        Note(0.44, 90, 1.5, glass),
        Note(0.44, 74, 1.5, glass, 0.4),
        Note(1.40, 88, 1.3, glass, 0.85),
        Note(1.62, 85, 1.3, glass, 0.8),
        Note(1.84, 86, 1.6, glass),
        Note(1.84, 69, 1.6, glass, 0.4),
    ),
)

/** The seconds between two eighth notes of the marimba. */
private const val EIGHTH = 0.15

/** A skipping two-bar tune in G over a walking bass. */
private fun marimba(): Tune {
    // Eighth note to key; the gaps are rests.
    val melody = listOf(
        0 to 67, 1 to 71, 2 to 74, 3 to 79, 5 to 76, 6 to 74,
        8 to 72, 9 to 76, 10 to 79, 11 to 76, 12 to 74, 13 to 71, 14 to 79,
    )
    val bass = listOf(0 to 55, 4 to 59, 8 to 60, 12 to 62, 14 to 55)
    return Tune(
        length = 3.0,
        notes = melody.map { (beat, key) -> Note(beat * EIGHTH, key, 0.5, wood) } +
            bass.map { (beat, key) -> Note(beat * EIGHTH, key, 0.5, wood, 0.55) },
    )
}

private const val STRIKES = 20
private const val STRIKE_GAP = 0.05

/** An old telephone: a clapper going to and fro between two gongs, twice, then a pause. */
private fun bell() = Tune(
    length = 4.0,
    notes = listOf(0.0, 1.45).flatMap { ring ->
        List(STRIKES) { strike ->
            val low = strike % 2 == 0
            Note(
                at = ring + strike * STRIKE_GAP,
                key = if (low) 81 else 84,
                length = 0.3,
                voice = gong,
                level = if (low) 1.0 else 0.85,
            )
        }
    },
)

private const val BEAT = 0.42

/** Four slow bars of three beats in F that rock downwards and come home. */
private fun lullaby(): Tune {
    // Beat, key and how many beats it is held.
    val melody = listOf(
        Triple(0, 69, 1), Triple(1, 72, 1), Triple(2, 77, 1),
        Triple(3, 76, 2), Triple(5, 72, 1),
        Triple(6, 74, 1), Triple(7, 70, 1), Triple(8, 67, 1),
        Triple(9, 69, 1), Triple(10, 65, 2),
    )
    // The root and fifth under each bar.
    val bars = listOf(53 to 60, 48 to 55, 55 to 62, 53 to 60)
    return Tune(
        length = 6.0,
        notes = melody.map { (beat, key, beats) -> Note(beat * BEAT, key, beats * BEAT + 0.35, soft) } +
            bars.flatMapIndexed { bar, (root, fifth) ->
                val start = bar * 3 * BEAT
                listOf(
                    Note(start, root, 3 * BEAT, soft, 0.35),
                    Note(start + BEAT, fifth, 2 * BEAT, soft, 0.2),
                )
            },
    )
}

private const val ECHO_GAP = 0.24

/** A rising call of two pings, sent twice and then answered higher, each with fading echoes. */
private fun beacon(): Tune {
    val calls = listOf(0.0 to 76, 0.16 to 83, 0.9 to 76, 1.06 to 83, 1.8 to 88)
    val echoes = listOf(1.0, 0.3, 0.1)
    return Tune(
        length = 3.4,
        notes = calls.flatMap { (at, key) ->
            echoes.mapIndexed { echo, level -> Note(at + echo * ECHO_GAP, key, 0.7, ping, level) }
        },
    )
}

private val tunes: Map<String, () -> Tune> = mapOf(
    "chime" to ::chime,
    "marimba" to ::marimba,
    "bell" to ::bell,
    "lullaby" to ::lullaby,
    "beacon" to ::beacon,
)

/** The ids of the tones that have a tune here. */
internal val tuneIds: List<ToneId> = tunes.keys.map(::ToneId)

/** The tune of the app's own tone [id], or null when it is not one of them. */
internal fun tuneOf(id: ToneId): Tune? = tunes[id.value]?.invoke()
