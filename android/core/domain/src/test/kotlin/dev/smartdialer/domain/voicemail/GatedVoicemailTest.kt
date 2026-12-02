package dev.smartdialer.domain.voicemail

import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.Fix
import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.domain.data.MessageFilter
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.MessageOrigin
import dev.smartdialer.model.Party
import dev.smartdialer.model.VoiceMessage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

private val ID = voicemailId(1)

private fun voicemail(words: String? = null, at: Long = 100) = VoiceMessage(
    ID,
    Party.Hidden,
    Instant.ofEpochSecond(at),
    Duration.ofSeconds(5),
    MessageOrigin.CarrierVoicemail,
    transcript = words,
)

private class FakeVoicemail(vararg messages: VoiceMessage) : VoicemailRepository {
    val held = MutableStateFlow(messages.toList())
    val asked = mutableListOf<String>()
    var deletion: VoicemailChange = VoicemailChange.Done

    override fun inbox(filter: MessageFilter, limit: Int): Flow<VoicemailInbox> {
        asked += "inbox"
        return held.map { VoicemailInbox(VoicemailState.Ready(), it) }
    }

    override fun messages(filter: MessageFilter, limit: Int): Flow<List<VoiceMessage>> {
        asked += "messages"
        return held
    }

    override fun message(id: MessageId): Flow<VoiceMessage?> {
        asked += "message"
        return held.map { all -> all.firstOrNull { it.id == id } }
    }

    override suspend fun markRead(id: MessageId) {
        asked += "markRead"
    }

    override suspend fun delete(id: MessageId) {
        tryDelete(id)
    }

    override suspend fun tryMarkRead(id: MessageId): VoicemailChange {
        asked += "markRead"
        return VoicemailChange.Done
    }

    override suspend fun tryDelete(id: MessageId): VoicemailChange {
        asked += "delete"
        return deletion
    }

    override suspend fun audio(id: MessageId): VoicemailAudio {
        asked += "audio"
        return VoicemailAudio.Ready(FileRef("sound"))
    }

    override suspend fun requestSync(): Boolean {
        asked += "sync"
        return true
    }

    override fun refresh() = Unit
}

private class FakeTexts : VoicemailTextStore {
    val held = MutableStateFlow(emptyMap<MessageId, SavedVoicemailText>())

    override fun texts(): Flow<Map<MessageId, SavedVoicemailText>> = held

    override suspend fun save(text: SavedVoicemailText) {
        held.value += text.id to text
    }

