// The words written down on this phone for voicemail that came without any. The voicemail itself
// stays in Android's store. These are not part of the export file, as the voicemail is not.

package dev.smartdialer.storage.db

import dev.smartdialer.domain.voicemail.SavedVoicemailText
import dev.smartdialer.domain.voicemail.VoicemailTextProblem
import dev.smartdialer.domain.voicemail.VoicemailTextStore
import dev.smartdialer.model.MessageId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import java.time.Instant

private const val TEXT_PAGE_SIZE = 100

private val voicemailTextLayout = Layout<SavedVoicemailText>(
    {
        mapOf(
            "id" to it.id.value,
            "receivedAt" to it.receivedAt.toEpochMilli(),
            "text" to it.text,
            "attempts" to it.attempts.toLong(),
            "problem" to it.problem?.name,
        )
    },
    {
        SavedVoicemailText(
            id = MessageId(it.text("id")),
            receivedAt = Instant.ofEpochMilli(it.long("receivedAt")),
            text = it.textOrNull("text"),
            attempts = it.int("attempts"),
            problem = it.choiceOrNull<VoicemailTextProblem>("problem"),
        )
    },
)

internal class RealVoicemailTexts(private val core: Core) : VoicemailTextStore {
    private fun item(id: MessageId) = core.cipher.hash("voicemailText", id.value)

    private val saved = Table(core, Tables.VOICEMAIL_TEXT, voicemailTextLayout, { item(it.id) })

    override fun texts(): Flow<Map<MessageId, SavedVoicemailText>> =
        core.watch(Tables.VOICEMAIL_TEXT) { saved.list().associateBy { it.id } }

    override fun textsFor(ids: Set<MessageId>): Flow<Map<MessageId, SavedVoicemailText>> {
        if (ids.isEmpty()) return flowOf(emptyMap())
        val keys = ids.map(::item).chunked(ONE_OF)
        return core.watch(Tables.VOICEMAIL_TEXT) {
            buildMap {
                for (batch in keys) {
                    val rows = core.db.select(Tables.VOICEMAIL_TEXT, mapOf("item" to batch, "live" to 1L))
                    for (row in rows) saved.read(row)?.let { put(it.id, it) }
                }
            }
        }
    }

    override fun textPages(): Flow<List<SavedVoicemailText>> = flow {
        var before: Long? = null
        while (true) {
            val (last, page) = core.read {
                val where = mapOf("live" to 1L) + before?.let { mapOf("id" to Before(it, it)) }.orEmpty()
                val rows = core.db.select(
                    Tables.VOICEMAIL_TEXT,
                    where,
                    listOf(Order("id", descending = true)),
                    limit = TEXT_PAGE_SIZE,
                )
                rows.lastOrNull()?.id to rows.mapNotNull { saved.read(it) }
            }
            if (last == null) break
            before = last
            if (page.isNotEmpty()) emit(page)
        }
    }

    override suspend fun updateIfCurrent(expected: SavedVoicemailText, replacement: SavedVoicemailText?): Unit =
        core.write {
            val key = item(expected.id)
            if (saved.find(key) != expected) return@write
            if (replacement == null) {
                saved.erase(mapOf("item" to key))
            } else {
                require(replacement.id == expected.id)
                saved.put(replacement)
            }
        }

    override suspend fun save(text: SavedVoicemailText) = core.write {
        refuseSample(text.id.value)
        saved.put(text)
        Unit
    }

    // Every row of it goes, an unreadable one too: the voicemail it was made from is gone.
    override suspend fun delete(id: MessageId) = core.write {
        val found = mapOf("item" to item(id))
        // Nothing is written, so nobody is told, when there is nothing of it.
        if (core.db.select(Tables.VOICEMAIL_TEXT, found).isNotEmpty()) saved.erase(found)
    }
}
