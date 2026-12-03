package dev.smartdialer.aftercall

import dev.smartdialer.domain.speech.DecisionScores
import dev.smartdialer.domain.speech.LabelDecision
import dev.smartdialer.domain.speech.SummaryClassifier
import dev.smartdialer.domain.speech.isLabelDecisionUncertain
import dev.smartdialer.domain.speech.resolveSummaryLabels
import dev.smartdialer.domain.voicemail.SavedVoicemailSummary
import dev.smartdialer.domain.voicemail.VoicemailTodo
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallNotes
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.Party
import dev.smartdialer.model.SavedCall
import dev.smartdialer.model.SummaryLabel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class SummaryLabelerTest {
    private class MemoryFile : JobFile {
        var text: String? = null
        override fun read(): String? = text
        override fun write(text: String) {
            this.text = text
        }
    }

    @Test
    fun spamIsStrictlyExclusiveAndSuppressesUrgent() {
        val labels = resolveSummaryLabels(
            DecisionScores(spam = 0.80f, urgent = 0.99f, followUp = 0.95f, appointment = 0.90f),
        )
        assertEquals(setOf(SummaryLabel.Spam), labels)
    }

    @Test
    fun nonSpamSupportsMultiLabelAndFallsBackToFyi() {
        val multi = resolveSummaryLabels(
            DecisionScores(
                spam = 0.05f,
                urgent = 0.85f,
                followUp = 0.72f,
                appointment = 0.70f,
                health = 0.88f,
            ),
        )
        assertEquals(
            setOf(SummaryLabel.Urgent, SummaryLabel.FollowUp, SummaryLabel.Appointment, SummaryLabel.Health),
            multi,
        )

        val deliveryOnly = resolveSummaryLabels(
            DecisionScores(spam = 0.02f, urgent = 0.10f, followUp = 0.20f, appointment = 0.15f, delivery = 0.84f),
        )
        assertEquals(setOf(SummaryLabel.Delivery), deliveryOnly)

        val fyi = resolveSummaryLabels(
            DecisionScores(spam = 0.10f, urgent = 0.20f, followUp = 0.30f, appointment = 0.15f),
        )
        assertEquals(setOf(SummaryLabel.Fyi), fyi)
    }

    @Test
    fun labelerRunsImmediatelyOnSummariesAndFiresUrgentNotificationOnce() = runTest {
        val file = MemoryFile()
        val store = SummaryLabelStore(file)
        val vmSummaries = MutableStateFlow<Map<MessageId, SavedVoicemailSummary>>(emptyMap())
        val notesFlow = MutableStateFlow<List<CallNotes>>(emptyList())
        val callActive = MutableStateFlow(false)
        val urgentCalls = mutableListOf<CallId>()
        val urgentMessages = mutableListOf<MessageId>()

        val fakeClassifier = object : SummaryClassifier {
            override fun isInstalled() = true
            override suspend fun classify(summaryText: String): Set<SummaryLabel> = when {
                "warranty" in summaryText.lowercase() -> resolveSummaryLabels(
                    DecisionScores(spam = 0.92f, urgent = 0.95f, followUp = 0.80f, appointment = 0.0f),
                )
                "clinic" in summaryText.lowercase() -> resolveSummaryLabels(
                    DecisionScores(spam = 0.02f, urgent = 0.91f, followUp = 0.84f, appointment = 0.75f),
                )
                else -> setOf(SummaryLabel.Fyi)
            }
        }

        val labeler = SummaryLabeler(
            store = store,
            classifier = { fakeClassifier },
            voicemailSummaries = vmSummaries,
            callNotes = { notesFlow },
            callActive = callActive,
            notifyUrgentCall = { id, _ -> urgentCalls += id },
            notifyUrgentMessage = { id, _ -> urgentMessages += id },
            scope = backgroundScope,
        )
        backgroundScope.launch { labeler.run() }
        runCurrent()

        val spamMsg = MessageId("vm:spam")
        val urgentMsg = MessageId("vm:clinic")
        vmSummaries.value = mapOf(
            spamMsg to SavedVoicemailSummary(spamMsg, listOf("Urgent car warranty notice"), emptyList()),
            urgentMsg to SavedVoicemailSummary(
                urgentMsg,
                listOf("Clinic needs bloodwork before 3pm today"),
                listOf(VoicemailTodo("Call clinic back")),
            ),
        )
        val urgentCall = CallId("call:1")
        notesFlow.value = listOf(
            CallNotes(
                id = urgentCall,
                call = SavedCall(Party.Hidden, Instant.parse("2026-12-02T12:00:00Z"), Duration.ofMinutes(2)),
                summary = listOf("Clinic rescheduled surgery to today"),
            ),
        )
        runCurrent()

        assertEquals(setOf(SummaryLabel.Spam), labeler.messageLabels.value[spamMsg])
        assertEquals(
            setOf(SummaryLabel.Urgent, SummaryLabel.FollowUp, SummaryLabel.Appointment),
            labeler.messageLabels.value[urgentMsg],
        )
        assertEquals(
            setOf(SummaryLabel.Urgent, SummaryLabel.FollowUp, SummaryLabel.Appointment),
            labeler.callLabels.value[urgentCall],
        )
        // Spam NEVER triggers urgent notification; genuine urgent items notify exactly once.
        assertEquals(listOf(urgentMsg), urgentMessages)
        assertEquals(listOf(urgentCall), urgentCalls)

        // Manual override persists and survives reload.
        labeler.setMessageLabels(urgentMsg, setOf(SummaryLabel.FollowUp))
        runCurrent()
        val reloaded = SummaryLabelStore(file)
        assertEquals(setOf(SummaryLabel.FollowUp), reloaded.findMessage(urgentMsg)?.labels)
        assertTrue(reloaded.findMessage(urgentMsg)?.manual == true)
        assertTrue(reloaded.findMessage(urgentMsg)?.urgentNotified == true)
    }

    @Test
    fun uncertainDecisionQueuesGemmaRefinementAndHoldsBackUrgentNotification() = runTest {
        assertTrue(isLabelDecisionUncertain(DecisionScores(spam = 0.42f, urgent = 0.78f, followUp = 0.80f, appointment = 0.05f)))
        assertTrue(!isLabelDecisionUncertain(DecisionScores(spam = 0.02f, urgent = 0.92f, followUp = 0.85f, appointment = 0.05f)))

        val file = MemoryFile()
        val store = SummaryLabelStore(file)
        val vmSummaries = MutableStateFlow<Map<MessageId, SavedVoicemailSummary>>(emptyMap())
        val notesFlow = MutableStateFlow<List<CallNotes>>(emptyList())
        val callActive = MutableStateFlow(false)
        val urgentMessages = mutableListOf<MessageId>()
        val queuedRefinements = mutableListOf<String>()

        val uncertainClassifier = object : SummaryClassifier {
            override fun isInstalled() = true
            override suspend fun classify(summaryText: String): Set<SummaryLabel> = setOf(SummaryLabel.Urgent)
            override suspend fun classifyWithConfidence(
                summaryText: String,
                customLabels: List<dev.smartdialer.model.CustomLabel>,
            ): LabelDecision =
                LabelDecision(labels = setOf(SummaryLabel.Urgent, SummaryLabel.FollowUp), uncertain = true)
        }

        val labeler = SummaryLabeler(
            store = store,
            classifier = { uncertainClassifier },
            voicemailSummaries = vmSummaries,
            callNotes = { notesFlow },
            callActive = callActive,
            notifyUrgentCall = { _, _ -> },
            notifyUrgentMessage = { id, _ -> urgentMessages += id },
            scope = backgroundScope,
            queueRefinement = { queuedRefinements += it },
        )
        backgroundScope.launch { labeler.run() }
        runCurrent()

        val scamMsg = MessageId("vm:tax-scam")
        vmSummaries.value = mapOf(
            scamMsg to SavedVoicemailSummary(
                scamMsg,
                listOf("Ashley from tax calling about unfiled tax returns, final attempt before programs expire"),
                emptyList(),
            ),
        )
        runCurrent()

        // Provisional labels are saved, refinement is queued for Gemma, and Urgent alert is HELD BACK.
        assertEquals(setOf(SummaryLabel.Urgent, SummaryLabel.FollowUp), labeler.messageLabels.value[scamMsg])
        assertEquals(listOf(SummaryLabelStore.messageKey(scamMsg)), queuedRefinements)
        assertTrue(urgentMessages.isEmpty())
        assertTrue(store.findMessage(scamMsg)?.urgentNotified == false)
    }

    @Test
    fun customLabelStoreEnforcesModelCapacityAndRejectsDuplicates() {
        val file = MemoryFile()
        val customStore = CustomLabelStore(file)

        // Built-in names and blanks are rejected.
        assertTrue(!customStore.add(""))
        assertTrue(!customStore.add("Spam"))
        assertTrue(!customStore.add("Follow-up"))

        // Add up to MAX_CUSTOM_LABELS (6).
        for (i in 1..dev.smartdialer.model.MAX_CUSTOM_LABELS) {
            assertTrue(customStore.add("Topic $i", "desc $i"))
        }
        // Duplicate and over-capacity additions are rejected.
        assertTrue(!customStore.add("topic 1"))
        assertTrue(!customStore.add("Overflow"))
        assertEquals(dev.smartdialer.model.MAX_CUSTOM_LABELS, customStore.labels.value.size)

        // Survives reload and deleting frees a slot.
        val reloaded = CustomLabelStore(file)
        assertEquals(dev.smartdialer.model.MAX_CUSTOM_LABELS, reloaded.labels.value.size)
        reloaded.remove(reloaded.labels.value.first().id)
        assertTrue(reloaded.add("Work", "recruiters and clients"))
        assertEquals(dev.smartdialer.model.MAX_CUSTOM_LABELS, reloaded.labels.value.size)
    }
}
