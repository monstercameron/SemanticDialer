package dev.smartdialer.feature.calls.preview

import androidx.compose.runtime.Immutable
import dev.smartdialer.domain.recording.ConsentReason
import dev.smartdialer.feature.calls.recording.RecordingUi

/** Where the assistant's conversation stands under the recording rules. */
@Immutable
internal sealed interface ScreeningStage {
    /** This phone cannot speak into calls, so nothing is said or recorded. */
    data object Paused : ScreeningStage

    /** The notice is being given, or recording has not started. Nothing is saved. */
    data object Telling : ScreeningStage

    /** The notice was given and the caller stayed. [on] is false once the user stopped recording. */
    data class Recording(val on: Boolean, val noticeGiven: Boolean) : ScreeningStage

    /** The rules say not to record. */
    data class Refused(val reason: ConsentReason) : ScreeningStage
}

internal fun screeningStage(canSpeak: Boolean, recording: RecordingUi): ScreeningStage = when {
    !canSpeak -> ScreeningStage.Paused

    recording is RecordingUi.Blocked -> ScreeningStage.Refused(recording.reason)

    recording is RecordingUi.On -> ScreeningStage.Recording(on = true, noticeGiven = recording.noticeGiven)

    recording is RecordingUi.Stopped && recording.hadRecorded ->
        ScreeningStage.Recording(on = false, noticeGiven = true)

    else -> ScreeningStage.Telling
}
