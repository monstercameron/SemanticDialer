package dev.smartdialer.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BroadcastHandoffTest {
    @Test
    fun theBroadcastEndsOnceWhicheverEndComesFirst() {
        var ended = 0
        val handoff = BroadcastHandoff { ended++ }
        // Time is up while the work is still queued behind others.
        handoff.end()
        // The work finishes later.
        handoff.end()
        assertEquals(1, ended)
    }

    @Test
    fun theGiveUpTimeIsWellInsideAndroidsLimitButShorterThanAFullBurst() {
        assertTrue(BROADCAST_GIVE_UP_MILLIS < 10_000L)
        assertTrue(20 * POST_GAP_MILLIS > 4_000L)
    }
}
