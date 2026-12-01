package dev.smartdialer.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What is posted for missed calls: current counts, nothing lost, and no faster than Android takes. */
class MissedCallNotificationsTest {
    private fun callers(rows: List<MissedRow>) =
        missedCallers(rows, MissedAlert.Show(rows.size, rows.firstOrNull()?.number), now = 999)

    /** [count] callers with one call each, the newest first. */
    private fun many(count: Int) = (count downTo 1).map { MissedRow(it.toLong(), "55501%02d".format(it), it * 10L) }

    private fun up(posted: List<MissedCaller>) = posted.associate { it.tag to ShownMissed(it.count, it.time) }

    @Test
    fun aSecondMissOfOneCallerPostsOnlyThatCallerWithTheNewCount() {
        val before = listOf(MissedRow(2, "5550196", 200), MissedRow(1, "5550195", 100))
        val shown = up(missedPlan(callers(before)))
        val after = listOf(MissedRow(3, "5550195", 300)) + before

        val posts = missedPosts(missedPlan(callers(after)), shown)

        assertEquals(listOf(MissedCaller("5550195", 2, listOf(3L, 1L), 300)), posts)
    }

    @Test
    fun whatIsAlreadyUpIsNotPostedAgain() {
        val planned = missedPlan(callers(many(12)))
        assertTrue(missedPosts(planned, up(planned)).isEmpty())
        // The newest is posted last, so that it ends up on top.
        assertEquals(planned.reversed(), missedPosts(planned, emptyMap()))
    }

    @Test
    fun callersThereIsNoRoomForAreCountedAndNoRowIsLost() {
        val rows = many(32)

        val planned = missedPlan(callers(rows))

        assertEquals(MOST_CALLERS, planned.size)
        val others = planned.last()
        assertTrue(others.others)
        assertEquals(32 - (MOST_CALLERS - 1), others.count)
        assertEquals(rows.map { it.id }.toSet(), planned.flatMap { it.ids }.toSet())
        assertEquals(planned.size, planned.map { it.tag }.toSet().size)
        // Exactly the limit needs no such notification.
        assertTrue(missedPlan(callers(many(MOST_CALLERS))).none { it.others })
    }

    @Test
    fun aNotificationTheCallerNoLongerHasIsTakenDown() {
        val rows = many(MOST_CALLERS + 1)
        // The two oldest now count together.
        assertEquals(listOf("5550101", "5550102"), finishedTags(listOf("5550101", "5550102", "others"), rows))
        assertEquals(listOf("others"), finishedTags(listOf("5550101", "others"), many(2)))
    }

    @Test
    fun aSwipedNotificationComesBackAsTheCallerStandsNow() {
        val swiped = MissedCaller("5550195", 1, listOf(1L), 100)
        val unseen = listOf(MissedRow(2, "5550195", 200), MissedRow(1, "5550195", 100))

        assertEquals(MissedCaller("5550195", 2, listOf(2L, 1L), 200), missedAgain(swiped, unseen))
        // Seen elsewhere meanwhile.
        assertNull(missedAgain(swiped, emptyList()))
        // With no call log to check, what was swiped.
        assertEquals(swiped, missedAgain(swiped, null))
    }

    @Test
    fun aSwipedCallerWhoNowHasNoRoomIsCountedAmongTheOthers() {
        val rows = many(MOST_CALLERS + 3)
        val oldest = MissedCaller("5550101", 1, listOf(1L), 10)

        assertEquals(true, missedAgain(oldest, rows)?.others)
    }

    @Test
    fun postsAreKeptApart() {
        var now = 1_000L
        val slept = mutableListOf<Long>()
        val pacer = PostPacer(250, { now }) {
            slept += it
            now += it
        }

        pacer.awaitTurn()
        pacer.awaitTurn()
        now += 100
        pacer.awaitTurn()
        now += 400
        pacer.awaitTurn()

        assertEquals(listOf(250L, 150L), slept)
        // Under the five a second that Android takes from an app.
        assertTrue(1_000 / POST_GAP_MILLIS < 5)
    }
}
