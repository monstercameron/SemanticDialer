// The words this app writes down on the phone for voicemail that came without any, and how far
// that is. The words are the app's own: kept encrypted, never exported, and gone with their
// voicemail.

package dev.smartdialer.domain.voicemail

import dev.smartdialer.model.MessageId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import java.time.Instant

/** Why a voicemail could not be written down. */
enum class VoicemailTextProblem {
    /** No transcription model has been imported. */
    NoModel,
    NotEnoughMemory,
    UnreadableAudio,
    Failed,
}

/** What is saved about writing down one voicemail. */
data class SavedVoicemailText(
    val id: MessageId,
    /** When its voicemail arrived, which tells it from a later one given the same id. */
    val receivedAt: Instant,
    /** The words, empty when none were heard, or null while there are none. */
    val text: String? = null,
    /** Runs begun without an end. A run that stops the process is counted too. */
    val attempts: Int = 0,
    /** Set while writing it down waits for the user or for a model. */
    val problem: VoicemailTextProblem? = null,
)

/** Where those are kept. */
interface VoicemailTextStore {
    /** All of them, by message, now and after each change. */
    fun texts(): Flow<Map<MessageId, SavedVoicemailText>>

    /** The entries for a page's messages, now and after changes. */
    fun textsFor(ids: Set<MessageId>): Flow<Map<MessageId, SavedVoicemailText>> =
        texts().map { all -> all.filterKeys { it in ids } }

    /** One finite scan, used for maintenance that must visit even entries outside the visible inbox. */
    fun textPages(): Flow<List<SavedVoicemailText>> = flow {
        for (page in texts().first().values.chunked(100)) emit(page)
    }

    /** Changes a scanned entry only if it still matches [expected]. Null removes it. */
    suspend fun updateIfCurrent(expected: SavedVoicemailText, replacement: SavedVoicemailText?) {
        if (textsFor(setOf(expected.id)).first()[expected.id] != expected) return
        if (replacement == null) delete(expected.id) else save(replacement)
    }

    /** Adds [text], or replaces the one with the same id. */
    suspend fun save(text: SavedVoicemailText)

    /** Removes what is kept for [id], if anything. */
    suspend fun delete(id: MessageId)
}

/** How far writing down one voicemail is. */
sealed interface VoicemailTranscription {
    /** Its turn has not come, or a call is under way. */
    data object Queued : VoicemailTranscription

    /** [fraction] is from 0 to 1. */
    data class Working(val fraction: Float) : VoicemailTranscription

    /** This phone wrote the words that are shown. */
    data object Written : VoicemailTranscription

    /** It was listened to and no words were heard. */
    data object NoSpeech : VoicemailTranscription

    data class Failed(val problem: VoicemailTextProblem) : VoicemailTranscription

    /** Writing down by itself is off: the user can ask for it. */
    data object Offered : VoicemailTranscription

    /** The sound is not on the phone, so there is nothing to write down yet. */
    data object NoSound : VoicemailTranscription
}

/** The writing down of voicemail, as pages see it. */
interface VoicemailTranscripts {
    /** By message, only for voicemail that came without words. */
    val states: StateFlow<Map<MessageId, VoicemailTranscription>>

    /** The status of one message, including older messages outside the discovery window. */
    fun stateFor(id: MessageId): Flow<VoicemailTranscription?> = states.map { it[id] }

    /** Writes [id] down, also again after a failure. */
    fun writeDown(id: MessageId)
}
