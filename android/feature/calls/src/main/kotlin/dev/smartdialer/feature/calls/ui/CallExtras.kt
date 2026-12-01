package dev.smartdialer.feature.calls.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import dev.smartdialer.feature.calls.CallerPicture
import dev.smartdialer.feature.calls.CallerSignals
import dev.smartdialer.model.AnswerStyle
import dev.smartdialer.model.InCallLayout
import dev.smartdialer.model.NumberKind
import dev.smartdialer.model.Portrait

/** The user's choices about how the call screens look. */
@Immutable
internal data class CallAppearance(
    val answerStyle: AnswerStyle = AnswerStyle.Swipe,
    val inCallLayout: InCallLayout = InCallLayout.FourAcross,
)

/** A ringing caller's picture that fills the screen. */
@Immutable
internal data class CallerArtwork(
    val portrait: Portrait,
    val name: String,
    val kind: NumberKind?,
    /** Draws a saved portrait, files included. Null draws only what needs no file. */
    val draw: (@Composable (Boolean, Modifier, (Boolean) -> Unit) -> Unit)? = null,
)

/** What a ringing screen shows beyond what the phone says. */
internal class IncomingExtras(
    /** Replaces the carrier line, such as to add that the caller is not a contact. */
    val detail: String? = null,
    /** Replaces the region guessed from the number. */
    val region: String? = null,
    val artwork: CallerArtwork? = null,
    /** Sits above the answer buttons. */
    val above: (@Composable () -> Unit)? = null,
    /** What screening found about the caller. */
    val signals: CallerSignals? = null,
    /** Something covers the phone, so touches on the answer controls are ignored. */
    val touchBlocked: Boolean = false,
)

/**
 * What the call screens can do beyond the phone itself. Real calls have none of the actions: a
 * control whose action is null says "Not enabled yet" when pressed.
 */
internal class CallExtras(
    val onScreen: (() -> Unit)? = null,
    val onTakeMessage: (() -> Unit)? = null,
    val onReply: (() -> Unit)? = null,
    val onAddCall: (() -> Unit)? = null,
    val onTypeToSpeak: (() -> Unit)? = null,
    val onNote: (() -> Unit)? = null,
    val noteOpen: Boolean = false,
    /** Opens the recording rules from the recording card. */
    val onRecordingRules: (() -> Unit)? = null,
    /** The note field, under the controls while [noteOpen]. */
    val note: (@Composable () -> Unit)? = null,
    /** The latest words of the call, above the controls while recording. */
    val transcriptPeek: (@Composable () -> Unit)? = null,
    val incoming: IncomingExtras = IncomingExtras(),
    /** A portrait shown in place of the avatar. */
    val picture: CallerPicture? = null,
)
