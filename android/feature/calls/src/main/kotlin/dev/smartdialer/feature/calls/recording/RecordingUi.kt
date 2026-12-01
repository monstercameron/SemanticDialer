package dev.smartdialer.feature.calls.recording

import androidx.compose.runtime.Immutable
import dev.smartdialer.domain.recording.ConsentReason
import dev.smartdialer.domain.recording.RecordingState
import dev.smartdialer.model.ConsentRecord

/** What a call screen shows about recording one call. The UI words it. */
@Immutable
sealed interface RecordingUi {
    /** Calls of this phone cannot be recorded at all. Nothing is said or saved. */
    data object Unavailable : RecordingUi

    /** Nobody has asked to record. */
    data object Off : RecordingUi

    /** Asked for, and waiting for the call to connect. */
    data object Waiting : RecordingUi

    /** The notice is being spoken. Nothing is recorded yet. */
    data object Telling : RecordingUi

    /** Recording. [noticeGiven] is false only where every side is one-party. */
    data class On(val noticeGiven: Boolean) : RecordingUi

    /** The rules do not allow it. */
    data class Blocked(val reason: ConsentReason) : RecordingUi

    /** The notice did not play to its end, so nothing was recorded for it. */
    data object NoticeFailed : RecordingUi

    /** The user stopped it. [hadRecorded] is false when the notice had not finished. */
    data class Stopped(val hadRecorded: Boolean) : RecordingUi
}

/** Whether the Record button can do anything. */
val RecordingUi.canToggle: Boolean
    get() = this !is RecordingUi.Unavailable && this !is RecordingUi.Blocked

/** Whether the Record button stops something, as opposed to asking to record. */
val RecordingUi.isRunning: Boolean
    get() = this is RecordingUi.On || this == RecordingUi.Telling || this == RecordingUi.Waiting

/**
 * The words for [state]. [hadRecorded] says whether recording was ever allowed to start on this
 * call, and [recorded] the same once the call has ended.
 */
internal fun recordingUi(state: RecordingState, hadRecorded: Boolean): RecordingUi = when (state) {
    RecordingState.Idle -> RecordingUi.Off
    RecordingState.Waiting -> RecordingUi.Waiting
    is RecordingState.GivingNotice -> RecordingUi.Telling
    is RecordingState.Recording -> RecordingUi.On(state.grant.consent is ConsentRecord.NoticeGiven)
    is RecordingState.Blocked -> RecordingUi.Blocked(state.decision.reason)
    RecordingState.NoticeFailed -> RecordingUi.NoticeFailed
    RecordingState.Stopped -> RecordingUi.Stopped(hadRecorded)
    is RecordingState.Ended -> RecordingUi.Off
}
