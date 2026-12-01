// What a screen reader is told when a call changes. Only these say changes of state; running
// timers are never announced.

package dev.smartdialer.feature.calls.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.smartdialer.feature.calls.R
import dev.smartdialer.feature.calls.recording.RecordingUi
import dev.smartdialer.feature.calls.state.CallsView
import dev.smartdialer.model.RttProblem
import dev.smartdialer.model.RttSession
import dev.smartdialer.ui.a11y.Announcement

/**
 * Says the state of the front call and who it is, what recording does and what real-time text does,
 * each when it changes. Keep one composed for as long as the call pages are shown, whichever of them
 * is in front, so that nothing is missed while a page changes.
 */
@Composable
internal fun CallAnnouncements(view: CallsView, modifier: Modifier = Modifier) {
    val front = view.front ?: return
    Column(modifier) {
        Announcement(stringResource(R.string.calls_announce_call, stateWords(front.state), titleText(front.title)))
        Announcement(recordingAnnouncement(view.recording))
        Announcement(textAnnouncement(view.rtt), urgent = view.rtt.request != null)
    }
}

/** What recording is doing, in words that do not tick. Empty while there is nothing to tell. */
@Composable
private fun recordingAnnouncement(recording: RecordingUi): String {
    val off = R.string.calls_recording_off_title

    @Composable
    fun said(title: Int, detail: String) =
        stringResource(R.string.calls_announce_recording, stringResource(title), detail)

    return when (recording) {
        RecordingUi.Unavailable, RecordingUi.Off -> ""

        RecordingUi.Waiting -> said(off, stringResource(R.string.calls_recording_waiting_detail))

        // The notice itself is being spoken into the call, so it is not said over.
        RecordingUi.Telling -> said(
            R.string.calls_recording_telling_title,
            stringResource(R.string.calls_recording_telling_short),
        )

        is RecordingUi.On -> stringResource(R.string.calls_recording_on_title)

        is RecordingUi.Blocked -> said(off, reasonText(recording.reason))

        is RecordingUi.Paused -> said(R.string.calls_recording_unavailable_title, pauseText(recording.why))

        is RecordingUi.CutShort -> said(R.string.calls_recording_stopped_title, pauseText(recording.why))

        RecordingUi.NoticeFailed -> said(off, stringResource(R.string.calls_recording_failed_detail))

        is RecordingUi.Stopped -> if (recording.hadRecorded) {
            stringResource(R.string.calls_recording_stopped_title)
        } else {
            said(off, stringResource(R.string.calls_recording_stopped_early))
        }
    }
}

@Composable
private fun textAnnouncement(rtt: RttSession): String {
    val problem = rtt.problem
    return when {
        rtt.request != null -> stringResource(R.string.calls_text_request)
        problem != null -> stringResource(problemText(problem))
        rtt.asking -> stringResource(R.string.calls_text_asking)
        rtt.active -> stringResource(R.string.calls_text_on)
        rtt.ended -> stringResource(R.string.calls_text_ended)
        else -> ""
    }
}

internal fun problemText(problem: RttProblem): Int = when (problem) {
    RttProblem.Declined -> R.string.calls_text_declined
    RttProblem.TimedOut -> R.string.calls_text_timed_out
    RttProblem.Failed -> R.string.calls_text_failed
    RttProblem.SendFailed -> R.string.calls_text_send_failed
}
