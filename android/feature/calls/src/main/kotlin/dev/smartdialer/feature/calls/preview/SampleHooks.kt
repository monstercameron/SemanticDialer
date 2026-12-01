// The few sample choices that no repository holds yet, read from the old shared state. This is the
// only file of the call pages that touches it; delete it with AppState (ARCHITECTURE.md wave 7).

package dev.smartdialer.feature.calls.preview

import androidx.compose.runtime.snapshotFlow
import dev.smartdialer.designsystem.ThemeSettings
import dev.smartdialer.model.CallId
import dev.smartdialer.model.SAMPLE_ID_PREFIX
import dev.smartdialer.ui.data.AppState
import kotlinx.coroutines.flow.Flow

internal class SampleHooks(private val app: AppState) {
    /** The simulated phone's setting for whether it can speak into calls. */
    fun canSpeakNotice(): Boolean = app.places.canSpeakNotice

    val speaking: Flow<Boolean> = snapshotFlow(::canSpeakNotice)

    /** The theme in use, including a light or dark preview for screenshots. */
    val theme: ThemeSettings get() = app.shownTheme

    /**
     * Wide windows show call notes beside the after-call page, so they must belong to that call or
     * not appear. [notes] is null when the call left nothing to show.
     */
    fun showEndedCall(notes: CallId?) {
        val key = notes?.value?.removePrefix(SAMPLE_ID_PREFIX)
        app.endedCallId = key
        if (key != null) app.callId = key
    }
}
