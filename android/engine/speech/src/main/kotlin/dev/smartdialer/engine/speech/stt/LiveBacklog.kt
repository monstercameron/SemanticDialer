package dev.smartdialer.engine.speech.stt

import kotlinx.coroutines.channels.Channel

/**
 * The sound waiting for the live recognizer. Adding never waits: beyond [maxSamples] the oldest
 * sound is dropped, so that the transcript stays close to the call. The newest piece always stays,
 * however long. One coroutine adds and one takes.
 */
internal class LiveBacklog(private val maxSamples: Int) {
    /** The next sound, and how much was dropped just before it. */
    class Piece(val samples: FloatArray, val skippedBefore: Long)

    private val pieces = ArrayDeque<FloatArray>()
    private var queued = 0L
    private var dropped = 0L
    private var ended = false
    private val changed = Channel<Unit>(Channel.CONFLATED)

    fun offer(samples: FloatArray) {
        if (samples.isEmpty()) return
        synchronized(this) {
            pieces.addLast(samples)
            queued += samples.size
            while (queued > maxSamples && pieces.size > 1) {
                val oldest = pieces.removeFirst()
                queued -= oldest.size
                dropped += oldest.size
            }
        }
        changed.trySend(Unit)
    }

    /** No more sound will come. */
    fun end() {
        synchronized(this) { ended = true }
        changed.trySend(Unit)
    }

    /** Waits for the next piece; null once everything was taken after [end]. */
    suspend fun take(): Piece? {
        while (true) {
            synchronized(this) {
                pieces.removeFirstOrNull()?.let { samples ->
                    queued -= samples.size
                    return Piece(samples, dropped).also { dropped = 0 }
                }
                if (ended) return null
            }
            changed.receive()
        }
    }
}
