// What the assistant is asked to do, what it shows while it does it, and how it ends. The UI words
// all of it; the only text here is what is spoken to callers (see AssistantScript).

package dev.smartdialer.domain.assistant

import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.domain.recording.ConsentReason
import dev.smartdialer.domain.rules.ContactStatus
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.ConsentRecord
import dev.smartdialer.model.LineId
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonScreening
import dev.smartdialer.model.Speaker
import java.time.Duration
import java.time.Instant

/** Which conversation the assistant is having. */
enum class AssistantMode { Screening, TakingMessage }

/** Why a message is being taken. */
enum class MessageTrigger {
    /** The user declined the call. If no message can be taken, the call is declined as asked. */
    Declined,

    /** Nobody answered in time. */
    Missed,

    /** One of the user's call rules says so. */
    Rule,
}

/** What the assistant was asked to do with a ringing call. */
sealed interface AssistantTask {
    /** Screens the call. [automatic] when no one pressed Screen. */
    data class Screen(val automatic: Boolean = false) : AssistantTask

    data class TakeMessage(val trigger: MessageTrigger) : AssistantTask
}

/** What the app knows about a caller. */
data class CallerFacts(
    val contact: ContactStatus = ContactStatus.Unknown,
    val likelySpam: Boolean = false,
    /** An emergency number was called lately, so this may be the call back. */
    val possibleEmergencyCallback: Boolean = false,
    /** The user's own choice about screening this caller, or null when they made none. */
    val screening: PersonScreening? = null,
)

/** The reply buttons of screening. Report spam is [CallAssistant.reportSpam]. */
enum class Reply {
    WhoIsThis,
    IsItUrgent,
    TellMeMore,
    OneMoment,

    /** Says so and ends the call. */
    CallYouBack,

    /** Says so and goes on as Take a Message. */
    LeaveMessage,
}

/** Why the assistant did not take a call. The call was left ringing, or declined if asked. */
sealed interface NotStartedReason {
    /** The assistant has a call, or another call is under way. */
    data object Busy : NotStartedReason

    /** An emergency call or callback is involved, or may be. */
    data object Emergency : NotStartedReason

    data object NotRingingIncoming : NotStartedReason

    /** Contacts are never screened automatically, nor is anyone who may be one. */
    data object Contact : NotStartedReason

    /** The user chose never to screen this caller. */
    data object NeverScreened : NotStartedReason

    /** The feature cannot work now. */
    data class Paused(val reason: PauseReason) : NotStartedReason

    /** No voice can say the recording notice. */
    data object VoiceUnavailable : NotStartedReason

    /** The call could not be answered. */
    data object AnswerFailed : NotStartedReason
}

/** What broke on a call the assistant had answered. The user is rung. */
enum class AssistantFailure {
    /** Words could not be made or did not reach the caller. */
    SpeechFailed,

    /** The recording notice did not play to its end. */
    NoticeFailed,

    /** Recording was not allowed to start in time. */
    NoticeTimedOut,

    /** This phone cannot speak into this call. */
    CannotSpeak,

    /** The microphone could not be turned off. */
    CannotMute,

    /** The permission to record was withdrawn. */
    RecordingStopped,

    /** The caller could not be heard. */
    CaptureFailed,

    /** The caller's words could not be written down, which screening needs. */
    TranscriptFailed,

    StorageFailed,
    Unexpected,
}

/** Why the assistant stepped back without anyone asking it to. */
enum class InterruptReason { Held, OtherCall, Emergency }

/** Why the user is being rung about a call the assistant answered. */
sealed interface RingReason {
    /** The caller said who they are. */
    data object CallerAnswered : RingReason

    data object CallerSilent : RingReason

    data object TimeLimit : RingReason

    /** Screening will not record this call, so it rings. */
    data class RecordingRefused(val reason: ConsentReason) : RingReason

    data class Failed(val failure: AssistantFailure) : RingReason

    /** The call turned out to be an emergency callback. It is never ended by the assistant. */
    data object Emergency : RingReason

    /** The phone did not end the call when asked. */
    data object CouldNotEnd : RingReason
}

/** How the assistant's part in a call ended. */
sealed interface AssistantOutcome {
    data class NotStarted(val reason: NotStartedReason) : AssistantOutcome

    /** The user answered. */
    data object TakenOver : AssistantOutcome

    /** The call ended other than by the assistant or its buttons, usually because the caller hung up. */
    data object CallerLeft : AssistantOutcome

    /** The user pressed Hang up. */
    data object HungUp : AssistantOutcome

    data object SpamReported : AssistantOutcome

    data object MessageTaken : AssistantOutcome

