/*
 * Live text from a recognizer that cannot follow sound as it comes: speech is cut out as it is heard,
 * and each stretch is written down once it ends. Positions are 16 kHz samples. Plain logic, no
 * Android.
 */
package dev.smartdialer.engine.speech.stt

import dev.smartdialer.domain.speech.TranscriptEvent
import dev.smartdialer.model.LineId
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.UUID

/** The number of samples the voice activity detector looks at, at once. */
internal const val VAD_WINDOW = 512

/** Speech without a pause is cut after this much, so that its words do not keep the reader waiting. */
internal const val LONGEST_SEGMENT_SAMPLES = 12L * SPEECH_RATE

/** A stretch of speech: its sound, and where it starts in the sound that was given. */
internal class SpeechSegment(val start: Long, val samples: FloatArray)

/** A voice activity detector for one stream of sound. Its calls block. */
internal interface SpeechDetector {
    /** Whether a stretch of speech is under way. */
    val speaking: Boolean

    /** Takes in the next [VAD_WINDOW] samples. */
    fun accept(window: FloatArray)

    /** The stretches that ended since the last call, in order, counted from the last [reset]. */
    fun ended(): List<SpeechSegment>

    /** Ends the stretch under way. */
    fun flush()

    /** Forgets all it heard, and counts from the start again. */
    fun reset()

    fun release()
}

/**
 * Cuts sound that arrives in pieces of any size into stretches of speech, none much longer than
 * [longest]. Positions count from the first sample given.
 */
internal class SegmentCutter(
    private val detector: SpeechDetector,
    private val longest: Long = LONGEST_SEGMENT_SAMPLES,
) {
    private val window = FloatArray(VAD_WINDOW)
    private var filled = 0
    private var given = 0L

    /** Where in the sound the detector's count starts. */
    private var origin = 0L

    /** How long the stretch under way has lasted. */
    private var underWay = 0L

    /** Takes in [samples], and returns the stretches that ended with them. */
    fun accept(samples: FloatArray): List<SpeechSegment> {
        val found = mutableListOf<SpeechSegment>()
        var from = 0
        while (from < samples.size) {
            val count = minOf(VAD_WINDOW - filled, samples.size - from)
            samples.copyInto(window, filled, from, from + count)
            filled += count
            given += count
            from += count
            if (filled < VAD_WINDOW) continue
            filled = 0
            detector.accept(window.copyOf())
            val ended = detector.ended()
            found += ended.map(::placed)
            underWay = if (ended.isEmpty() && detector.speaking) underWay + VAD_WINDOW else 0
            if (underWay >= longest) found += finish()
        }
        return found
    }

    /** Ends the stretch under way and returns it. Sound given afterwards starts a new one. */
    fun finish(): List<SpeechSegment> {
        if (filled > 0) {
            window.fill(0f, filled)
            detector.accept(window.copyOf())
            filled = 0
        }
        detector.flush()
        val found = detector.ended().map(::placed)
        detector.reset()
        origin = given
        underWay = 0
        return found
    }

    fun release() = detector.release()

    private fun placed(segment: SpeechSegment) =
        SpeechSegment((origin + segment.start).coerceAtLeast(0), segment.samples)
}

/** A [SegmentCutter] on its model's thread. */
internal interface LiveCutter {
    suspend fun accept(samples: FloatArray): List<SpeechSegment>

    suspend fun finish(): List<SpeechSegment>

    /** Frees the detector, even when cancelled. */
    suspend fun close()
}

/**
 * Writes down the sound waiting in [backlog] until it ends, one finished line for each stretch of
 * speech, in the order spoken. Where sound was dropped because writing fell behind, what was being
 * said before is written first and then the gap is reported.
 */
internal suspend fun writeSegments(
    model: RecordedModel,
    backlog: LiveBacklog,
    speaker: Speaker,
    send: suspend (TranscriptEvent) -> Unit,
) {
    val timeline = LiveTimeline()
    val prefix = "live-segment-${UUID.randomUUID()}"
    var number = 0

    suspend fun write(segments: List<SpeechSegment>) {
        for (segment in segments) {
            // Recognizing cannot be stopped halfway, so nothing new is begun once cancelled.
            currentCoroutineContext().ensureActive()
            val text = engineWork { model.recognize(segment.samples) }.text.tidy()
            if (text.isEmpty()) continue
            val at = timeOf(timeline.arrived(segment.start))
            val length = timeOf(segment.samples.size.toLong())
            val line = TranscriptLine(LineId("$prefix-${number++}"), at, speaker, text, length = length)
            send(TranscriptEvent.Final(line))
        }
    }

    val cutter = engineWork { model.openCutter() }
    try {
        while (true) {
            val piece = backlog.take() ?: break
            if (piece.skippedBefore > 0) {
                write(engineWork { cutter.finish() })
                val at = timeline.skip(piece.skippedBefore)
                send(TranscriptEvent.Skipped(timeOf(at), timeOf(piece.skippedBefore)))
            }
            timeline.fed(piece.samples.size)
            write(engineWork { cutter.accept(piece.samples) })
        }
        write(engineWork { cutter.finish() })
    } finally {
        withContext(NonCancellable) { cutter.close() }
    }
}
