// What the call screens say about the assistant and about typed lines.

package dev.smartdialer.feature.calls.assistant

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import dev.smartdialer.domain.assistant.AssistantFailure
import dev.smartdialer.domain.assistant.AssistantMode
import dev.smartdialer.domain.assistant.AssistantOutcome
import dev.smartdialer.domain.assistant.AssistantState
import dev.smartdialer.domain.assistant.NotStartedReason
import dev.smartdialer.domain.assistant.Reply
import dev.smartdialer.domain.assistant.RingReason
import dev.smartdialer.domain.assistant.TypeRefusal
import dev.smartdialer.domain.assistant.TypedFailure
import dev.smartdialer.domain.assistant.TypedStatus
import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.feature.calls.R
import dev.smartdialer.feature.calls.ui.reasonText
import dev.smartdialer.ui.format.listText

/** Why the assistant did not take the call of [state], or null when it did. */
internal fun refusalOf(state: AssistantState?): NotStartedReason? {
    val outcome = (state?.phase as? dev.smartdialer.domain.assistant.AssistantPhase.Over)?.outcome
    return (outcome as? AssistantOutcome.NotStarted)?.reason
}

@Composable
internal fun notStartedText(mode: AssistantMode, reason: NotStartedReason): String {
    val feature = stringResource(
        if (mode == AssistantMode.Screening) R.string.calls_assistant_screening else R.string.calls_assistant_message,
    )
    val why = when (reason) {
        NotStartedReason.Busy -> stringResource(R.string.calls_assistant_why_busy)
        NotStartedReason.Emergency -> stringResource(R.string.calls_assistant_why_emergency)
        NotStartedReason.NotRingingIncoming -> stringResource(R.string.calls_assistant_why_not_ringing)
        NotStartedReason.Contact -> stringResource(R.string.calls_assistant_why_contact)
        NotStartedReason.NeverScreened -> stringResource(R.string.calls_assistant_why_never)
        NotStartedReason.VoiceUnavailable -> stringResource(R.string.calls_assistant_why_voice)
        NotStartedReason.AnswerFailed -> stringResource(R.string.calls_assistant_why_answer)
        is NotStartedReason.Paused -> pauseText(reason.reason)
    }
    return stringResource(R.string.calls_assistant_not_started, feature, why)
}

@Composable
internal fun pauseText(reason: PauseReason): String = stringResource(
    when (reason) {
        PauseReason.Unknown -> R.string.calls_pause_reason_unknown
        PauseReason.NotDefaultDialer -> R.string.calls_pause_reason_dialer
        PauseReason.PermissionMissing -> R.string.calls_pause_reason_permission
        PauseReason.ShizukuNotRunning -> R.string.calls_pause_reason_shizuku
        PauseReason.NoCallAudio -> R.string.calls_pause_reason_hearing
        PauseReason.NoSpeechIntoCalls -> R.string.calls_pause_reason_speaking
        PauseReason.ModelMissing -> R.string.calls_pause_reason_model
        is PauseReason.DependencyPaused -> R.string.calls_pause_reason_dependency
    },
)

@Composable
internal fun ringText(reason: RingReason): String = when (reason) {
    RingReason.CallerAnswered -> stringResource(R.string.calls_assistant_ring_answered)

    RingReason.CallerSilent -> stringResource(R.string.calls_assistant_ring_silent)

    RingReason.TimeLimit -> stringResource(R.string.calls_assistant_ring_time)

    is RingReason.RecordingRefused ->
        stringResource(R.string.calls_assistant_ring_refused, reasonText(reason.reason))

    is RingReason.Failed -> stringResource(R.string.calls_assistant_ring_failed, failureText(reason.failure))

    RingReason.Emergency -> stringResource(R.string.calls_assistant_ring_emergency)

    RingReason.CouldNotEnd -> stringResource(R.string.calls_assistant_ring_not_ended)
}

@Composable
private fun failureText(failure: AssistantFailure): String = stringResource(
    when (failure) {
        AssistantFailure.SpeechFailed -> R.string.calls_assistant_failed_speech
        AssistantFailure.NoticeFailed -> R.string.calls_assistant_failed_notice
        AssistantFailure.NoticeTimedOut -> R.string.calls_assistant_failed_notice
        AssistantFailure.CannotSpeak -> R.string.calls_pause_reason_speaking
        AssistantFailure.CannotMute -> R.string.calls_assistant_failed_mute
        AssistantFailure.RecordingStopped -> R.string.calls_assistant_failed_recording
        AssistantFailure.CaptureFailed -> R.string.calls_assistant_failed_hearing
        AssistantFailure.TranscriptFailed -> R.string.calls_assistant_failed_transcript
        AssistantFailure.StorageFailed -> R.string.calls_assistant_failed_storage
        AssistantFailure.Unexpected -> R.string.calls_assistant_failed_unexpected
    },
)

internal fun replyLabel(reply: Reply): Int = when (reply) {
    Reply.WhoIsThis -> R.string.calls_screening_reply_who
    Reply.IsItUrgent -> R.string.calls_screening_reply_urgent
    Reply.TellMeMore -> R.string.calls_screening_reply_more
    Reply.OneMoment -> R.string.calls_screening_reply_moment
    Reply.CallYouBack -> R.string.calls_screening_reply_call_back
    Reply.LeaveMessage -> R.string.calls_screening_reply_message
}

@Composable
internal fun typeRefusalText(refusal: TypeRefusal): String = when (refusal) {
    TypeRefusal.Blank -> stringResource(R.string.calls_typing_blank)
    TypeRefusal.TooLong -> stringResource(R.string.calls_typing_too_long)
    TypeRefusal.CallNotConnected -> stringResource(R.string.calls_typing_not_connected)
    TypeRefusal.Emergency -> stringResource(R.string.calls_typing_emergency)
    TypeRefusal.AssistantHasCall -> stringResource(R.string.calls_typing_assistant)
    is TypeRefusal.Paused -> stringResource(R.string.calls_typing_paused, pauseText(refusal.reason))
}

/** What is said under a typed line, or null for one that was spoken in full. */
@Composable
internal fun typedStatusText(status: TypedStatus): String? = when (status) {
    TypedStatus.Waiting -> stringResource(R.string.calls_typed_waiting)

    TypedStatus.Speaking -> stringResource(R.string.calls_typed_speaking)

    TypedStatus.Spoken -> null

    TypedStatus.Cancelled -> stringResource(R.string.calls_typed_cancelled)

    is TypedStatus.Failed -> when (val reason = status.reason) {
        TypedFailure.Unavailable -> stringResource(R.string.calls_typed_unavailable)

        TypedFailure.Interrupted -> stringResource(R.string.calls_typed_interrupted)

        TypedFailure.PlaybackFailed -> stringResource(R.string.calls_typed_failed)

        TypedFailure.TimedOut -> stringResource(R.string.calls_typed_timed_out)

        TypedFailure.VoiceUnavailable -> stringResource(R.string.calls_typed_voice)

        is TypedFailure.UnsupportedWords ->
            stringResource(
                R.string.calls_typed_words,
                listText(reason.words, LocalConfiguration.current.locales[0], isolateItems = true),
            )

        TypedFailure.CallEnded -> stringResource(R.string.calls_typed_ended)

        TypedFailure.CallNotConnected -> stringResource(R.string.calls_typing_not_connected)

        TypedFailure.Emergency -> stringResource(R.string.calls_typing_emergency)

        TypedFailure.EarlierLineFailed -> stringResource(R.string.calls_typed_earlier)
    }
}
