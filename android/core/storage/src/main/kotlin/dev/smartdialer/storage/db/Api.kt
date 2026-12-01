/*
 * What the real database offers beyond the repository contracts of `domain/data`: the writes they
 * leave out, and the readings the recording rules need. These may move into `core/domain` once the
 * integrator takes them over.
 *
 * Everything is main-safe, and every write refuses a sample id with SampleIdException.
 */
package dev.smartdialer.storage.db

import dev.smartdialer.domain.data.NoConsentException
import dev.smartdialer.domain.recording.Reading
import dev.smartdialer.domain.recording.RecordingGrant
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.CallId
import dev.smartdialer.model.ConsentRecord
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.NumberListKind
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.PlaceTag
import dev.smartdialer.model.Recording
import dev.smartdialer.model.RecordingId
import dev.smartdialer.model.RecordingRuleSettings
import dev.smartdialer.model.RecordingSettings
import dev.smartdialer.model.RegionCode
import dev.smartdialer.model.SavedCall
import dev.smartdialer.model.Tone
import dev.smartdialer.model.ToneId
import dev.smartdialer.model.VoiceMessage
import kotlinx.coroutines.flow.Flow
import java.io.InputStream
import java.time.Duration
import java.time.Instant

/** Opens a file the user picked, or answers null when it cannot. Called off the main thread. */
fun interface ImportSource {
    fun open(file: FileRef): InputStream?
}

/** An audio file already belongs to another item. Each file has one owner, who removes it. */
class FileInUseException : IllegalStateException("The file already belongs to another item.")

/**
 * Saved choices could not be read, so they are not written over. [ConsentReadings.acknowledge]
 * lets the user go on without them.
 */
class UnreadableChoicesException(val area: GuardedArea) :
    IllegalStateException("Saved choices could not be read and were kept as they are.")

/** Saves recordings and why they were allowed. Both come only from a [RecordingGrant]. */
interface RecordingWriter {
    /** Why recording was allowed on a call, oldest first. */
    fun consent(call: CallId): Flow<List<ConsentRecord>>

    /** The recording's own copy of the call's number, time and length, which the call log may drop. */
    fun savedCall(id: RecordingId): Flow<SavedCall?>

    /** Saves the grant's consent record for its call. Saving the same record again changes nothing. */
    suspend fun recordConsent(grant: RecordingGrant)

    /**
     * Saves a new, unfinished recording of the grant's call together with its consent record. Call
     * it before any audio is kept. Throws [NoConsentException], saving nothing, when the grant is
     * withdrawn, also while this is being written, up to its commit.
     *
     * @param call the recording's own copy of the call
     */
    suspend fun startRecording(grant: RecordingGrant, call: SavedCall, audio: FileRef, startedAt: Instant): Recording

    /**
     * Closes an unfinished recording: marks it complete, with its length. It works after the
     * permission is withdrawn, which is how capturing ends, and changes nothing else. False, changing
     * nothing, when there is no such recording or it was already finished or cut short.
     */
    suspend fun finishRecording(id: RecordingId, duration: Duration): Boolean

    /**
     * Sets how much sound a recording that was cut short holds. It stays marked incomplete. False
     * when there is no such recording.
     */
    suspend fun interruptRecording(id: RecordingId, duration: Duration): Boolean
}

/** The place each call in the history was tagged with, which Android's call log has no room for. */
interface CallPlaceStore {
    /** The tags now and after each change, by the call log's call id. */
    fun tags(): Flow<Map<CallId, PlaceTag>>

    /**
     * Tags a call that began at [startedAt] under each of the ids the call log may give it. It is
     * saved as one call however many ids it has, and only the newest calls keep their tag.
     */
    suspend fun tag(calls: Set<CallId>, startedAt: Instant, place: PlaceTag)
}

/** Saves voice messages. */
interface MessageWriter {
    /**
     * Adds a message; false, changing nothing, when one with its id exists. A message this app takes
     * that has audio or words needs the [grant] for its call, so add it while the call is up, before
     * any audio is kept. A withdrawn grant, also one withdrawn while this is being written, saves
     * nothing and throws [NoConsentException]. The saved consent record is the grant's; one cannot
     * be passed in the message.
     */
    suspend fun addMessage(message: VoiceMessage, grant: RecordingGrant? = null): Boolean

    /** Sets the length of a message once it has ended. False when there is no such message. */
    suspend fun finishMessage(id: MessageId, duration: Duration): Boolean

    /**
     * Names the file of the sound of a message this app is taking, before any of it is written. It
     * needs the message's current [grant]; otherwise this throws [NoConsentException]. False,
     * changing nothing, when there is no such message or it already has sound.
     */
    suspend fun attachMessageAudio(id: MessageId, audio: FileRef, grant: RecordingGrant): Boolean

    /**
     * Takes the sound off a message this app took and removes its file, such as when none was
     * written. False when there is no such message or it has no sound.
     */
    suspend fun detachMessageAudio(id: MessageId): Boolean

    /**
     * Sets the written-down words of a message. Words heard on the call need its current [grant].
     * Without one, the message must have stored audio and either its consent record or the carrier
     * as its origin; otherwise this throws [NoConsentException]. False when there is no such message.
     */
    suspend fun setMessageTranscript(id: MessageId, transcript: String, grant: RecordingGrant? = null): Boolean
}

/** Saves the user's own ringtones. */
interface ToneWriter {
    /** Adds a tone with a file, or replaces the user's tone with the same id. */
    suspend fun saveTone(tone: Tone)

    /** Removes a tone of the user's and its file. Whoever used it falls back to the usual one. */
    suspend fun deleteTone(id: ToneId)
}

/** One number of an imported list. */
data class NumberListEntry(val number: PhoneNumber, val name: String?)

/** Looks numbers up in the imported lists. */
interface NumberLookup {
    /**
     * The entry for [number], or null. The number must be written as in the list once formatting is
     * removed, except that with [northAmerican] a leading `1` or `+1` makes no difference.
     */
    suspend fun lookup(kind: NumberListKind, number: PhoneNumber, northAmerican: Boolean = false): NumberListEntry?
}

/** Groups of saved choices that must not be loosened unnoticed. */
enum class GuardedArea { RecordingChoices, Places, PersonChoices, BlockingRules }

/** The saved places and the one the user says they are at. */
data class SavedPlaces(val places: List<Place>, val chosen: PlaceId?)

/**
 * The saved facts behind the recording rules. Anything that cannot be read is
 * [Reading.Unreadable], which the consent policy answers with no recording. Take consent facts from
 * here, not from the repositories, which show only what can be read.
 */
interface ConsentReadings {
    /** Unreadable also while recording settings or blocking rules cannot be read. */
    fun recordingRules(): Flow<Reading<RecordingRuleSettings>>

    /** Which calls to record automatically; unreadable as [recordingRules] is. */
    fun recordingSettings(): Flow<Reading<RecordingSettings>>

    fun blockingRules(): Flow<Reading<BlockingConfig>>

    fun places(): Flow<Reading<SavedPlaces>>

    /** The region the user set for a person. Unreadable while any person's choices are. */
    fun setRegion(person: PersonId): Flow<Reading<RegionCode?>>

    /** The groups with something unreadable that the user has not acknowledged. */
    fun unreadable(): Flow<Set<GuardedArea>>

    /**
     * The user knows that something in [area] cannot be read and goes on without it. The unreadable
     * rows are kept. Recording choices that were lost are saved as "do not record", for the user to
     * change.
     */
    suspend fun acknowledge(area: GuardedArea)
}