    /** The caller stayed but nothing was heard. */
    data object NothingSaid : AssistantOutcome

    /** "I'll call you back" ended the call. */
    data object EndedByReply : AssistantOutcome

    /** No message could be recorded: the caller was told and the call ended. */
    data class Declined(val reason: ConsentReason) : AssistantOutcome

    /** The user was rung and did not answer. */
    data object Unanswered : AssistantOutcome

    /** A likely spam caller said nothing. */
    data object SilentCaller : AssistantOutcome

    data class Failed(val failure: AssistantFailure) : AssistantOutcome

    data class Interrupted(val reason: InterruptReason) : AssistantOutcome
}

/** Where the assistant is. */
sealed interface AssistantPhase {
    /** Checking that it can work, before the call is answered. */
    data object Preparing : AssistantPhase

    data object Answering : AssistantPhase

    /** The greeting and the recording notice. Nothing is recorded. */
    data object GivingNotice : AssistantPhase

    data object Speaking : AssistantPhase

    data object Listening : AssistantPhase

    data class RingingUser(val reason: RingReason) : AssistantPhase

    /** Saying goodbye and ending the call. */
    data object Ending : AssistantPhase

    data class Over(val outcome: AssistantOutcome) : AssistantPhase
}

/** One line of the conversation as shown. [at] counts from the start of the call. */
data class AssistantLine(
    val id: LineId,
    val speaker: Speaker,
    val text: String,
    val at: Duration,
    /** False while the words are still being worked out. */
    val final: Boolean = true,
)

/** What the screening page draws. */
data class AssistantState(
    val call: CallId,
    val task: AssistantTask,
    val mode: AssistantMode,
    val phase: AssistantPhase = AssistantPhase.Preparing,
    val lines: List<AssistantLine> = emptyList(),
    /** What is said now is being heard under a permission to record. */
    val recording: Boolean = false,
    val repliesAllowed: Boolean = false,
    /** The user's choice to show the caller's words. */
    val showTranscript: Boolean = true,
    /** The caller's words can no longer be written down. */
    val transcriptFailed: Boolean = false,
    /** Set when the rules refused to record. */
    val refusal: ConsentReason? = null,
) {
    val isOver: Boolean get() = phase is AssistantPhase.Over
}

/** What the history keeps about a call the assistant answered. */
data class AssistantReport(
    val call: CallId,
    val party: Party,
    val kind: CallKind,
    /** When the assistant answered. */
    val answeredAt: Instant,
    /** How long the assistant had the call. */
    val duration: Duration,
    val mode: AssistantMode,
    val outcome: AssistantOutcome,
    /** Why recording was allowed, or null when nothing was allowed to be recorded. */
    val consent: ConsentRecord?,
    /** A message or screening transcript was saved. */
    val messageKept: Boolean,
    /** What broke on the way, even if the call then ended another way. */
    val failure: AssistantFailure? = null,
)

/** Every wait the assistant has, so that a caller is never left on a silent line. */
data class AssistantLimits(
    /** How long a call rings before a message is taken. */
    val missedAfter: Duration = Duration.ofSeconds(25),
    val preparing: Duration = Duration.ofSeconds(5),
    /** How long keeping that the call is the assistant's may take. After that the phone rings. */
    val marking: Duration = Duration.ofSeconds(2),
    val answering: Duration = Duration.ofSeconds(10),
    /** The greeting and the notice together. */
    val notice: Duration = Duration.ofSeconds(90),
    /** A longer recorded greeting is cut here. The notice still follows. */
    val greeting: Duration = Duration.ofSeconds(60),
    /** One spoken sentence. */
    val speech: Duration = Duration.ofSeconds(30),
    /** A caller who says nothing is asked whether they are there, and after as long again given up. */
    val firstSilence: Duration = Duration.ofSeconds(8),
    /** Automatic screening: a pause this long ends the caller's answer. */
    val answerPause: Duration = Duration.ofSeconds(4),
    /** Automatic screening: the user is rung by now even if the caller is still talking. */
    val longestAnswer: Duration = Duration.ofSeconds(45),
    /** Screening that the user takes part in: how long a silence may be. */
    val watchedSilence: Duration = Duration.ofSeconds(20),
    val screening: Duration = Duration.ofMinutes(2),
    /** A pause this long ends a message. */
    val messageSilence: Duration = Duration.ofSeconds(10),
    val message: Duration = Duration.ofMinutes(3),
    val ringUser: Duration = Duration.ofSeconds(30),
    /** No sound at all from the capture for this long means it has failed. */
    val captureStall: Duration = Duration.ofSeconds(8),
    /** How long unfinished words and audio may take to be saved. */
    val flush: Duration = Duration.ofSeconds(2),
)
