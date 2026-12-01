package dev.smartdialer.phone

import org.junit.Assert.assertEquals
import org.junit.Test

/** What the voicemail key does. Placing calls is tested with core:domain's router. */
class OutgoingCallsTest {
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
