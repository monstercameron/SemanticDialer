package dev.smartdialer.domain.voicemail

import dev.smartdialer.model.MessageId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoicemailStateTest {
    private fun source(setup: VoicemailSetup, vararg problems: VoicemailProblem, settings: String? = null) =
        VoicemailSource("carrier.vvm", null, setup, problems.toSet(), settings)

    @Test
    fun noSourceAndNoMessagesIsNeverCalledWorking() {
        val state = voicemailState(emptyList(), hasMessages = false)
        assertEquals(VoicemailState.NoSource, state)
        assertTrue(state.mayMissMessages)
    }

    @Test
    fun messagesWithoutAReportAreUnconfirmed() {
        val state = voicemailState(emptyList(), hasMessages = true)
        assertEquals(VoicemailState.Unconfirmed, state)
        assertTrue(state.mayMissMessages)
    }

    @Test
    fun everyUnreadyStateStaysUnreadyWithOrWithoutMessages() {
        VoicemailSetup.entries.filter { it != VoicemailSetup.Ready }.forEach { setup ->
            listOf(false, true).forEach { messages ->
                val state = voicemailState(listOf(source(setup)), messages)
                assertEquals(VoicemailState.NotWorking(setup), state)
                assertTrue(state.mayMissMessages)
            }
        }
    }

    @Test
    fun theMostHopefulSourceAndItsSettingsAreShown() {
        val sources = listOf(
            source(VoicemailSetup.TurnedOff, settings = "off:"),
            source(VoicemailSetup.CanBeSetUp, settings = "setup:"),
        )
        assertEquals(
            VoicemailState.NotWorking(VoicemailSetup.CanBeSetUp, "setup:"),
            voicemailState(sources, hasMessages = false),
        )
    }

    @Test
    fun onlyWorkingSourcesGiveProblems() {
        val sources = listOf(
            source(VoicemailSetup.Ready, VoicemailProblem.MailboxFull),
            source(VoicemailSetup.Failed, VoicemailProblem.ServerError),
        )
        val state = voicemailState(sources, hasMessages = false)
        assertEquals(VoicemailState.Ready(setOf(VoicemailProblem.MailboxFull)), state)
        assertFalse(state.mayMissMessages)
        // The other SIM still needs the call button.
        assertTrue(VoicemailInbox(state, sources = sources).callVoicemailInstead)
        assertFalse(VoicemailInbox(state, sources = sources.take(1)).callVoicemailInstead)
    }

    @Test
    fun problemsThatHideMessagesPutCallingForward() {
        VoicemailProblem.entries.forEach {
            assertEquals(it != VoicemailProblem.MailboxFull, VoicemailState.Ready(setOf(it)).mayMissMessages)
        }
        assertFalse(VoicemailState.Ready().mayMissMessages)
        assertTrue(VoicemailState.Blocked(VoicemailBlock.NotDefaultPhoneApp).mayMissMessages)
    }

    @Test
    fun idsOfOtherMessagesAreNotVoicemail() {
        assertEquals(7L, voicemailId(7).voicemailRow)
        listOf("7", "voicemail:", "voicemail:x", "sample:voicemail:7").forEach {
            assertNull(it, MessageId(it).voicemailRow)
        }
    }
}
