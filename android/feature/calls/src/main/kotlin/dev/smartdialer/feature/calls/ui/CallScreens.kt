package dev.smartdialer.feature.calls.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import dev.smartdialer.feature.calls.state.CallActions
import dev.smartdialer.feature.calls.state.CallsView
import dev.smartdialer.model.CallState

/** Which screen the live calls need. */
internal enum class CallScreen { None, Incoming, SimChoice, Keypad, InCall, SeveralCalls }

/**
 * A ringing call and a call waiting for a SIM take the screen from the keypad, and so does a request
 * for real-time text, which needs an answer.
 */
internal fun screenFor(view: CallsView, keypad: Boolean): CallScreen {
    val front = view.front ?: return CallScreen.None
    return when {
        front.state == CallState.Ringing -> CallScreen.Incoming
        front.state == CallState.ChoosingSim -> CallScreen.SimChoice
        keypad && view.rtt.request == null -> CallScreen.Keypad
        view.others.isEmpty() -> CallScreen.InCall
        else -> CallScreen.SeveralCalls
    }
}

/**
 * The one set of call screens, for real and sample calls alike. It draws the screen that fits
 * [view] and nothing when there is no call.
 */
@Composable
internal fun CallScreens(
    view: CallsView,
    actions: CallActions,
    appearance: CallAppearance,
    keypad: Boolean,
    onKeypad: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    extras: CallExtras = CallExtras(),
    /** Opens the real-time text of the front call. */
    onText: () -> Unit = {},
    /** False where the caller keeps [CallAnnouncements] composed itself, across all its pages. */
    announce: Boolean = true,
    /** Live captions of the call in front. Null where there are none. */
    captions: CaptionsView? = null,
) {
    val front = view.front ?: return
    Box(modifier) {
        when (screenFor(view, keypad)) {
            CallScreen.None -> Unit

            // Keyed by call, so a half-swiped handle never carries over to another caller.
            CallScreen.Incoming -> key(front.id) {
                IncomingScreen(view, front, actions, appearance.answerStyle, extras)
            }

            CallScreen.SimChoice -> key(front.id) { SimChoiceScreen(view, front, actions) }

            CallScreen.Keypad ->
                KeypadScreen(view, front, actions, onHide = { onKeypad(false) }, captions = captions)

            // Not keyed: after a swap a screen reader keeps its place.
            CallScreen.InCall -> InCallScreen(
                view,
                front,
                actions,
                appearance.inCallLayout,
                extras,
                { onKeypad(true) },
                onText,
                captions = captions,
            )

            CallScreen.SeveralCalls -> SeveralCallsScreen(
                view,
                front,
                actions,
                extras,
                onKeypad = { onKeypad(true) },
                onText = onText,
                captions = captions,
            )
        }
        // Last, so that nothing lies over it: a covered node is not reported to screen readers.
        if (announce) CallAnnouncements(view)
    }
}
