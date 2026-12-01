// What the assistant needs from the app beyond the existing domain contracts. See CallAssistant for
// how the app connects them. All are called on the assistant's dispatcher and must be main-safe.

package dev.smartdialer.domain.assistant

import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.domain.data.NoConsentException
import dev.smartdialer.domain.data.SettingsStore
import dev.smartdialer.domain.data.TranscriptRepository
import dev.smartdialer.domain.platform.IdSource
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.domain.recording.CallAudioCapture
import dev.smartdialer.domain.recording.CallAudioChunk
import dev.smartdialer.domain.recording.CallAudioInjector
import dev.smartdialer.domain.recording.RecordingController
import dev.smartdialer.domain.recording.RecordingGrant
import dev.smartdialer.domain.speech.SpeechToText
import dev.smartdialer.domain.speech.Voice
import dev.smartdialer.domain.telecom.EmergencyNumbers
import dev.smartdialer.domain.telecom.TelecomGateway
import dev.smartdialer.model.CallId
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.MessageOrigin
import dev.smartdialer.model.Party
import dev.smartdialer.model.ScreeningSettings
import dev.smartdialer.model.TakeMessageSettings
import kotlinx.coroutines.flow.Flow
import java.time.Duration
import java.time.Instant

/**
 * Whether the assistant can work on a call: the feature is on, this phone was proven to speak into
 * the call and hear the caller, and the models it needs are there. Null when it can.
 */
fun interface AssistantAbilities {
    fun blocker(call: CallId, mode: AssistantMode): PauseReason?
}

/** Gets the user's attention for a call the assistant has already answered. */
interface UserAlert {
    /** Rings and shows the call until [stop]. Asking again only changes the reason. */
    fun ring(call: CallId, reason: RingReason)

    fun stop(call: CallId)
}

/** What a saved message or screening starts with. */
data class HeardHeader(val call: CallId, val party: Party, val origin: MessageOrigin, val receivedAt: Instant)

/** What a message or screening turned out to hold. */
data class HeardContents(
    /** The length of the saved audio; without any, how long the caller was heard. */
    val duration: Duration,
    /** The caller's words that were saved while recording was allowed, or null for none. */
    val transcript: String?,
    /** False when something broke before the end. */
    val complete: Boolean,
    /** False when words may be missing from [transcript]; the saved audio can be transcribed again. */
    val transcriptComplete: Boolean,
    /** The user took the call, so there is nothing new to read. */
    val answeredByUser: Boolean,
)

/** Where messages and screenings are saved, as `VoiceMessage`s with their consent record. */
fun interface AssistantArchive {
    /**
     * Makes an unfinished entry, with `grant.consent` as its proof, before anything is written.
     * Throws [NoConsentException] when the grant no longer allows it.
     */
    suspend fun open(grant: RecordingGrant, header: HeardHeader): HeardEntry
}

/**
 * One saved message. Exactly one of [finish] and [discard] is called, once. Words are saved
 * separately, as transcript lines of the call.
 */
interface HeardEntry {
    /**
     * Saves [audio] as it arrives and returns when it completes. Throws when it cannot be saved.
     * Called at most once, and not at all for a screening whose audio is not to be kept; after
     * "Please leave a message" it is called then.
     */
    suspend fun keepAudio(audio: Flow<CallAudioChunk>)

    suspend fun finish(contents: HeardContents)

    /** Nothing worth keeping was heard: removes the entry and any sound. */
    suspend fun discard()
}

/** Adds what the assistant did to the call history. */
fun interface AssistantHistory {
    suspend fun record(report: AssistantReport)
}

/** The Report spam button: remembers the caller as spam and blocks them as the app sees fit. */
fun interface SpamReports {
    suspend fun report(call: CallId, party: Party)
}

/** The sound of the greetings the user recorded. */
fun interface GreetingRecordings {
    fun read(file: FileRef): Flow<CallAudioChunk>
}

/** Keeps, where it outlasts the process, which call the assistant is about to answer. */
fun interface CallOwnership {
    /**
     * True only once a later process is certain to know the call as the assistant's. The call is not
     * answered otherwise. The assistant limits the wait, so this must give way to cancellation.
     */
    suspend fun keep(call: CallId): Boolean
}

/** Everything the assistant works with. */
class AssistantPorts(
    val telecom: TelecomGateway,
    /** Asked before the assistant answers. */
    val ownership: CallOwnership,
    /** The same controller the app uses for recording. The app reports each call's conditions. */
    val recorder: RecordingController,
    val voice: Voice,
    val speechToText: SpeechToText,
    /** Speaks with the microphone muted. Share its [SpeechTurns] with the recorder's injector. */
    val injector: CallAudioInjector,
    /** The caller's side of a call. */
    val capture: CallAudioCapture,
    val transcripts: TranscriptRepository,
    val archive: AssistantArchive,
    val history: AssistantHistory,
    val alert: UserAlert,
    val spam: SpamReports,
    val abilities: AssistantAbilities,
    val emergency: EmergencyNumbers,
    val screening: SettingsStore<ScreeningSettings>,
    val takeMessage: SettingsStore<TakeMessageSettings>,
    /** The same object the recorder's [AssistantNoticeAudio] reads. */
    val openings: CallOpenings,
    val ids: IdSource,
    val time: TimeSource,
    val script: AssistantScript = AssistantScript(),
    val limits: AssistantLimits = AssistantLimits(),
    val missedWords: (Duration) -> String,
)
