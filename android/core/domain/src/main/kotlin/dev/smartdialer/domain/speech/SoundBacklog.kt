// The sound of a call on its way to the speech engine. Nothing is let go of without it being known
// which part of the call it was.

package dev.smartdialer.domain.speech

import dev.smartdialer.domain.recording.CallAudioChunk
import dev.smartdialer.model.TranscriptLine
import kotlinx.coroutines.channels.Channel
import java.time.Duration

/** How much sound of one side may wait for the engine: well under a megabyte of call audio. */
private val LIVE_WAITING: Duration = Duration.ofSeconds(20)

/** The least that is let go of at once, so that falling behind is not reported fifty times a second. */
private val LIVE_STEP: Duration = Duration.ofSeconds(1)

/** A stretch of one side's sound that is not written down, in time since the sound began. */
data class Missed(val from: Duration, val to: Duration) {
    val length: Duration get() = to - from
}

/**
 * The sound of one side waiting for the speech engine: in order, and never more than [capacity] of
 * it. Adding never waits, because waiting would hold up the capture, and with it the recording.
 * Instead the oldest sound is let go of, at least [step] at a time, and said to be [Missed]. Every
 * piece keeps its place in the sound, whatever came before it.
 *
 * Nothing is kept until [listen]; the sound before then only counts towards the places. Any thread
 * may add, and one coroutine takes.
 */
class SoundBacklog(private val capacity: Duration = LIVE_WAITING, private val step: Duration = LIVE_STEP) {
    /** The next sound, which begins [at] this time. */
    class Piece(val chunk: CallAudioChunk, val at: Duration)

    private val pieces = ArrayDeque<Piece>()
    private var queued = Duration.ZERO

    /** How long all the sound is that was ever offered. */
    private var end = Duration.ZERO
    private var listening = false
    private var closed = false

    /** The stretch let go of last, which the next one may carry on. */
    private var dropped: Missed? = null

    /** Set once no engine will take more: from this time on everything is missed. */
    private var abandoned: Duration? = null
    private var reportedTo = Duration.ZERO
    private val changed = Channel<Unit>(Channel.CONFLATED)

    /**
     * Starts keeping sound for the engine. Returns what went by before, when that is [step] or more.
     * Calling it again changes nothing.
     */
    @Synchronized
    fun listen(): Missed? {
        if (listening) return null
        listening = true
        return Missed(Duration.ZERO, end).takeIf { end >= step }
    }

    /** Adds the next sound. Returns what is now known to be missed, or null when nothing new is. */
    fun offer(chunk: CallAudioChunk): Missed? {
        val missed = synchronized(this) { add(chunk) }
        changed.trySend(Unit)
        return missed
    }

    private fun add(chunk: CallAudioChunk): Missed? {
        if (closed) return null
        val piece = Piece(chunk, end)
        end += chunk.duration
        if (!listening) return null
        abandoned?.let { from -> return if (end - reportedTo >= step) reported(Missed(from, end)) else null }
        pieces.addLast(piece)
        queued += chunk.duration
        return if (queued > capacity) trim() else null
    }

    /** Lets go of the oldest sound. The newest piece always stays, however long. */
    private fun trim(): Missed? {
        val first = pieces.first().at
        var to = first
        while (queued > capacity - step && pieces.size > 1) {
            val oldest = pieces.removeFirst()
            queued -= oldest.chunk.duration
            to = oldest.at + oldest.chunk.duration
        }
        if (to == first) return null
        // Nothing was taken in between: it is one longer stretch.
        val from = dropped?.takeIf { it.to == first }?.from ?: first
        return Missed(from, to).also { dropped = it }
    }

    /**
     * No engine takes any more sound. Everything from [from] on is missed, and so is all that still
     * comes. Returns what is missed so far.
     */
    @Synchronized
    fun abandon(from: Duration): Missed? {
        val start = abandoned ?: from.coerceAtMost(end).also { abandoned = it }
        pieces.clear()
        queued = Duration.ZERO
        return if (end > start) reported(Missed(start, end)) else null
    }

    private fun reported(missed: Missed) = missed.also { reportedTo = it.to }

    /**
     * What is not written down yet and may never be: everything since [abandon], or what waits here,
     * when that is [step] or more. Null when there is no such stretch.
     */
    @Synchronized
    fun waiting(): Missed? {
        abandoned?.let { from -> return Missed(from, end).takeIf { end > from } }
        val first = pieces.firstOrNull() ?: return null
        return Missed(first.at, end).takeIf { queued >= step }
    }

    /** No more sound will come. What waits can still be taken. */
    fun close() {
        synchronized(this) { closed = true }
        changed.trySend(Unit)
    }

    /** Whether [close] was called and everything has been taken. */
    val drained: Boolean
        @Synchronized get() = closed && pieces.isEmpty()

    /** Makes a waiting [take] ask its `until` again. */
    fun wake() {
        changed.trySend(Unit)
    }

    /**
     * Waits for the next piece; null once everything was taken after [close], or when [until] says
     * that this taker is to have no more, which leaves the sound for the next one.
     */
    suspend fun take(until: () -> Boolean = { false }): Piece? {
        while (true) {
            if (until()) return null
            synchronized(this) {
                pieces.removeFirstOrNull()?.let {
                    queued -= it.chunk.duration
                    return it
                }
                if (closed) return null
            }
            changed.receive()
        }
    }
}

/** Differences smaller than this come from rounding and move nothing. */
private val ROUNDING: Duration = Duration.ofMillis(1)

/**
 * Where the sound given to the engine lies in the sound of the call. The engine counts its times
 * from the start of what it was given, which is shorter than the call once sound was missed.
 */
class SoundTimeline {
    /** From this much sound given on, this much is added. In order. */
    private class Shift(val from: Duration, val by: Duration)

    private val shifts = mutableListOf<Shift>()
    private var given = Duration.ZERO

    /** [piece] is about to be given to the engine. */
    @Synchronized
    fun give(piece: SoundBacklog.Piece) {
        val by = piece.at - given
        val last = shifts.lastOrNull()
        if (last == null || (by - last.by).abs() > ROUNDING) shifts += Shift(given, by)
        given += piece.chunk.duration
    }

    /** The time in the call's sound of what the engine says happened at [heard]. */
    @Synchronized
    fun place(heard: Duration): Duration {
        val shift = shifts.lastOrNull { it.from <= heard } ?: shifts.firstOrNull()
        return heard + (shift?.by ?: Duration.ZERO)
    }

    /** Places the whole utterance, including any missing audio between its first and last sample. */
    @Synchronized
    fun place(line: TranscriptLine): TranscriptLine {
        val at = place(line.at)
        val length = line.length?.takeIf { it > Duration.ZERO }?.let {
            place(line.at + it - Duration.ofNanos(1)).plusNanos(1) - at
        }
        return line.copy(at = at, length = length)
    }

    /** Places each part of an engine-reported gap on its own side of any input gap. */
    @Synchronized
    fun place(missed: Missed): List<Missed> = buildList {
        var start = missed.from
        for (shift in shifts) {
            if (shift.from <= start || shift.from >= missed.to) continue
            val at = place(start)
            add(Missed(at, at + (shift.from - start)))
            start = shift.from
        }
        val at = place(start)
        add(Missed(at, at + (missed.to - start)))
    }
}
