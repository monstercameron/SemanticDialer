package dev.smartdialer.domain.voicemail

import dev.smartdialer.domain.data.MessageFilter
import dev.smartdialer.domain.data.MessageRepository
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.MessageOrigin
import dev.smartdialer.model.Party
import dev.smartdialer.model.VoiceMessage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.Instant

class CombinedMessagesTest {
    private class Fake(vararg start: VoiceMessage) : MessageRepository {
        val held = MutableStateFlow(start.toList())
        val read = mutableListOf<MessageId>()
        val deleted = mutableListOf<MessageId>()

        override fun messages(filter: MessageFilter, limit: Int): Flow<List<VoiceMessage>> = held.map { all ->
            all.filter { filter.origins.isEmpty() || it.origin in filter.origins }.take(limit)
        }

        override fun message(id: MessageId): Flow<VoiceMessage?> = held.map { all -> all.firstOrNull { it.id == id } }

        override suspend fun markRead(id: MessageId) {
            read += id
        }

        override suspend fun delete(id: MessageId) {
            deleted += id
        }
    }

    private fun message(id: MessageId, at: Long, origin: MessageOrigin) =
        VoiceMessage(id, Party.Hidden, Instant.ofEpochSecond(at), Duration.ofSeconds(5), origin)

    private val taken = message(MessageId("taken-1"), 20, MessageOrigin.TakenHere)
    private val newer = message(voicemailId(2), 30, MessageOrigin.CarrierVoicemail)
    private val older = message(voicemailId(1), 10, MessageOrigin.CarrierVoicemail)
    private val own = Fake(taken)
    private val system = Fake(newer, older)
    private val all = CombinedMessages(own, system)

    @Test
    fun listsBothNewestFirstWithinTheLimit() = runTest {
        assertEquals(listOf(newer, taken, older), all.messages(MessageFilter(), 10).first())
        assertEquals(listOf(newer, taken), all.messages(MessageFilter(), 2).first())
        val filter = MessageFilter(origins = setOf(MessageOrigin.TakenHere))
        assertEquals(listOf(taken), all.messages(filter, 10).first())
    }

    @Test
    fun voicemailThatCannotBeReadLeavesOurOwnMessages() = runTest {
        val failing = object : MessageRepository by system {
            override fun messages(filter: MessageFilter, limit: Int): Flow<List<VoiceMessage>> =
                flow { error("Android did not answer.") }
        }
        assertEquals(listOf(taken), CombinedMessages(own, failing).messages(MessageFilter(), 10).first())
    }

    @Test
    fun changesGoToWhoeverHoldsTheMessage() = runTest {
        all.markRead(newer.id)
        all.delete(older.id)
        all.markRead(taken.id)
        all.delete(taken.id)
        assertEquals(listOf(newer.id), system.read)
        assertEquals(listOf(older.id), system.deleted)
        assertEquals(listOf(taken.id), own.read)
        assertEquals(listOf(taken.id), own.deleted)
        assertEquals(older, all.message(older.id).first())
        assertEquals(taken, all.message(taken.id).first())
    }
}
