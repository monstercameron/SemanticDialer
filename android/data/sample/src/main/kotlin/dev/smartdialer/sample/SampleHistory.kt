package dev.smartdialer.sample

import androidx.compose.runtime.mutableStateMapOf
import dev.smartdialer.domain.data.CallFilter
import dev.smartdialer.domain.data.CallLogRepository
import dev.smartdialer.domain.data.MessageFilter
import dev.smartdialer.domain.data.MessageRepository
import dev.smartdialer.domain.data.personId
import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PlaceTag
import dev.smartdialer.model.VoiceMessage
import kotlinx.coroutines.flow.Flow

/**
 * The seed's call history, less the people whose history AppState says was deleted. Removing
 * single calls and marking them seen are kept in memory.
 */
internal class SampleCallLog(private val context: SampleContext, private val contacts: SampleContacts) :
    CallLogRepository {
    private val added = mutableStateMapOf<CallId, CallEntry>()
    private val removed = mutableStateMapOf<CallId, Boolean>()
    private val seen = mutableStateMapOf<CallId, Boolean>()

    /** Adds a call, or replaces the one with the same id, as the phone would. */
    fun put(entry: CallEntry) {
        added[entry.id] = entry
        removed.remove(entry.id)
    }

    private fun entries(): List<CallEntry> {
        val deleted = context.app.people.deletedHistory
        val seeded = context.seed.calls
            .filter { call ->
                val person = call.entry.party.personId
                person == null || deleted[context.personKey(person)] != true
            }
            .map { call -> call.entry.copy(place = call.place?.let(context::placeTag)) }
        return (seeded.filter { it.id !in added } + added.values)
            .filter { it.id !in removed }
            .map { if (it.id in seen) it.copy(seen = true) else it }
            .sortedByDescending { it.startedAt }
    }

    private fun CallFilter.includes(entry: CallEntry): Boolean {
        val known = entry.party as? Party.Known
        return (kinds.isEmpty() || entry.kind in kinds) &&
            (!contactsOnly || contacts.isContact(known?.person, known?.number)) &&
            (place == null || entry.place?.place == place) &&
            (person == null || entry.party.personId == person)
    }

    override fun calls(filter: CallFilter, limit: Int): Flow<List<CallEntry>> =
        context.watch { entries().filter { filter.includes(it) }.take(limit) }

    override fun call(id: CallId): Flow<CallEntry?> = context.watch { entries().firstOrNull { it.id == id } }

    override fun places(): Flow<List<PlaceTag>> =
        context.watch { entries().mapNotNull { it.place }.distinctBy { it.place } }

    override suspend fun delete(ids: Set<CallId>) = context.write {
        ids.forEach {
            added.remove(it)
            removed[it] = true
        }
    }

    override suspend fun deleteHistory(person: PersonId) = context.write {
        context.app.people.deletedHistory[context.personKey(person)] = true
        added.values.filter { it.party.personId == person }.forEach { added.remove(it.id) }
    }

    override suspend fun markSeen(ids: Set<CallId>) = context.write { ids.forEach { seen[it] = true } }
}

/**
 * The seed's messages, less those AppState lists as deleted, by sender. Which messages were read
 * is kept in memory.
 */
internal class SampleMessages(private val context: SampleContext) : MessageRepository {
    private val added = mutableStateMapOf<MessageId, VoiceMessage>()
    private val read = mutableStateMapOf<MessageId, Boolean>()

    /** Adds a message, or replaces the one with the same id, as taking one would. */
    fun put(message: VoiceMessage) {
        added[message.id] = message
    }

    private fun all(): List<VoiceMessage> {
        val deleted = context.app.people.deletedMessages
        val seeded = context.seed.messages.filter { it.sender !in deleted }.map { it.message }
        return (seeded.filter { it.id !in added } + added.values)
            .map { if (it.id in read) it.copy(unread = false) else it }
            .sortedByDescending { it.receivedAt }
    }

    override fun messages(filter: MessageFilter, limit: Int): Flow<List<VoiceMessage>> = context.watch {
        all().filter { filter.origins.isEmpty() || it.origin in filter.origins }
            .filter { filter.person == null || it.party.personId == filter.person }
            .take(limit)
    }

    override fun message(id: MessageId): Flow<VoiceMessage?> = context.watch { all().firstOrNull { it.id == id } }

    override suspend fun markRead(id: MessageId) = context.write { read[id] = true }

    override suspend fun delete(id: MessageId) = context.write {
        if (added.remove(id) == null) {
            val deleted = context.app.people.deletedMessages
            val sender = context.seed.messages.firstOrNull { it.message.id == id }?.sender
            if (sender != null && sender !in deleted) deleted.add(sender)
        }
    }
}
