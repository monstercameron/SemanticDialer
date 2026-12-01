package dev.smartdialer.feature.sound.pattern

/**
 * One recording of a tapped rhythm: it lasts as long as the melody, from the first press. Every
 * time is in milliseconds on one clock that only moves forward.
 */
internal class TapTake {
    private var startedAt: Long? = null
    private var downAt: Long? = null
    private val spans = mutableListOf<Pair<Long, Long>>()

    val recording: Boolean get() = startedAt != null

    /** A finger goes down. The first one starts the recording. */
    fun press(now: Long) {
        val start = startedAt ?: now.also {
            spans.clear()
            startedAt = it
        }
        downAt = now - start
    }

    /** The finger comes up. A quick tap still counts as one step of [stepMillis]. */
    fun lift(now: Long, stepMillis: Int) {
        val start = startedAt ?: return
        val down = downAt ?: return
        spans += down to maxOf(now - start, down + stepMillis * QUICK_TAP_TENTHS / 10)
        downAt = null
    }

    /**
     * Ends the recording as [length] steps. A step is [strength] when it was held for more than a
     * quarter of it, and still otherwise.
     */
    fun finish(now: Long, length: Int, stepMillis: Int, strength: Int): List<Int> {
        val start = startedAt ?: now
        val held = downAt
        val all = if (held == null) spans.toList() else spans + (held to now - start)
        cancel()
        return List(length) { i ->
            val from = i.toLong() * stepMillis
            val covered = all.sumOf { (a, b) -> maxOf(0L, minOf(b, from + stepMillis) - maxOf(a, from)) }
            if (covered * 4 > stepMillis) strength else 0
        }
    }

    fun cancel() {
        startedAt = null
        downAt = null
        spans.clear()
    }

    private companion object {
        /** How much of a step, in tenths, the shortest tap is taken to last. */
        const val QUICK_TAP_TENTHS = 6L
    }
}
