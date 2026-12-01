package dev.smartdialer.domain.telecom

import dev.smartdialer.model.CallDirection
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.RttLine
import dev.smartdialer.model.RttSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class RttTextTest {
    private fun typed(vararg chunks: Pair<Boolean, String>) =
        chunks.fold(emptyList<RttLine>()) { lines, (mine, chunk) -> appendRtt(lines, mine, chunk) }

    private fun texts(lines: List<RttLine>) = lines.map { Triple(it.mine, it.text, it.open) }

    @Test
    fun anEditSendsErasesForWhatWentAndThenWhatCame() {
        assertEquals("o", rttEdit("hell", "hello"))
        assertEquals("\b", rttEdit("hello", "hell"))
        // A correction in the middle takes back everything after it.
        assertEquals("\b\bhe", rttEdit("teh", "the"))
        assertEquals("", rttEdit("same", "same"))
    }

    @Test
    fun oneEraseTakesOneWholeCharacterEvenOfTwoHalves() {
        val smile = "😀"
        val grin = "😁"
        assertEquals("\b", rttEdit("a$smile", "a"))
        assertEquals("\b$grin", rttEdit(smile, grin))
        assertEquals(listOf("a"), typed(false to "a$smile", false to "\b").map { it.text })
    }

    @Test
    fun theOtherSidesCopyMatchesWhatWasTyped() {
        val steps = listOf("", "H", "Helo", "Hello", "Hello wrold", "Hello world", "Hi", "")
        var theirs = emptyList<RttLine>()
        steps.zipWithNext { before, after ->
            theirs = appendRtt(theirs, false, rttEdit(before, after))
            assertEquals(after, theirs.lastOrNull()?.text.orEmpty())
        }
    }

    @Test
    fun linesEndAtEveryKindOfBreakAndEachSideKeepsItsOwnOpenLine() {
        val lines = typed(false to "one\r\ntw", true to "mine", false to "o ", false to "\n\n", true to " too")
        assertEquals(
            listOf(Triple(false, "one", false), Triple(false, "two", false), Triple(true, "mine too", true)),
            texts(lines),
        )
        assertEquals(lines.size, lines.map { it.id }.toSet().size)
    }

    @Test
    fun erasingPastTheStartOfALineGoesOnInTheOneBefore() {
        assertEquals(listOf(Triple(false, "ab", true)), texts(typed(false to "ab\n", false to "\b")))
        assertEquals(listOf(Triple(false, "a", true)), texts(typed(false to "ab\nc", false to "\b\b\b")))
        // Never into the other side's line.
        assertEquals(listOf(Triple(true, "mine", true)), texts(typed(true to "mine", false to "\b\b")))
    }

    @Test
    fun controlCharactersAreNotShown() {
        assertEquals(listOf("ok"), typed(false to "﻿o\u0007\u001Bk\u0000").map { it.text })
    }

    @Test
    fun aFloodIsCutToTheMostKept() {
        val long = typed(false to "x".repeat(RTT_LONGEST_LINE + 5))
        assertEquals(listOf(RTT_LONGEST_LINE, 5), long.map { it.text.length })
        val many = typed(false to "a\n".repeat(RTT_MOST_LINES + 10))
        assertEquals(RTT_MOST_LINES, many.size)
    }

    private val id = CallId("a")

    private fun refusal(action: CallAction, rtt: RttSession, state: CallState = CallState.Active) = refusalFor(
        action,
        id,
        listOf(PhoneCall(id, Party.Hidden, state, CallDirection.Incoming)),
        rtt = rtt,
    )

    @Test
    fun textIsAskedForOnlyWhereTheFlagsAllowIt() {
        assertEquals(ActionRefusal.NotSupported, refusal(CallAction.RequestRtt, RttSession()))
        assertNull(refusal(CallAction.RequestRtt, RttSession(canRequest = true)))
        for (state in listOf(CallState.Ringing, CallState.Holding, CallState.Dialing)) {
            assertEquals(
                ActionRefusal.WrongState,
                refusal(CallAction.RequestRtt, RttSession(canRequest = true), state),
            )
        }
        assertEquals(
            ActionRefusal.WrongState,
            refusal(CallAction.RequestRtt, RttSession(canRequest = true, asking = true)),
        )
    }

    @Test
    fun answeringStoppingAndTypingNeedSomethingToActOn() {
        val accept = CallAction.AnswerRttRequest(true)
        assertEquals(ActionRefusal.WrongState, refusal(accept, RttSession()))
        assertNull(refusal(accept, RttSession(request = 4)))
        assertEquals(ActionRefusal.WrongState, refusal(CallAction.StopRtt, RttSession()))
        assertEquals(ActionRefusal.NotSupported, refusal(CallAction.StopRtt, RttSession(active = true)))
        assertNull(refusal(CallAction.StopRtt, RttSession(active = true, canStop = true)))
        assertEquals(ActionRefusal.WrongState, refusal(CallAction.TypeRtt("a"), RttSession()))
        assertEquals(ActionRefusal.InvalidInput, refusal(CallAction.TypeRtt(""), RttSession(active = true)))
        assertNull(refusal(CallAction.TypeRtt("a"), RttSession(active = true)))
    }

    @Test
    fun whatIsTypedIsNeverPrinted() {
        val secret = "pin 4321"
        assertFalse(CallAction.TypeRtt(secret).toString().contains(secret))
        assertFalse(RttSession(lines = typed(false to secret)).toString().contains(secret))
    }
}
