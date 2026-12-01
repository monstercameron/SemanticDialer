// The message pages with the phone's own voicemail among the messages.

package dev.smartdialer.feature.records.messages

import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.MessageFilter
import dev.smartdialer.domain.data.MessageRepository
import dev.smartdialer.domain.voicemail.CombinedMessages
import dev.smartdialer.domain.voicemail.VoicemailAudio
import dev.smartdialer.domain.voicemail.VoicemailBlock
import dev.smartdialer.domain.voicemail.VoicemailChange
import dev.smartdialer.domain.voicemail.VoicemailInbox
import dev.smartdialer.domain.voicemail.VoicemailProblem
import dev.smartdialer.domain.voicemail.VoicemailRepository
import dev.smartdialer.domain.voicemail.VoicemailSetup
import dev.smartdialer.domain.voicemail.VoicemailState
import dev.smartdialer.domain.voicemail.voicemailId
import dev.smartdialer.feature.records.FakeActions
import dev.smartdialer.feature.records.FakeTelecom
import dev.smartdialer.feature.records.MainDispatcherRule
import dev.smartdialer.feature.records.R
import dev.smartdialer.feature.records.common.Notice
import dev.smartdialer.feature.records.common.valueOrNull
import dev.smartdialer.feature.records.message
import dev.smartdialer.feature.records.player.SimulatedPlayer
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.MessageOrigin
import dev.smartdialer.model.VoiceMessage
import dev.smartdialer.testing.data.FakeRepositories
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Duration

private val ID = voicemailId(4)
private val SOUND = FileRef("voicemail-sound-4")

private class FakeVoicemail(vararg messages: VoiceMessage) : VoicemailRepository {
    val saved = MutableStateFlow(messages.toList())
    val state = MutableStateFlow<VoicemailState>(VoicemailState.Ready())
    var audio: CompletableDeferred<VoicemailAudio> = CompletableDeferred(VoicemailAudio.Ready(SOUND))
    var deletion: VoicemailChange = VoicemailChange.Done
    val read = mutableListOf<MessageId>()
    val deleted = mutableListOf<MessageId>()
    var refreshes = 0
    var syncs = 0

    override fun inbox(filter: MessageFilter, limit: Int): Flow<VoicemailInbox> = state.map { VoicemailInbox(it) }

    override fun messages(filter: MessageFilter, limit: Int): Flow<List<VoiceMessage>> = saved

    override fun message(id: MessageId): Flow<VoiceMessage?> = saved.map { all -> all.firstOrNull { it.id == id } }

    override suspend fun markRead(id: MessageId) {
        read += id
    }

    override suspend fun delete(id: MessageId) {
        tryDelete(id)
    }

    override suspend fun tryMarkRead(id: MessageId): VoicemailChange = VoicemailChange.Done

    override suspend fun tryDelete(id: MessageId): VoicemailChange {
        deleted += id
        if (deletion == VoicemailChange.Done) saved.value = saved.value.filterNot { it.id == id }
        return deletion
    }

    override suspend fun audio(id: MessageId): VoicemailAudio = audio.await()

    override suspend fun requestSync(): Boolean {
        syncs++
        return true
    }

    override fun refresh() {
        refreshes++
    }
}

private fun voicemail(audio: FileRef? = null) =
    message(ID.value, origin = MessageOrigin.CarrierVoicemail, audio = audio)

