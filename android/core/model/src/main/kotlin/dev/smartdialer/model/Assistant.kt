package dev.smartdialer.model

import java.time.Duration
import java.time.Instant

/** What happens when someone who is not a contact calls. */
enum class UnknownCallerAction { Screen, Ask, Ring }

/** What happens when a likely spam caller rings. */
enum class SpamCallerAction { Screen, HangUp, Ring }

/** How the assistant screens calls. */
data class ScreeningSettings(
    val unknownCallers: UnknownCallerAction = UnknownCallerAction.Ask,
    val spamCallers: SpamCallerAction = SpamCallerAction.HangUp,
    /** Null means the phone's own system voice. */
    val voice: VoiceId? = null,
    /** The user's own opening words. Null means the app's wording. */
    val script: String? = null,
    val liveTranscript: Boolean = true,
    val saveAudio: Boolean = false,
)

/** Whether a greeting is the user's own recording or typed words spoken by a voice. */
enum class GreetingKind { Recorded, Spoken }

/**
 * A greeting for callers. Both forms are kept, so switching [kind] loses nothing. The recording
 * notice is added to it when it is played and is not part of it.
 */
data class Greeting(
    val kind: GreetingKind = GreetingKind.Recorded,
    val recording: FileRef? = null,
    /** The length of the recorded greeting, or null before one is recorded. */
    val recordingLength: Duration? = null,
    /** The words to speak. Empty means the app's own wording. */
    val text: String = "",
)

/** When the app takes a message, and what it says. */
data class TakeMessageSettings(
    val onMissed: Boolean = true,
    val onDeclined: Boolean = true,
    val greeting: Greeting = Greeting(),
    /** Whether contacts get [contactsGreeting] instead of [greeting]. */
    val contactsGreetingOn: Boolean = false,
    val contactsGreeting: Greeting = Greeting(),
)

/** Where a voice message came from. */
enum class MessageOrigin { TakenHere, Screened, CarrierVoicemail }

/** A message a caller left. */
data class VoiceMessage(
    val id: MessageId,
    val party: Party,
    val receivedAt: Instant,
    val duration: Duration,
    val origin: MessageOrigin,
    val unread: Boolean = true,
    val transcript: String? = null,
    val audio: FileRef? = null,
    /** The call it was left on, when this app handled that call. */
    val call: CallId? = null,
    /** Set for a message this app recorded. */
    val consent: ConsentRecord? = null,
)

/** The text replies offered when declining a call, as the user wrote them. */
data class ReplySettings(val messages: List<String> = emptyList())
