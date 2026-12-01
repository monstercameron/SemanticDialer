// What the app knows about real calls beyond the phone itself. The app provides it around the real
// call screen, because this module may not depend on screening, storage or portraits.

package dev.smartdialer.feature.calls

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import dev.smartdialer.domain.translation.Language
import dev.smartdialer.feature.calls.assistant.LiveAssistant
import dev.smartdialer.feature.calls.captions.LiveCaptions
import dev.smartdialer.feature.calls.state.CallSupport
import dev.smartdialer.feature.calls.translation.LiveTranslations
import dev.smartdialer.model.CallId
import dev.smartdialer.model.LineId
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
    /**
     * The name of the imported do-not-call registry file that lists the number. It is a fact about
     * the number's registration and never a spam warning.
     */
    val registrySource: String? = null,
)

/** A caller's portrait, saved or standing in for one, and how to draw it. */
@Immutable
class CallerPicture(
    val portrait: Portrait,
    /** What typography draws, and the name written over a picture. */
    val name: String,
    /** The user saved no portrait: this typography stands in for one. Never for likely spam. */
    val standIn: Boolean = false,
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
data class LiveCaller(
    val signals: CallerSignals? = null,
    val picture: CallerPicture? = null,
    /** It is not yet known whether the caller has a saved portrait. */
    val pictureLoading: Boolean = false,
)

/**
 * Why no more words of a call are being written down. The `Language` ones are about the other
 * person's speech in a language that is not English, which another model writes down.
 */
enum class LiveWordsProblem { ModelMissing, Failed, LanguageModelMissing, LanguageFailed }

/** The words of one call heard while it was recorded or captioned. */
@Immutable
data class LiveCallWords(
    /** Oldest first. Some may be [TranscriptLine.isGap] marks of speech that was missed. */
    val lines: List<TranscriptLine> = emptyList(),
    val problem: LiveWordsProblem? = null,
    /** The lines whose words are still being worked out. */
    val unfinished: Set<LineId> = emptySet(),
    /** The language each line was written down in, where that is not English. */
    val languages: Map<LineId, Language> = emptyMap(),
)

/**
 * The live words of real calls. They are written down only while a call is recorded, or captioned
 * through [LiveCaptions].
 */
interface LiveTranscripts {
    val words: StateFlow<Map<CallId, LiveCallWords>>

    /** The user asked to read [call] along: writing down starts, or goes on. */
    fun open(call: CallId)
}

/** The user's note on one live call. */
@Stable
interface LiveNote {
    /** What has been typed, or was saved. */
    val text: String

    /** The latest text could not be saved. */
    val notSaved: Boolean

    /** Shows [text] at once and saves it. It stays with the call this note belongs to. */
    fun change(text: String)
}

/** The notes of live calls. They are kept with the saved call notes. */
fun interface LiveNotes {
    fun of(call: CallId): LiveNote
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
    /** Notes typed during a call. Null where there is nowhere to keep them. */
    val notes: LiveNotes? = null,
    /** The user's own text replies for declining a call. Empty where the usual ones are offered. */
    val replies: StateFlow<List<String>> = MutableStateFlow(emptyList()),
    /** Live captions, whose words come through [transcripts]. Null where there are none. */
    val captions: LiveCaptions? = null,
    /** Translation of the captions and of typed replies. Null where there is none. */
    val translations: LiveTranslations? = null,
)

/** Provided by the app around the real call screen. Without it, the screen shows the phone alone. */
val LocalLiveCallSupport = staticCompositionLocalOf<LiveCallSupport?> { null }
