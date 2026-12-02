// What the assistant says, and the opening of a call: a greeting followed by the recording notice.
// The notice is added to the user's greeting and never replaces it (DECISIONS.md).

package dev.smartdialer.domain.assistant

import dev.smartdialer.domain.recording.CallAudioChunk
import dev.smartdialer.domain.recording.NoticeAudio
import dev.smartdialer.domain.recording.SHORTEST_NOTICE
import dev.smartdialer.domain.rules.ContactStatus
import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.domain.speech.Voice
import dev.smartdialer.model.CallId
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.Greeting
import dev.smartdialer.model.GreetingKind
import dev.smartdialer.model.NoticeOccasion
import dev.smartdialer.model.ScreeningSettings
import dev.smartdialer.model.TakeMessageSettings
import dev.smartdialer.model.VoiceId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.transformWhile
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

/** Everything said to callers. English first (DECISIONS.md). */
data class AssistantScript(
    val screeningGreeting: String = "Hi, you are being screened.",
    val screeningRefusal: String = "Hi, you are being screened. I won’t record this call.",
    val messageGreeting: String = "Hi, I can’t take your call.",
    val messageRefusal: String =
        "Hi, I can’t take your call. I can’t record a message. Please send a text or call back. Goodbye.",
    val screeningInvitation: String = "Why are you calling?",
    val messageInvitation: String = "Please say your message now.",
    val stillThere: String = "Are you still there?",
    val pleaseHold: String = "Please hold on.",
    val leaveMessageNow: String = "They can’t answer right now. Please leave a message.",
    val unavailableGoodbye: String =
        "Sorry, they can’t take your call. Please send a text or call back. Goodbye.",
    val messageGoodbye: String = "Thank you. Goodbye.",
    val timeUpGoodbye: String = "That is all the time there is. Goodbye.",
    val whoIsThis: String = "Who is this?",
    val isItUrgent: String = "Is it urgent?",
    val tellMeMore: String = "Can you tell me more?",
    val oneMoment: String = "Just a moment, please hold.",
    val callYouBack: String = "I’ll call you back. Goodbye.",
    val leaveMessage: String = "Please leave a message.",
) {
    fun of(reply: Reply): String = when (reply) {
        Reply.WhoIsThis -> whoIsThis
        Reply.IsItUrgent -> isItUrgent
        Reply.TellMeMore -> tellMeMore
        Reply.OneMoment -> oneMoment
        Reply.CallYouBack -> callYouBack
        Reply.LeaveMessage -> leaveMessage
    }
}

/** The greeting of one call, before the notice. */
data class Opening(
    /** The user's own recording, if that is what is to be played. */
    val recording: FileRef?,
    /** The user's own words, if those are to be spoken. */
    val words: String?,
    /** The app's wording, used when there is neither, or neither can be played. */
    val standard: String,
    val voice: VoiceId?,
)

/** The greeting screening uses. */
fun screeningOpening(settings: ScreeningSettings, script: AssistantScript): Opening = Opening(
    recording = null,
    words = settings.script?.takeIf { it.isNotBlank() },
    standard = script.screeningGreeting,
    voice = settings.voice,
)

/** The greeting Take a Message uses for this caller. */
fun messageOpening(
    settings: TakeMessageSettings,
    contact: ContactStatus,
    voice: VoiceId?,
    script: AssistantScript,
): Opening {
    fun Greeting.isReady() = kind == GreetingKind.Spoken || recording != null
    // A contacts greeting that was switched on but never recorded leaves the one for everyone.
    val forContacts = contact == ContactStatus.Contact &&
        settings.contactsGreetingOn &&
        settings.contactsGreeting.isReady()
    val greeting = if (forContacts) settings.contactsGreeting else settings.greeting
    return Opening(
        recording = greeting.recording.takeIf { greeting.kind == GreetingKind.Recorded },
        words = greeting.text.takeIf { greeting.kind == GreetingKind.Spoken && it.isNotBlank() },
        standard = script.messageGreeting,
        voice = voice,
    )
}

/** The greeting the assistant chose for each call it has. */
class CallOpenings {
    private val openings = ConcurrentHashMap<CallId, Opening>()

    fun put(call: CallId, opening: Opening) {
        openings[call] = opening
    }

    fun of(call: CallId): Opening? = openings[call]

    fun remove(call: CallId) {
        openings.remove(call)
    }
}

/**
 * The sound of the recording notice, for the recording controller. For screening and Take a Message
 * the call's greeting comes first. The notice is always said in full, or the flow fails.
 */
class AssistantNoticeAudio(
    private val openings: CallOpenings,
    private val voice: Voice,
    private val recordings: GreetingRecordings,
    /** The voice chosen now, for a notice outside the assistant. */
    private val chosenVoice: () -> VoiceId?,
    private val script: AssistantScript = AssistantScript(),
    private val limits: AssistantLimits = AssistantLimits(),
) : NoticeAudio {
    override fun audio(call: CallId, occasion: NoticeOccasion, notice: String): Flow<CallAudioChunk> = flow {
        val opening = when (occasion) {
            NoticeOccasion.Recording -> null
            NoticeOccasion.Screening -> openings.of(call) ?: standard(script.screeningGreeting)
            NoticeOccasion.TakingMessage -> openings.of(call) ?: standard(script.messageGreeting)
        }
        if (opening != null) emitAll(greeting(opening))
        var length = Duration.ZERO
        val spoken = voice.callAudio(notice, opening?.voice ?: chosenVoice())
        emitAll(spoken.onEach { length += it.duration })
        // A greeting must not make up for a notice that made no sound.
        if (length < SHORTEST_NOTICE) throw EngineException(EngineProblem.Failed)
    }

    private fun standard(words: String) = Opening(null, null, words, chosenVoice())

    private fun greeting(opening: Opening): Flow<CallAudioChunk> {
        val standard = voice.callAudio(opening.standard, opening.voice)
        val recording = opening.recording
        val words = opening.words
        return when {
            recording != null -> recorded(recording).orElse(standard)
            words != null -> voice.callAudio(words, opening.voice).orElse(standard)
            else -> standard
        }
    }

    private fun recorded(file: FileRef): Flow<CallAudioChunk> = flow {
        var length = Duration.ZERO
        emitAll(
            recordings.read(file).transformWhile {
                length += it.duration
                val fits = length <= limits.greeting
                if (fits) emit(it)
                fits
            },
        )
    }
}
