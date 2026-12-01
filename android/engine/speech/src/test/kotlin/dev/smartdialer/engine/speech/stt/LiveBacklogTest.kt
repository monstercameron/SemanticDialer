@file:OptIn(ExperimentalCoroutinesApi::class)

package dev.smartdialer.engine.speech.stt

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class LiveBacklogTest {
    private fun sound(value: Float, size: Int) = FloatArray(size) { value }

    @Test
    fun givesPiecesInOrderThenEnds() = runTest {
        val backlog = LiveBacklog(100)
        backlog.offer(sound(1f, 40))
        backlog.offer(FloatArray(0))
        backlog.offer(sound(2f, 40))
        backlog.end()

        assertEquals(1f, backlog.take()?.samples?.first())
        assertEquals(2f, backlog.take()?.samples?.first())
        assertNull(backlog.take())
    }

    @Test
    fun dropsTheOldestSoundAndSaysHowMuch() = runTest {
        val backlog = LiveBacklog(100)
        for (value in 1..5) backlog.offer(sound(value.toFloat(), 40))

        val first = checkNotNull(backlog.take())
        val second = checkNotNull(backlog.take())

        assertEquals(4f, first.samples.first())
        assertEquals(120, first.skippedBefore)
        assertEquals(0, second.skippedBefore)
    }

    @Test
    fun theNewestPieceStaysHoweverLong() = runTest {
        val backlog = LiveBacklog(10)
        backlog.offer(sound(1f, 5))
        backlog.offer(sound(2f, 50))

        val piece = checkNotNull(backlog.take())

        assertEquals(50, piece.samples.size)
        assertEquals(5, piece.skippedBefore)
    }

    @Test
    fun takingWaitsForSound() = runTest {
        val backlog = LiveBacklog(10)
        val taken = async { backlog.take() }
        runCurrent()
        assertFalse(taken.isCompleted)

        backlog.offer(sound(3f, 1))

        assertEquals(3f, taken.await()?.samples?.first())
    }
}
