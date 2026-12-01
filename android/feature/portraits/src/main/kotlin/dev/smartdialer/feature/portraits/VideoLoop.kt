// When a looping video's player exists and when it runs. It knows nothing of Android's player, so
// that the whole life of one can be tested without a phone.

package dev.smartdialer.feature.portraits

import java.io.File
import java.time.Duration
import java.util.concurrent.Executor

/** One player of one video, muted. Every call is made on the loop's worker thread. */
internal interface VideoEngine {
    /**
     * Starts preparing [file]. [listener] is told of what follows, also on the worker thread. It
     * may throw when the file or the surface cannot be used.
     */
    fun open(file: File, listener: Listener)

    fun seek(millis: Long)

    fun start()

    fun pause()

    /** Frees the player for good. */
    fun release()

    interface Listener {
        /** Ready to play. [durationMillis] is 0 or less when the length is not known. */
        fun prepared(durationMillis: Long)

        /** Played to the end. */
        fun completed()

        fun failed()
    }
}

/**
 * Where a video begins when [chosenMillis] was asked for: there, or as late as still leaves
 * something to loop. A length that is not known changes nothing.
 */
internal fun loopStartMillis(chosenMillis: Long, durationMillis: Long): Long = if (durationMillis <= 0) {
    chosenMillis.coerceAtLeast(0)
} else {
    startWithin(Duration.ofMillis(chosenMillis), Duration.ofMillis(durationMillis)).toMillis()
}

/**
 * A video that loops from a chosen moment on a surface of type [S]. A player exists only while
 * there is both a file and a surface, and runs only while it is wanted and can be seen. Opening,
 * seeking and releasing a player can block, so every method may be called from the main thread
 * and does its work on [worker], which runs one task at a time in order.
 */
internal class VideoLoop<S : Any>(
    private val engines: (S) -> VideoEngine,
    private val worker: Executor,
    /** The video cannot be played. Called on the worker thread. */
    private val onFailure: () -> Unit,
) {
    // Everything below belongs to the worker thread.
    private var file: File? = null
    private var surface: S? = null
    private var engine: VideoEngine? = null
    private var chosenMillis = 0L
    private var durationMillis = 0L
    private var prepared = false
    private var running = false
    private var wanted = false
    private var seen = true
    private var broken = false

    /** Plays [source] from [fromMillis]. */
    fun show(source: File, fromMillis: Long) = run {
        if (source != file) {
            free()
            file = source
            chosenMillis = fromMillis
            broken = false
            open()
        } else if (fromMillis != chosenMillis) {
            chosenMillis = fromMillis
            if (prepared) rewind()
        }
    }

    /** There is somewhere to draw. */
    fun attach(target: S) = run {
        if (target != surface) {
            free()
            surface = target
            open()
        }
    }

    /** The surface is going. [freed] runs once no player draws on it any more. */
    fun detach(freed: () -> Unit) = run {
        free()
        surface = null
        freed()
    }

    fun setPlaying(on: Boolean) = run {
        wanted = on
        follow()
    }

    fun setSeen(on: Boolean) = run {
        seen = on
        follow()
    }

    /** Frees the player and forgets the file. The next [show] makes a new one. */
    fun release() = run {
        free()
        file = null
    }

    private fun run(task: () -> Unit) = worker.execute(task)

    private fun open() {
        val source = file ?: return
        val target = surface ?: return
        if (engine != null || broken) return
        guarded {
            val next = engines(target)
            engine = next
            next.open(source, Events(next))
        }
    }

    private fun rewind() {
        val player = engine ?: return
        guarded {
            player.seek(loopStartMillis(chosenMillis, durationMillis))
            follow()
        }
    }

    private fun follow() {
        val player = engine?.takeIf { prepared } ?: return
        val run = wanted && seen
        if (run == running) return
        guarded {
            if (run) player.start() else player.pause()
            running = run
        }
    }

    private fun free() {
        val old = engine ?: return
        engine = null
        prepared = false
        running = false
        durationMillis = 0
        // A player that fails while being freed is gone all the same.
        runCatching { old.release() }
    }

    private fun fail() {
        broken = true
        free()
        onFailure()
    }

    // Players report a damaged file, a lost surface or a wrong moment with unchecked exceptions
    // of several kinds. Every one of them means that the still picture stays.
    @Suppress("TooGenericExceptionCaught")
    private inline fun guarded(action: () -> Unit) {
        try {
            action()
        } catch (_: Exception) {
            fail()
        }
    }

    /** What one player reports. A player that has been freed is no longer listened to. */
    private inner class Events(private val from: VideoEngine) : VideoEngine.Listener {
        private val current get() = engine === from

        override fun prepared(durationMillis: Long) {
            if (!current) return
            this@VideoLoop.durationMillis = durationMillis
            prepared = true
            rewind()
        }

        override fun completed() {
            if (!current) return
            running = false
            rewind()
        }

        override fun failed() {
            if (current) fail()
        }
    }
}
