// The words written down on this phone for voicemail that came without any. The voicemail itself
// stays in Android's store. These are not part of the export file, as the voicemail is not.

package dev.smartdialer.storage.db

import dev.smartdialer.domain.voicemail.SavedVoicemailText
import dev.smartdialer.domain.voicemail.VoicemailTextProblem
import dev.smartdialer.domain.voicemail.VoicemailTextStore
import dev.smartdialer.model.MessageId
import kotlinx.coroutines.flow.Flow
import java.time.Instant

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