@OptIn(ExperimentalCoroutinesApi::class)
class VoicemailPagesTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val data = FakeRepositories()
    private val phone = FakeVoicemail(voicemail())
    private val messages: MessageRepository by lazy { CombinedMessages(data.messages, phone) }

    private fun TestScope.page(): MessageViewModel {
        val model = MessageViewModel(
            id = ID,
            messages = messages,
            contacts = data.contacts,
            prefs = data.personPrefs,
            telecom = FakeTelecom(),
            actions = FakeActions(),
            deletions = MessageDeletions(messages),
            capability = flowOf(CapabilityState.Available),
            origin = DataOrigin.Real,
            players = ::SimulatedPlayer,
            voicemail = phone,
        )
        model.setFront(true)
        backgroundScope.launch { model.state.collect {} }
        runCurrent()
        return model
    }

    private val MessageViewModel.shown get() = state.value.load.valueOrNull as? Shown.One

    @Test
    fun voicemailIsReadOnlyOncePlayedAndItsSoundIsAskedForFirst() = runTest(main.dispatcher) {
        phone.audio = CompletableDeferred()
        val model = page()
        assertTrue(model.shown!!.voicemail)
        assertTrue("There is something to play, once fetched", model.shown!!.hasAudio)
        assertTrue(phone.read.isEmpty())

        model.playPause()
        runCurrent()
        assertEquals(Notice.VoicemailFetching, model.notice.value)
        assertFalse(model.playback.value.playing)
        assertTrue(phone.read.isEmpty())

        phone.audio.complete(VoicemailAudio.Ready(SOUND))
        runCurrent()
        assertNull(model.notice.value)
        assertTrue(model.playback.value.playing)
        assertEquals(listOf(ID), phone.read)
        model.hidden()
    }

    @Test
    fun soundThatDoesNotArriveIsSaid() = runTest(main.dispatcher) {
        phone.audio = CompletableDeferred(VoicemailAudio.NotDownloaded)
        val model = page()

        model.playPause()
        runCurrent()

        assertEquals(Notice.VoicemailNotDownloaded, model.notice.value)
        assertFalse(model.playback.value.playing)
        assertTrue(phone.read.isEmpty())
    }

    @Test
    fun nothingPlaysOnAPageThatWasLeftWhileFetching() = runTest(main.dispatcher) {
        phone.audio = CompletableDeferred()
        val model = page()
        model.playPause()
        runCurrent()

        model.hidden()
        phone.audio.complete(VoicemailAudio.Ready(SOUND))
        runCurrent()

        assertFalse(model.playback.value.playing)
        assertTrue(phone.read.isEmpty())
    }

    @Test
    fun voicemailIsDeletedOnlyAfterAConfirmation() = runTest(main.dispatcher) {
        val model = page()
        var gone = 0

        assertFalse(model.delete(Duration.ofSeconds(10)))
        runCurrent()
        assertTrue(phone.deleted.isEmpty())

        // A confirmation for another message does nothing.
        model.deleteVoicemail(voicemailId(9)) { gone++ }
        runCurrent()
        assertTrue(phone.deleted.isEmpty())

        model.deleteVoicemail(ID) { gone++ }
        runCurrent()
        assertEquals(listOf(ID), phone.deleted)
        assertEquals(1, gone)
    }

    @Test
    fun aRefusedDeletionIsSaidAndTheMessageStays() = runTest(main.dispatcher) {
        phone.deletion = VoicemailChange.Unavailable(VoicemailBlock.NotDefaultPhoneApp)
        val model = page()
        var gone = 0

        model.deleteVoicemail(ID) { gone++ }
        runCurrent()

        assertEquals(Notice.VoicemailNotDeleted, model.notice.value)
        assertEquals(0, gone)
        assertEquals(ID, model.shown?.item?.message?.id)
    }

    @Test
    fun theListSaysHowVoicemailStandsAndAsksForNewOnes() = runTest(main.dispatcher) {
        val model = MessagesViewModel(
            messages,
            data.contacts,
            FakeTelecom(),
            MessageDeletions(messages),
            flowOf(CapabilityState.Available),
            DataOrigin.Real,
            phone,
        )
        backgroundScope.launch { model.state.collect {} }
        backgroundScope.launch { model.voicemailState.collect {} }
        data.messages.put(message("own", minutesAgo = 5))
        runCurrent()

        assertEquals(listOf(ID.value, "own"), model.state.value.load.valueOrNull?.map { it.message.id.value })
        assertEquals(VoicemailState.Ready(), model.voicemailState.value)

        phone.state.value = VoicemailState.NoSource
        model.shown()
        runCurrent()
        assertEquals(VoicemailState.NoSource, model.voicemailState.value)
        assertEquals(1, phone.refreshes)
        assertEquals(1, phone.syncs)
    }

    @Test
    fun onlyAWorkingSourceIsCalledWorking() {
        val notReady = listOf(
            null,
            VoicemailState.NoSource,
            VoicemailState.Unconfirmed,
            VoicemailState.Blocked(VoicemailBlock.NotDefaultPhoneApp),
        ) + VoicemailSetup.entries.map { VoicemailState.NotWorking(it) } +
            VoicemailProblem.entries.map { VoicemailState.Ready(setOf(it)) }

        notReady.forEach { assertFalse("$it", voicemailLine(it) == R.string.records_voicemail_ready) }
        assertEquals(R.string.records_voicemail_ready, voicemailLine(VoicemailState.Ready()))
    }
}
