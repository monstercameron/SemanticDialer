package dev.smartdialer.feature.portraits

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.io.File
import java.util.concurrent.Executor

/** The life of a looping video's player: when it exists, runs and is freed. */
class VideoLoopTest {
    private val log = mutableListOf<String>()
    private val players = mutableListOf<FakeEngine>()
    private var openFails = false
    private var failures = 0
    private val video = File("one.mp4")

    private inner class FakeEngine(private val surface: String) : VideoEngine {
        lateinit var listener: VideoEngine.Listener
        private val name = "player${players.size + 1}"

        override fun open(file: File, listener: VideoEngine.Listener) {
            this.listener = listener
            log += "$name open ${file.name} on $surface"
            check(!openFails) { "unreadable" }
        }

        override fun seek(millis: Long) {
            log += "$name seek $millis"
        }

        override fun start() {
            log += "$name start"
        }

        override fun pause() {
            log += "$name pause"
        }

        override fun release() {
            log += "$name release"
        }
    }

    /** Runs each task at once, as the worker thread would in its turn. */
    private val loop = VideoLoop<String>(
        engines = { surface -> FakeEngine(surface).also(players::add) },
        worker = Executor { it.run() },
        onFailure = { failures++ },
    )

    private fun playing(from: Long = 2_000) {
        loop.setPlaying(true)
        loop.show(video, from)
        loop.attach("surface")
        players.last().listener.prepared(10_000)
    }

    @Test
    fun `no player exists until there are both a file and a surface`() {
        loop.show(video, 0)
        assertEquals(emptyList<String>(), log)

        loop.attach("surface")

        assertEquals(listOf("player1 open one.mp4 on surface"), log)
    }

    @Test
    fun `it starts at the chosen moment and returns there at the end`() {
        playing()
        assertEquals(listOf("player1 seek 2000", "player1 start"), log.drop(1))
        log.clear()

        players.last().listener.completed()

        assertEquals(listOf("player1 seek 2000", "player1 start"), log)
    }

    @Test
    fun `it runs only while wanted and seen`() {
        playing()
        log.clear()

        loop.setSeen(false)
        loop.setSeen(true)
        loop.setPlaying(false)
        loop.setSeen(true)
        loop.setPlaying(true)

        assertEquals(listOf("player1 pause", "player1 start", "player1 pause", "player1 start"), log)
    }

    @Test
    fun `a paused video is placed at its moment but not started`() {
        loop.show(video, 1_000)
        loop.attach("surface")
        players.last().listener.prepared(10_000)

        assertEquals(listOf("player1 seek 1000"), log.drop(1))
    }

    @Test
    fun `a surface that goes frees the player before the surface`() {
        playing()
        log.clear()

        loop.detach { log += "surface freed" }

        assertEquals(listOf("player1 release", "surface freed"), log)
        loop.attach("another")
        assertEquals("player2 open one.mp4 on another", log.last())
    }

    @Test
    fun `release frees the player and forgets the file`() {
        playing()
        log.clear()

        loop.release()
        loop.release()
        loop.detach { }
        loop.attach("surface")

        assertEquals(listOf("player1 release"), log)
    }

    @Test
    fun `a freed player is no longer listened to`() {
        playing()
        val old = players.last().listener
        loop.release()
        log.clear()

        old.prepared(10_000)
        old.completed()
        old.failed()

        assertEquals(emptyList<String>(), log)
        assertEquals(0, failures)
    }

    @Test
    fun `a file that cannot be opened is given up and said once`() {
        openFails = true

        loop.show(video, 0)
        loop.attach("surface")
        loop.attach("another")
        loop.show(video, 500)

        assertEquals(1, failures)
        assertEquals(1, players.size)
        assertEquals("player1 release", log.last())
    }

    @Test
    fun `a player that fails later is freed`() {
        playing()

        players.last().listener.failed()

        assertEquals("player1 release", log.last())
        assertEquals(1, failures)
    }

    @Test
    fun `another file gets a new player`() {
        playing()

        loop.show(File("two.mp4"), 0)

        assertEquals(listOf("player1 release", "player2 open two.mp4 on surface"), log.takeLast(2))
    }

    @Test
    fun `a later moment is sought on the same player`() {
        playing()

        loop.show(video, 4_000)

        assertEquals(1, players.size)
        assertEquals("player1 seek 4000", log.last())
    }

    @Test
    fun `a moment beyond the end leaves something to loop`() {
        assertEquals(9_500, loopStartMillis(60_000, 10_000))
        assertEquals(0, loopStartMillis(60_000, 300))
        assertEquals(3_000, loopStartMillis(3_000, 10_000))
        assertNotEquals(-1, loopStartMillis(-1, 10_000))
        assertEquals(3_000, loopStartMillis(3_000, -1))
    }
}
