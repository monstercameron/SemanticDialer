package dev.smartdialer.assistant

import dev.smartdialer.domain.labels.SummaryLabels
import dev.smartdialer.domain.voicemail.SavedVoicemailSummary
import dev.smartdialer.domain.voicemail.VoicemailTodo
import dev.smartdialer.model.CallId
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.MessageOrigin
import dev.smartdialer.model.NextStep
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.SavedCall
import dev.smartdialer.model.StepId
import dev.smartdialer.model.SummaryLabel
import dev.smartdialer.model.VoiceMessage
import dev.smartdialer.testing.data.FakeRepositories
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

class SmartDialerAppFunctionsTest {
    private class FakeLabels(
        calls: Map<CallId, Set<SummaryLabel>> = emptyMap(),
        messages: Map<MessageId, Set<SummaryLabel>> = emptyMap(),
    ) : SummaryLabels {
        override val callLabels: StateFlow<Map<CallId, Set<SummaryLabel>>> = MutableStateFlow(calls)
        override val messageLabels: StateFlow<Map<MessageId, Set<SummaryLabel>>> = MutableStateFlow(messages)
        override fun setCallLabels(call: CallId, labels: Set<SummaryLabel>) = Unit
        override fun setMessageLabels(message: MessageId, labels: Set<SummaryLabel>) = Unit
    }

    @Test
    fun actionableRemindersIncludesUrgentAndOpenTodosAndExcludesSpam() = runTest {
        val repos = FakeRepositories()
        val now = Instant.parse("2026-12-02T15:00:00Z")
        val clinicVm = MessageId("vm:clinic")
        val spamVm = MessageId("vm:spam")
        repos.messages.put(
            VoiceMessage(
                id = clinicVm,
                party = Party.Known(PhoneNumber("+15551234567")),
                receivedAt = now,
                duration = Duration.ofSeconds(30),
                origin = MessageOrigin.CarrierVoicemail,
                transcript = "Please confirm your lab appointment before 4pm.",
            ),
        )
        repos.messages.put(
            VoiceMessage(
                id = spamVm,
                party = Party.Known(PhoneNumber("+15559990000")),
                receivedAt = now.minusSeconds(60),
                duration = Duration.ofSeconds(20),
                origin = MessageOrigin.CarrierVoicemail,
                transcript = "URGENT car warranty expiring today!",
            ),
        )

        val callId = CallId("call:1")
        repos.notes.create(callId, SavedCall(Party.Known(PhoneNumber("+15552223333")), now, Duration.ofMinutes(3), name = "Dr. Patel"))
        repos.notes.apply(
            callId,
            dev.smartdialer.domain.data.NotesEdit.SetGeneratedSummary(
                listOf("Bring insurance card to Friday visit"),
                listOf(NextStep(StepId("s1"), "Bring insurance card")),
            ),
        )

        val vmSummaries = MutableStateFlow(
            mapOf(
                clinicVm to SavedVoicemailSummary(
                    clinicVm,
                    listOf("Clinic needs lab confirmation before 4pm"),
                    listOf(VoicemailTodo("Call clinic back", done = false)),
                ),
                spamVm to SavedVoicemailSummary(
                    spamVm,
                    listOf("Car warranty pitch"),
                    listOf(VoicemailTodo("Call warranty scammer", done = false)),
                ),
            ),
        )
        val labels = FakeLabels(
            calls = mapOf(callId to setOf(SummaryLabel.Appointment)),
            messages = mapOf(
                clinicVm to setOf(SummaryLabel.Urgent, SummaryLabel.FollowUp),
                spamVm to setOf(SummaryLabel.Spam),
            ),
        )
        val bridge = SmartDialerAssistantBridge(
            messages = repos.messages,
            notes = repos.notes,
            transcripts = repos.transcripts,
            voicemailSummaries = vmSummaries,
            labels = labels,
            openTarget = { _, _ -> true },
        )

        val remindersJson = bridge.getActionableReminders(limit = 20)
        assertTrue(remindersJson.contains("Call clinic back"))
        assertTrue(remindersJson.contains("Bring insurance card"))
        assertFalse(remindersJson.contains("warranty"))

        val urgentOnly = bridge.listVoicemails(limit = 20, label = "urgent", unreadOnly = null)
        assertTrue(urgentOnly.contains("vm:clinic"))
        assertFalse(urgentOnly.contains("vm:spam"))

        val drPatel = bridge.listRecordings(limit = 20, query = "Patel", label = "appointment")
        assertTrue(drPatel.contains("Dr. Patel"))
        assertTrue(drPatel.contains("Bring insurance card"))
    }
}
