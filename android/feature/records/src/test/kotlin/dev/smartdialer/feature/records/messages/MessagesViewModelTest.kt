package dev.smartdialer.feature.records.messages

import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.MessageFilter
import dev.smartdialer.domain.data.MessageRepository
import dev.smartdialer.domain.telecom.VoicemailResult
import dev.smartdialer.feature.records.FakeTelecom
import dev.smartdialer.feature.records.MainDispatcherRule
import dev.smartdialer.feature.records.common.Load
import dev.smartdialer.feature.records.common.Notice
import dev.smartdialer.feature.records.common.valueOrNull
import dev.smartdialer.feature.records.message
import dev.smartdialer.model.Contact
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.MessageOrigin
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonNumber
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.VoiceMessage
import dev.smartdialer.testing.data.FakeRepositories
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Duration

@OptIn(ExperimentalCoroutinesApi::class)
class MessagesViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val data = FakeRepositories()
    private val telecom = FakeTelecom()
    private val capability = MutableStateFlow<CapabilityState>(CapabilityState.Available)

    private fun TestScope.model(
        messages: MessageRepository = data.messages,
        origin: DataOrigin = DataOrigin.Real,
    ): Pair<MessagesViewModel, MessageDeletions> {
        val deletions = MessageDeletions(messages)
        val model = MessagesViewModel(messages, data.contacts, telecom, deletions, capability, origin)
        backgroundScope.launch { model.state.collect {} }
        runCurrent()
        return model to deletions
    }

    private val MessagesViewModel.ids: List<String>?
        get() = state.value.load.valueOrNull?.map { it.message.id.value }

    @Test
    fun listsNewestFirstWithContactNames() = runTest(main.dispatcher) {
        val number = PhoneNumber("+15550177")
        data.contacts.put(Contact(PersonId.ofNumber(number), "Gus", listOf(PersonNumber(number))))
        data.messages.put(message("old", number.raw, minutesAgo = 60))
        data.messages.put(message("new"))

        val (model) = model()

        assertEquals(listOf("new", "old"), model.ids)
        val items = model.state.value.load.valueOrNull.orEmpty()
        assertNull(items[0].who.name)
        assertEquals("Gus", items[1].who.name)
    }

    @Test
    fun filtersByWhereTheMessageCameFrom() = runTest(main.dispatcher) {
        data.messages.put(message("taken", origin = MessageOrigin.TakenHere))
        data.messages.put(message("screened", origin = MessageOrigin.Screened))
        val (model) = model()

        model.choose(MessageChoice.Screened)
        runCurrent()

        assertEquals(listOf("screened"), model.ids)
        assertEquals(MessageChoice.Screened, model.state.value.choice)
    }

    @Test
    fun showsAnEmptyListAndTheCapability() = runTest(main.dispatcher) {
        capability.value = CapabilityState.NotEnabled
        val (model) = model()

        assertEquals(emptyList<String>(), model.ids)
        assertEquals(CapabilityState.NotEnabled, model.state.value.capability)
    }

    @Test
    fun aFailedReadCanBeTriedAgain() = runTest(main.dispatcher) {
        data.messages.put(message("one"))
        val failing = FailingMessages(data.messages)
        val (model) = model(failing)
        assertEquals(Load.Failed, model.state.value.load)

        failing.broken = false
        model.retry()
        runCurrent()

        assertEquals(listOf("one"), model.ids)
    }

    @Test
    fun readsMoreWhenAsked() = runTest(main.dispatcher) {
        repeat(MESSAGE_PAGE + 5) { data.messages.put(message("m$it", minutesAgo = it.toLong())) }
        val (model) = model()
        assertEquals(MESSAGE_PAGE, model.ids?.size)
        assertTrue(model.state.value.hasMore)

        model.showMore()
        runCurrent()

        assertEquals(MESSAGE_PAGE + 5, model.ids?.size)
        assertTrue(!model.state.value.hasMore)
    }

    @Test
    fun aDeletedMessageIsHiddenUntilItIsRemovedOrBroughtBack() = runTest(main.dispatcher) {
        data.messages.put(message("one"))
        val (model, deletions) = model()

        deletions.delete(MessageId("one"), Duration.ofSeconds(10))
        runCurrent()
        assertEquals(emptyList<String>(), model.ids)

        deletions.undo()
        runCurrent()
        advanceTimeBy(20_000)

        assertEquals(listOf("one"), model.ids)
    }

    @Test
    fun aDeletionIsMadeWhenTheTimeToUndoEnds() = runTest(main.dispatcher) {
        data.messages.put(message("one"))
        val (model, deletions) = model()

        deletions.delete(MessageId("one"), Duration.ofSeconds(10))
        advanceTimeBy(9_000)
        assertEquals(MessageId("one"), deletions.state.value.undoable)

        advanceTimeBy(1_001)
        runCurrent()

        assertNull(deletions.state.value.undoable)
        val (again) = model()
        assertEquals(emptyList<String>(), again.ids)
        assertEquals(emptyList<String>(), model.ids)
    }

    @Test
    fun aSecondDeletionMakesTheFirstAtOnce() = runTest(main.dispatcher) {
        data.messages.put(message("one"))
        data.messages.put(message("two", minutesAgo = 1))
        val (model, deletions) = model()

        deletions.delete(MessageId("one"), Duration.ofSeconds(10))
        deletions.delete(MessageId("two"), Duration.ofSeconds(10))
        runCurrent()
        deletions.undo()
        runCurrent()

        assertEquals(listOf("two"), model.ids)
    }

    @Test
    fun aDeletionThatFailsShowsTheMessageAgain() = runTest(main.dispatcher) {
        data.messages.put(message("one"))
        val failing = FailingMessages(data.messages).apply { broken = false }
        val (model, deletions) = model(failing)

        deletions.delete(MessageId("one"), Duration.ofSeconds(1))
        advanceTimeBy(1_001)
        runCurrent()

        assertTrue(deletions.state.value.failed)
        assertEquals(listOf("one"), model.ids)
    }

    @Test
    fun voicemailIsCalledOnlyForRealData() = runTest(main.dispatcher) {
        val (sample) = model(origin = DataOrigin.Sample)
        sample.callVoicemail()
        runCurrent()
        assertEquals(Notice.VoicemailPreview, sample.notice.value)
        assertEquals(0, telecom.voicemailCalls)

        telecom.voicemailResult = VoicemailResult.NotSetUp(settingsOpened = true)
        val (real) = model()
        real.callVoicemail()
        runCurrent()

        assertEquals(Notice.VoicemailNotSetUp(settingsOpened = true), real.notice.value)
    }

    /** Reading throws while [broken], and deleting always does. */
    private class FailingMessages(private val real: MessageRepository) : MessageRepository by real {
        var broken = true

        override fun messages(filter: MessageFilter, limit: Int): Flow<List<VoiceMessage>> =
            if (broken) flow { error("unreadable") } else real.messages(filter, limit)

        override suspend fun delete(id: MessageId): Unit = error("cannot delete")
    }
}
