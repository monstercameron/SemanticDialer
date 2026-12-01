package dev.smartdialer.feature.calls.recording

import dev.smartdialer.model.CallId
import dev.smartdialer.model.NoticeOccasion
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * What the call screens may ask about recording the calls of one phone. Whether recording is
 * allowed, and the notice, are decided by `core:domain`'s recording controller, never here.
 */
interface CallRecorder {
    /** What to show for a call that [states] has nothing on. */
    val absent: RecordingUi

    /** The calls that have something to show. */
    val states: StateFlow<Map<CallId, RecordingUi>>

    /** The Record button: stops what is running, or asks to record again. */
    fun toggle(call: CallId)

    /** The assistant takes [call]; its opening gives the notice for this [occasion]. */
    fun assist(call: CallId, occasion: NoticeOccasion)

    /** Brings recording into line with the calls now, without waiting for the next update. */
    fun refresh()

    /** Whether recording was ever allowed to start for [call]. */
    fun wasRecorded(call: CallId): Boolean
}

/**
 * For a phone that has not been shown to record calls or to speak the notice into them, which is
 * every real phone today. It records nothing, speaks nothing and never claims a notice.
 */
object UnavailableRecorder : CallRecorder {
    override val absent: RecordingUi = RecordingUi.Unavailable

    override val states: StateFlow<Map<CallId, RecordingUi>> =
        MutableStateFlow(emptyMap<CallId, RecordingUi>()).asStateFlow()

    override fun toggle(call: CallId) = Unit

    override fun assist(call: CallId, occasion: NoticeOccasion) = Unit

    override fun refresh() = Unit

    override fun wasRecorded(call: CallId): Boolean = false
}
