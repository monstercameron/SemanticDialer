/* Turns what the recognizers hear into the lines of a transcript. Plain logic, no Android. */
package dev.smartdialer.engine.speech.stt

import dev.smartdialer.domain.speech.TranscriptEvent
import dev.smartdialer.model.LineId
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import java.time.Duration
import kotlin.math.roundToLong

private const val NANOS_PER_SAMPLE = 1_000_000_000L / SPEECH_RATE

internal fun timeOf(samples: Long): Duration = Duration.ofNanos(samples * NANOS_PER_SAMPLE)

internal fun samplesAt(time: Duration): Long = time.toNanos() / NANOS_PER_SAMPLE

/** What the after-call recognizer found in a piece of sound. */
internal class Recognized(
    val text: String,
    /** The text in the model's own small parts, each word starting with a space. May be empty. */
    val tokens: List<String> = emptyList(),
    /** When each of the [tokens] starts, in seconds from the start of the piece. */
    val tokenSeconds: FloatArray = FloatArray(0),
)

/** Words that start at sample [at] of the recording. */
internal data class TimedText(val at: Long, val text: String, val until: Long? = null)

/** A word starting at least this long after the one before it begins a new line. */
private const val PAUSE_SECONDS = 1f

private val SPACES = Regex("\\s+")

internal fun String.tidy() = replace('▁', ' ').trim().replace(SPACES, " ")

/**
 * The lines of one piece of sound, cut at pauses, so that two sides of a call can be read in turn
 * and each line played from where it starts. If the tokens do not add up to the text, or have no
 * times, the whole text is one line.
 */
internal fun splitLines(heard: Recognized, chunk: Span): List<TimedText> {
    val text = heard.text.tidy()
    if (text.isEmpty()) return emptyList()
    fun at(seconds: Float) =
        (chunk.start + (seconds * SPEECH_RATE).roundToLong()).coerceIn(chunk.start, maxOf(chunk.start, chunk.end - 1))

    val times = heard.tokenSeconds
    val timed = times.isNotEmpty() && times.size == heard.tokens.size &&
        times.all { it.isFinite() && it >= 0f } && (1 until times.size).all { times[it - 1] <= times[it] }
    val whole = listOf(TimedText(if (timed) at(times[0]) else chunk.start, text))
    if (!timed || heard.tokens.joinToString("").tidy() != text) return whole
    if (times.last() * SPEECH_RATE > chunk.length) return whole

    val lines = mutableListOf<TimedText>()
    val line = StringBuilder()
    var startedAt = times[0]
    // Coverage ends at the last timed spoken token. There is no timing evidence for its tail.
    // When the last token with a letter or digit started. Punctuation does not count: the model
    // often gives a sentence's full stop only when speech goes on, after the pause.
    var spokenAt = times[0]
    heard.tokens.forEachIndexed { index, token ->
        val startsWord = token.startsWith(' ') || token.startsWith('▁')
        if (startsWord && line.isNotBlank() && times[index] - spokenAt >= PAUSE_SECONDS) {
            lines += TimedText(at(startedAt), line.toString().tidy(), at(spokenAt) + 1)
            line.clear()
            startedAt = times[index]
        }
        line.append(token)
        if (token.any(Char::isLetterOrDigit)) spokenAt = times[index]
    }
    if (line.isNotBlank()) lines += TimedText(at(startedAt), line.toString().tidy(), at(spokenAt) + 1)
    return lines
}

/** What the live recognizer says about one of its lines. */
internal data class Heard(
    /** The same for every report of a line. */
    val key: Long,
    /** From the start of the sound the recognizer was given, which leaves out what was skipped. */
    val startSeconds: Float,
    val text: String,
    val isFinal: Boolean,
    val durationSeconds: Float? = null,
)

/** Relates times in the sound given to the recognizer to times in the sound that arrived. */
internal class LiveTimeline {
    private class Gap(val fedAt: Long, val skippedSoFar: Long)

    private val gaps = mutableListOf<Gap>()
    private var fed = 0L

    private val skipped: Long get() = gaps.lastOrNull()?.skippedSoFar ?: 0

    /** [samples] were given to the recognizer. */
    fun fed(samples: Int) {
        fed += samples
    }

    /** [samples] were left out here. Returns where, in the sound that arrived, the gap starts. */
    fun skip(samples: Long): Long {
        val at = fed + skipped
        gaps += Gap(fed, skipped + samples)
        return at
    }

    /** Where sample [fedAt] of the recognizer's sound is in the sound that arrived. */
    fun arrived(fedAt: Long): Long = fedAt + (gaps.lastOrNull { it.fedAt <= fedAt }?.skippedSoFar ?: 0)
}

/** Makes the events of one live stream: each line keeps its id and start, and is finished once. */
internal class LiveLines(
    private val idPrefix: String,
    private val speaker: Speaker,
    private val timeline: LiveTimeline,
) {
    private val open = LinkedHashMap<Long, TranscriptLine>()
    private val finished = HashSet<Long>()

    fun events(heard: List<Heard>): List<TranscriptEvent> = heard.mapNotNull(::event)

    /** Finishes the lines the recognizer left unfinished. */
    fun finish(): List<TranscriptEvent> {
        val rest = open.values.map { TranscriptEvent.Final(it) }
        finished.addAll(open.keys)
        open.clear()
        return rest
    }

    private fun event(heard: Heard): TranscriptEvent? {
        if (heard.key in finished) return null
        val shown = open[heard.key]
        val text = heard.text.tidy()
        // Nothing to say about a line that never had words, or whose words did not change.
        if (!heard.isFinal && (text.isEmpty() || text == shown?.text)) return null
        val start = (heard.startSeconds * SPEECH_RATE).roundToLong().coerceAtLeast(0)
        val line = shown?.copy(text = text) ?: TranscriptLine(
            LineId("$idPrefix-${heard.key}"),
            timeOf(timeline.arrived(start)),
            speaker,
            text,
        )
        if (!heard.isFinal) {
            open[heard.key] = line
            return TranscriptEvent.Partial(line)
        }
        open.remove(heard.key)
        finished += heard.key
        // An empty final line takes back words that were shown.
        if (text.isEmpty() && shown == null) return null
        val sameStart = timeOf(timeline.arrived(start)) == line.at
        val length = heard.durationSeconds?.takeIf { sameStart && it.isFinite() && it > 0 }?.let {
            val end = start + (it * SPEECH_RATE).roundToLong().coerceAtLeast(1)
            timeOf(timeline.arrived(end - 1) + 1) - line.at
        }
        return TranscriptEvent.Final(line.copy(length = length))
    }
}
