package dev.smartdialer.engine.summary

import dev.smartdialer.domain.assistant.Reply
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JevScreeningRankerTest {
    @Test
    fun ranksRepliesByJevProbabilityAndFlagsSpam() {
        val ranked = JevScreeningReplyRanker.rankRepliesFromScores(
            floatArrayOf(
                0.85f, // spam
                0.20f, // WhoIsThis
                0.10f, // IsItUrgent
                0.35f, // TellMeMore
                0.05f, // OneMoment
                0.40f, // CallYouBack
                0.70f, // LeaveMessage
            ),
        )
        assertTrue(ranked.likelySpam)
        assertEquals(Reply.LeaveMessage, ranked.ordered.first())

        val urgentRanked = JevScreeningReplyRanker.rankRepliesFromScores(
            floatArrayOf(
                0.05f, // spam
                0.15f, // WhoIsThis
                0.92f, // IsItUrgent
                0.40f, // TellMeMore
                0.88f, // OneMoment
                0.10f, // CallYouBack
                0.20f, // LeaveMessage
            ),
        )
        assertFalse(urgentRanked.likelySpam)
        assertEquals(listOf(Reply.IsItUrgent, Reply.OneMoment), urgentRanked.ordered.take(2))
    }
}