    override suspend fun delete(id: MessageId) {
        held.value -= id
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class GatedVoicemailTest {
    private val source = FakeVoicemail(voicemail())
    private val capability = MutableStateFlow<CapabilityState>(CapabilityState.Available)
    private val gated = GatedVoicemail({ source }, capability)

    @Test
    fun whileAvailableItIsThePhonesVoicemail() = runTest {
        assertEquals(listOf(voicemail()), gated.messages(limit = 5).first())
        assertEquals(voicemail(), gated.message(ID).first())
        assertEquals(VoicemailState.Ready(), gated.inbox(limit = 5).first().state)
        assertEquals(VoicemailAudio.Ready(FileRef("sound")), gated.audio(ID))
        assertEquals(VoicemailChange.Done, gated.tryDelete(ID))
        assertTrue(gated.requestSync())
    }

    @Test
    fun withoutThePhoneAppRoleNothingIsListedOrAsked() = runTest {
        capability.value = CapabilityState.Paused(PauseReason.NotDefaultDialer, Fix.BecomeDefaultDialer)
        val block = VoicemailBlock.NotDefaultPhoneApp

        assertEquals(VoicemailInbox(VoicemailState.Blocked(block), whole = false), gated.inbox(limit = 5).first())
        assertEquals(emptyList<VoiceMessage>(), gated.messages(limit = 5).first())
        assertEquals(null, gated.message(ID).first())
        assertEquals(VoicemailChange.Unavailable(block), gated.tryDelete(ID))
        assertEquals(VoicemailChange.Unavailable(block), gated.tryMarkRead(ID))
        assertEquals(VoicemailAudio.Unavailable(block), gated.audio(ID))
        assertFalse(gated.requestSync())
        assertTrue(source.asked.isEmpty())
    }

    @Test
    fun switchedOffSaysSo() = runTest {
        capability.value = CapabilityState.NotEnabled

        assertEquals(
            VoicemailState.Blocked(VoicemailBlock.NotEnabled),
            gated.inbox(limit = 5).first().state,
        )
        assertEquals(VoicemailChange.Unavailable(VoicemailBlock.NotEnabled), gated.tryDelete(ID))
        assertTrue(source.asked.isEmpty())
    }

    @Test
    fun itFollowsTheAnswerAndClaimsNothingBeforeThereIsOne() = runTest {
        capability.value = CapabilityState.Paused(PauseReason.Unknown)
        val states = mutableListOf<VoicemailState>()
        val lists = mutableListOf<List<VoiceMessage>>()
        backgroundScope.launch { gated.inbox(limit = 5).collect { states += it.state } }
        backgroundScope.launch { gated.messages(limit = 5).collect { lists += it } }
        runCurrent()
        // The app's own messages are not kept waiting.
        assertEquals(listOf(emptyList<VoiceMessage>()), lists)
        assertTrue(states.isEmpty())

        capability.value = CapabilityState.Available
        runCurrent()
        capability.value = CapabilityState.Paused(PauseReason.NotDefaultDialer)
        runCurrent()

        assertEquals(
            listOf(VoicemailState.Ready(), VoicemailState.Blocked(VoicemailBlock.NotDefaultPhoneApp)),
            states,
        )
        assertEquals(listOf(emptyList(), listOf(voicemail()), emptyList()), lists)
    }

    @Test
    fun anActionDoesNotWaitForEverForAnAnswer() = runTest {
        capability.value = CapabilityState.Paused(PauseReason.Unknown)

        assertEquals(VoicemailChange.Unavailable(VoicemailBlock.SystemError), gated.tryDelete(ID))
    }

    @Test
    fun wordsWrittenHereShowOnlyWhereTheSourceGaveNone() = runTest {
        val texts = FakeTexts()
        val transcribed = TranscribedVoicemail(gated) { texts }
        texts.save(SavedVoicemailText(ID, voicemail().receivedAt, "Written here"))

        var one: String? = null
        var listed: String? = null
        var boxed: String? = null
        backgroundScope.launch { transcribed.message(ID).collect { one = it?.transcript } }
        backgroundScope.launch { transcribed.messages(limit = 5).collect { listed = it.single().transcript } }
        backgroundScope.launch {
            transcribed.inbox(limit = 5).collect { boxed = it.messages.single().transcript }
        }
        runCurrent()
        assertEquals(listOf("Written here", "Written here", "Written here"), listOf(one, listed, boxed))

        source.held.value = listOf(voicemail("From the carrier"))
        runCurrent()
        assertEquals("From the carrier", one)
        // A later voicemail given the same id never shows an older one's words.
        source.held.value = listOf(voicemail(at = 200))
        runCurrent()
        assertEquals(listOf(null, null, null), listOf(one, listed, boxed))
    }

    @Test
    fun deletingAVoicemailDeletesItsWords() = runTest {
        val texts = FakeTexts()
        val transcribed = TranscribedVoicemail(gated) { texts }
        texts.save(SavedVoicemailText(ID, voicemail().receivedAt, "Written here"))

        source.deletion = VoicemailChange.Unavailable(VoicemailBlock.SystemError)
        transcribed.delete(ID)
        assertEquals(setOf(ID), texts.held.value.keys)

        source.deletion = VoicemailChange.Done
        assertEquals(VoicemailChange.Done, transcribed.tryDelete(ID))
        assertTrue(texts.held.value.isEmpty())
    }

    @Test
    fun voicemailIsListedWhenTheSavedDataCannotBeUsed() = runTest {
        val transcribed = TranscribedVoicemail(gated) { null }

        assertEquals(listOf(voicemail()), transcribed.messages(limit = 5).first())
        assertEquals(VoicemailChange.Done, transcribed.tryDelete(ID))
    }
}
