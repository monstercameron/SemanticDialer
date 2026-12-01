// Live captions (F087): the other person's words on the call screen as they are said. Whether they
// may be heard is decided by the recording rules, in `core:domain`, never here.

package dev.smartdialer.feature.calls.captions

import androidx.compose.runtime.Immutable
import dev.smartdialer.domain.recording.ConsentReason
import dev.smartdialer.feature.calls.recording.RecordingPause
import dev.smartdialer.model.CallId
import kotlinx.coroutines.flow.StateFlow

/** What a call screen shows about captions on one call. The UI words it. */
@Immutable
sealed interface CaptionsUi {
    /** The user has not turned them on. */
    data object Off : CaptionsUi

    /** On, and waiting for the call to connect or for what the rules need to know. */
    data object Waiting : CaptionsUi

    /** The recording notice is being spoken. Nothing is heard yet. */
    data object Telling : CaptionsUi

    /**
     * Words are being written down. While [recording] is true they are those of a recording, which is
     * saved; otherwise nothing is. [noticeGiven] is false only where every side is one-party.
     */
    data class On(val recording: Boolean, val noticeGiven: Boolean) : CaptionsUi

    /** The recording rules do not allow it. */
    data class Blocked(val reason: ConsentReason) : CaptionsUi

    /** The notice did not play to its end, so nothing was heard. */
    data object NoticeFailed : CaptionsUi

    /** The other person cannot be heard on this call now. */
    data class Paused(val why: RecordingPause) : CaptionsUi

    /** No live transcription model has been imported. */
    data object NoModel : CaptionsUi

    /** They stopped by themselves. */
    data object Stopped : CaptionsUi
}

/** The captions of real calls. Their words come through the call screen's live transcripts. */
interface LiveCaptions {
    /** The calls that have something to show. A call that is not here has them off. */
    val captions: StateFlow<Map<CallId, CaptionsUi>>

    /** The captions button: turns them on or off for [call]. */
    fun toggleCaptions(call: CallId)
}
