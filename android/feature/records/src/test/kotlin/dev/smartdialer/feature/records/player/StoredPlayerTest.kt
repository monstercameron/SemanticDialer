package dev.smartdialer.feature.records.player

import dev.smartdialer.feature.records.seconds
import dev.smartdialer.model.FileRef
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Duration

@OptIn(ExperimentalCoroutinesApi::class)
class StoredPlayerTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val engines = mutableListOf<FakeEngine>()
    private val focus = FakeFocus()
    private val audio = FileRef("call.m4a")

    private fun TestScope.player(found: File? = File("call.m4a")): StoredPlayer {
        val player = StoredPlayer(backgroundScope, { found }, focus) { FakeEngine().also(engines::add) }
        player.load(audio, seconds(60))
        return player
    }

    private val engine get() = engines.last()

    @Test
    fun playingOpensTheFileAndStartsWhenItIsReady() = runTest {
        val player = player()
        player.seekTo(seconds(5))
        player.setSpeed(1.5f)

        player.play()
        assertTrue(player.state.value.playing)
        assertNull(engine.startedAt)
        engine.ready(seconds(61))

        assertEquals(1.5f, engine.startedAt)
        assertEquals(seconds(5), engine.position)
        assertEquals(seconds(61), player.state.value.duration)
        engine.position = seconds(8)
        advanceTimeBy(TICK_MILLIS + 1)
        assertEquals(seconds(8), player.state.value.position)
    }

    @Test
    fun theSpeedIsGivenToTheEngineOnlyWhilePlaying() = runTest {
        val player = player()
        player.play()
        engine.ready()
        player.pause()

        player.setSpeed(2f)
        assertNull(engine.speedSet)
        player.play()
        assertEquals(2f, engine.startedAt)
        player.setSpeed(1f)

        assertEquals(1f, engine.speedSet)
    }

    @Test
    fun pausingGivesUpTheSoundAndKeepsThePlace() = runTest {
        val player = player()
        player.play()
        engine.ready()
        engine.position = seconds(12)

        player.pause()

        assertFalse(player.state.value.playing)
        assertTrue(engine.paused)
        assertEquals(seconds(12), player.state.value.position)
        assertFalse(focus.held)
    }

    @Test
    fun losingTheSoundPauses() = runTest {
        val player = player()
        player.play()
        engine.ready()

        focus.lose()

        assertFalse(player.state.value.playing)
        assertTrue(engine.paused)
    }

    @Test
    fun refusedSoundIsSaidAndNothingIsOpened() = runTest {
        focus.granted = false
        val player = player()

        player.play()

        assertEquals(PlaybackProblem.Busy, player.state.value.problem)
        assertTrue(engines.isEmpty())
    }

    @Test
    fun aMissingFileOrADecodingErrorIsSaid() = runTest {
        val missing = player(found = null)
        missing.play()
        assertEquals(PlaybackProblem.Unreadable, missing.state.value.problem)

        val broken = player()
        broken.play()
        engine.listener?.onFailed()

        assertEquals(PlaybackProblem.Unreadable, broken.state.value.problem)
        assertFalse(broken.state.value.playing)
        assertTrue(engine.released)
        assertFalse(focus.held)
    }

    @Test
    fun theEndStopsAndPlayingAgainStartsOver() = runTest {
        val player = player()
        player.play()
        engine.ready()

        engine.listener?.onFinished()
        assertFalse(player.state.value.playing)
        assertEquals(seconds(60), player.state.value.position)
        player.play()

        assertEquals(Duration.ZERO, engine.position)
        assertTrue(player.state.value.playing)
    }

    @Test
    fun releasingKeepsThePlaceAndPlayingOpensAgain() = runTest {
        val player = player()
        player.play()
        engine.ready()
        engine.position = seconds(20)

        player.release()
        assertTrue(engine.released)
        player.play()
        engine.ready()

        assertEquals(2, engines.size)
        assertEquals(seconds(20), engine.position)
    }

    @Test
    fun aReleasedFileThatBecomesReadyLateIsIgnored() = runTest {
        val player = player()
        player.play()
        val first = engine
        player.release()

        first.ready()

        assertNull(first.startedAt)
        assertFalse(player.state.value.playing)
    }

    @Test
    fun skippingStaysInsideTheAudio() = runTest {
        val player = player()

        player.skip(SKIP.negated())
        assertEquals(Duration.ZERO, player.state.value.position)
        player.skip(SKIP)
        assertEquals(seconds(10), player.state.value.position)
        player.nextSpeed()
        assertEquals(1.5f, player.state.value.speed)
    }

    @Test
    fun onlyFilesInsideTheAppFolderAreOpened() {
        val inside = folder.newFolder("app")
        val file = File(inside, "audio.m4a").apply { writeText("x") }
        File(folder.root, "secret").writeText("x")
        val files = AppAudioFiles(inside)

        assertEquals(file.canonicalFile, files.find(FileRef("audio.m4a")))
        assertNull(files.find(FileRef("../secret")))
        assertNull(files.find(FileRef("missing")))
        assertNull(files.find(FileRef("")))
    }

    private class FakeEngine : AudioEngine {
        var listener: AudioEngine.Listener? = null
        var startedAt: Float? = null
        var speedSet: Float? = null
        var paused = false
        var released = false
        override var position: Duration = Duration.ZERO

        fun ready(duration: Duration = seconds(60)) = checkNotNull(listener).onReady(duration)

        override fun open(file: File, listener: AudioEngine.Listener) {
            this.listener = listener
        }

        override fun start(speed: Float) {
            startedAt = speed
            paused = false
        }

        override fun pause() {
            paused = true
        }

        override fun seekTo(position: Duration) {
            this.position = position
        }

        override fun setSpeed(speed: Float) {
            speedSet = speed
        }

        override fun release() {
            released = true
        }
    }

    private class FakeFocus : AudioFocus {
        var granted = true
        var held = false
        private var lost: () -> Unit = {}

        fun lose() = lost()

        override fun request(onLost: () -> Unit): Boolean {
            held = granted
            lost = onLost
            return granted
        }

        override fun abandon() {
            held = false
        }
    }
}
