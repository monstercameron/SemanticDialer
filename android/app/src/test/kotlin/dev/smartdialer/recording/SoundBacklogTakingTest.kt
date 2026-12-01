package dev.smartdialer.recording

import dev.smartdialer.domain.recording.AudioSide
import dev.smartdialer.domain.recording.CallAudioChunk
import dev.smartdialer.domain.speech.SoundBacklog
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration

@OptIn(ExperimentalCoroutinesApi::class)
class SoundBacklogTakingTest {
    private fun tenth() = CallAudioChunk(ByteArray(3_200), 16_000, side = AudioSide.Them)

    @Test
    fun aTakerToldToLeaveLeavesTheSoundForTheNextOne() = runTest {
        val backlog = SoundBacklog()
        backlog.listen()
        backlog.offer(tenth())
        val first = backlog.take()
        assertEquals(Duration.ZERO, first?.at)

        var leave = false
        val waiting = async { backlog.take { leave } }
        runCurrent()
        leave = true
        backlog.wake()
        runCurrent()
        assertNull(waiting.await())

        // Sound that comes afterwards, and sound that was already waiting, go to the next taker.
        backlog.offer(tenth())
        assertEquals(Duration.ofMillis(100), backlog.take()?.at)
        backlog.offer(tenth())
        assertNull(backlog.take { true })
        assertEquals(Duration.ofMillis(200), backlog.take()?.at)
    }

    @Test
    fun itIsDrainedOnlyOnceClosedAndEverythingIsTaken() = runTest {
        val backlog = SoundBacklog()
        backlog.listen()
        backlog.offer(tenth())
        assertFalse(backlog.drained)
        backlog.close()
        assertFalse(backlog.drained)
        backlog.take()
        assertTrue(backlog.drained)
        assertNull(backlog.take())
    }
}
