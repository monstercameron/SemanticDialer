package dev.smartdialer.phone

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Routing of calls, with fakes only: nothing here dials, and the "emergency" number is an invented
 * one from the range reserved for fiction.
 */
class OutgoingCallsTest {
    private val pretendEmergency = "5550199"
    private val ordinary = "5550134"

    private class FakeSystem(
        var block: CallBlocker? = null,
        var accepts: Boolean = true,
        var hasSystemDialer: Boolean = true,
    ) : CallSystem {
        val log = mutableListOf<String>()

        override fun blocker() = block

        override fun place(number: String): Boolean {
            log += "place $number"
            return accepts
        }

        override fun openSystemDialer(number: String): Boolean {
            log += "system $number"
            return hasSystemDialer
        }
    }

    private val emergency = EmergencyNumbers { it == pretendEmergency }

    private fun dial(system: FakeSystem, number: String, check: EmergencyNumbers = emergency) =
        OutgoingCalls(system, check).dial(number)

    @Test
    fun anAllowedCallIsPlacedExactlyAsTyped() {
        val system = FakeSystem()
        assertEquals(DialOutcome.Placed, dial(system, "*21*5550134#"))
        assertEquals(listOf("place *21*5550134#"), system.log)
    }

    @Test
    fun anAllowedCallWaitsForNoCheck() {
        val system = FakeSystem()
        var asked = false
        val outcome = dial(system, pretendEmergency) {
            asked = true
            true
        }
        assertEquals(DialOutcome.Placed, outcome)
        assertEquals(false, asked)
        assertEquals(listOf("place $pretendEmergency"), system.log)
    }

    @Test
    fun anOrdinaryNumberIsAPreviewWhenCallsAreNotAllowed() {
        for (blocker in CallBlocker.entries) {
            val system = FakeSystem(block = blocker)
            assertEquals(DialOutcome.Preview(blocker), dial(system, ordinary))
            assertEquals(emptyList<String>(), system.log)
        }
    }

    @Test
    fun anEmergencyNumberGoesToTheSystemDialerWhenCallsAreNotAllowed() {
        for (blocker in CallBlocker.entries) {
            val system = FakeSystem(block = blocker)
            assertEquals(DialOutcome.SystemDialer, dial(system, pretendEmergency))
            assertEquals(listOf("system $pretendEmergency"), system.log)
        }
    }

    @Test
    fun aRefusedEmergencyCallGoesToTheSystemDialer() {
        val system = FakeSystem(accepts = false)
        assertEquals(DialOutcome.SystemDialer, dial(system, pretendEmergency))
        assertEquals(listOf("place $pretendEmergency", "system $pretendEmergency"), system.log)
    }

    @Test
    fun aRefusedOrdinaryCallIsReportedAndGoesNowhereElse() {
        val system = FakeSystem(accepts = false)
        assertEquals(DialOutcome.Failed, dial(system, ordinary))
        assertEquals(listOf("place $ordinary"), system.log)
    }

    @Test
    fun aNumberThePhoneCannotJudgeIsNeverAPreview() {
        val system = FakeSystem(block = CallBlocker.NotDefaultDialer)
        val outcome = dial(system, ordinary) { throw IllegalStateException("no telephony") }
        assertEquals(DialOutcome.SystemDialer, outcome)
    }

    @Test
    fun anEmergencyNumberWithNowhereToGoIsReportedAsFailed() {
        val system = FakeSystem(block = CallBlocker.NoPhonePermission, hasSystemDialer = false)
        assertEquals(DialOutcome.Failed, dial(system, pretendEmergency))
    }

    @Test
    fun nothingIsDialedWithoutANumber() {
        val system = FakeSystem()
        assertEquals(DialOutcome.Failed, dial(system, ""))
        assertEquals(emptyList<String>(), system.log)
    }

    @Test
    fun voicemailIsCalledWhenItsNumberIsSet() {
        val numbers = mapOf("a" to "5550100", "b" to null)
        assertEquals(VoicemailStep.Call, voicemailStep("a", listOf("a", "b"), numbers::get))
        // With the SIM still to be chosen, one number is enough to try.
        assertEquals(VoicemailStep.Call, voicemailStep(null, listOf("a", "b"), numbers::get))
        assertEquals(VoicemailStep.Call, voicemailStep(null, emptyList<String>(), numbers::get))
    }

    @Test
    fun voicemailWithoutANumberOpensItsSetting() {
        val none = { _: String -> "" }
        assertEquals(VoicemailStep.SetUp("a"), voicemailStep("a", listOf("a"), none))
        assertEquals(VoicemailStep.SetUp<String>(null), voicemailStep(null, listOf("a", "b"), none))
    }
}
