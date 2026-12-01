/*
 * Cuts a recording into the pieces Parakeet takes: 15 to 20 seconds, cut where nobody speaks (the
 * model's own advice). Positions are 16 kHz samples. Plain arithmetic, no Android.
 */
package dev.smartdialer.engine.speech.stt

/** A stretch of sound, from sample [start] until just before [end]. */
internal data class Span(val start: Long, val end: Long) {
    val length: Long get() = end - start
}

/** How long a piece should be. All in samples. */
internal data class ChunkRules(
    /** A piece is closed at the next silence once its speech spans this much. */
    val min: Long = 15L * SPEECH_RATE,
    /** No piece is longer than this. */
    val max: Long = 20L * SPEECH_RATE,
    /** Sound kept before and after the speech, where the neighboring pieces leave room. */
    val pad: Long = SPEECH_RATE / 5L,
) {
    init {
        require(pad >= 0 && min > 2 * pad && max >= min) { "Unusable piece lengths." }
    }
}

/**
 * The pieces to recognize, in order and without overlap, covering all of [speech] in a recording of
 * [length] samples. Silence between pieces is left out.
 *
 * Speech is gathered until it spans [ChunkRules.min], or until the next stretch of it would not fit.
 * So a piece is shorter when the recording ends, or when a long silence or a long stretch of speech
 * follows. Speech with no silence for longer than fits is cut at [quietest], which gets a window
 * and returns a position in it.
 */
internal fun planChunks(
    speech: List<Span>,
    length: Long,
    rules: ChunkRules = ChunkRules(),
    quietest: (from: Long, to: Long) -> Long,
): List<Span> {
    val longest = rules.max - 2 * rules.pad
    val enough = rules.min - 2 * rules.pad

    val parts = mutableListOf<Span>()
    for (span in merged(speech, length)) {
        var rest = span
        while (rest.length > longest) {
            val from = rest.start + enough
            val to = rest.start + longest
            val cut = if (from < to) quietest(from, to).coerceIn(from, to) else to
            parts += Span(rest.start, cut)
            rest = Span(cut, rest.end)
        }
        if (rest.length > 0) parts += rest
    }

    val groups = mutableListOf<Span>()
    for (part in parts) {
        val open = groups.lastOrNull()
        if (open != null && open.length < enough && part.end - open.start <= longest) {
            groups[groups.lastIndex] = Span(open.start, part.end)
        } else {
            groups += part
        }
    }

    return groups.mapIndexed { index, group ->
        // Neighbors share the silence between them down the middle at most.
        val earliest = groups.getOrNull(index - 1)?.let { (it.end + group.start) / 2 } ?: 0L
        val latest = groups.getOrNull(index + 1)?.let { (group.end + it.start) / 2 } ?: length
        Span(maxOf(group.start - rules.pad, earliest), minOf(group.end + rules.pad, latest))
    }
}

/** [spans] in order, inside the recording, with overlapping and touching ones joined. */
private fun merged(spans: List<Span>, length: Long): List<Span> {
    val result = mutableListOf<Span>()
    for (span in spans.sortedBy { it.start }) {
        val inside = Span(span.start.coerceIn(0, length), span.end.coerceIn(0, length))
        if (inside.length <= 0) continue
        val last = result.lastOrNull()
        if (last != null && inside.start <= last.end) {
            result[result.lastIndex] = Span(last.start, maxOf(last.end, inside.end))
        } else {
            result += inside
        }
    }
    return result
}

/** The middle of the stretch of [window] samples with the least energy, as an index into [samples]. */
internal fun quietestPoint(samples: FloatArray, window: Int = SPEECH_RATE / 10): Int {
    if (samples.size <= window) return samples.size / 2
    var energy = 0.0
    for (i in 0 until window) energy += samples[i].toDouble() * samples[i]
    var least = energy
    var at = 0
    for (start in 1..samples.size - window) {
        val entering = samples[start + window - 1].toDouble()
        val leaving = samples[start - 1].toDouble()
        energy += entering * entering - leaving * leaving
        // The margin keeps rounding errors from moving the choice about within even silence.
        if (energy < least - 1e-9) {
            least = energy
            at = start
        }
    }
    return at + window / 2
}
