// What the app knows about real calls beyond the phone itself. The app provides it around the real
// call screen, because this module may not depend on screening, storage or portraits.

package dev.smartdialer.feature.calls

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import dev.smartdialer.feature.calls.assistant.LiveAssistant
import dev.smartdialer.feature.calls.state.CallSupport
import dev.smartdialer.model.CallId
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.TranscriptLine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What screening found about a caller. */
@Immutable
data class CallerSignals(
    /** The number is on an imported spam list and the user wants to be warned. */
    val likelySpam: Boolean = false,
    /** The name of the file that lists it as spam. */
    val spamSource: String? = null,
    /** A name from an imported list. It is not a contact's name, so it is shown with its source. */
    val listedName: String? = null,
    val listedNameSource: String? = null,
)

/** A caller's own saved portrait, and how to draw it. */
@Immutable
class CallerPicture(
    val portrait: Portrait,
    /** What typography draws, and the name written over a picture. */
    val name: String,
    /**
     * Fills the bounds with the portrait, moving only while `playing`, and says whether the name is
     * part of what is drawn. Null draws only what needs no file.
     */
    val draw: (
        @Composable (playing: Boolean, modifier: Modifier, onNameInPicture: (Boolean) -> Unit) -> Unit
    )? = null,
)

/** What the app knows about one live call. */
@Immutable
data class LiveCaller(val signals: CallerSignals? = null, val picture: CallerPicture? = null)

/** Why no more words of a call are being written down. */
enum class LiveWordsProblem { ModelMissing, Failed }

/** The words of one call heard while it was recorded. */
@Immutable
data class LiveCallWords(val lines: List<TranscriptLine> = emptyList(), val problem: LiveWordsProblem? = null)

/** The live transcript of real calls. It writes words down only while a call is recorded. */
interface LiveTranscripts {
    val words: StateFlow<Map<CallId, LiveCallWords>>

    /** The user asked to read [call] along: writing down starts, or goes on. */
    fun open(call: CallId)
}

/** What the real call screen has beyond its gateway. */
class LiveCallSupport(
    val support: CallSupport = CallSupport(),
    val callers: StateFlow<Map<CallId, LiveCaller>> = MutableStateFlow(emptyMap()),
    /** While true, the ringing screen ignores touches: something covers the phone. */
    val touchBlocked: StateFlow<Boolean> = MutableStateFlow(false),
    /** Null where there is no live transcript. */
    val transcripts: LiveTranscripts? = null,
    /** Screening, Take a Message and type-to-speak. Null where there are none. */
    val assistant: LiveAssistant? = null,
)

/** Provided by the app around the real call screen. Without it, the screen shows the phone alone. */
val LocalLiveCallSupport = staticCompositionLocalOf<LiveCallSupport?> { null }
