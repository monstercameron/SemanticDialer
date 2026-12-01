package dev.smartdialer.feature.calls.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import dev.smartdialer.feature.calls.state.CallActions
import dev.smartdialer.feature.calls.state.CallsView
import dev.smartdialer.model.CallState
import dev.smartdialer.ui.a11y.Announcement

/** Which screen the live calls need. */
internal enum class CallScreen { None, Incoming, SimChoice, Keypad, InCall, SeveralCalls }

/** A ringing call and a call waiting for a SIM take the screen from the keypad. */
internal fun screenFor(view: CallsView, keypad: Boolean): CallScreen {
    val front = view.front ?: return CallScreen.None
    return when {
        front.state == CallState.Ringing -> CallScreen.Incoming
        front.state == CallState.ChoosingSim -> CallScreen.SimChoice
        keypad -> CallScreen.Keypad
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

            CallScreen.Keypad -> KeypadScreen(view, front, actions, onHide = { onKeypad(false) })

            // Not keyed: after a swap a screen reader keeps its place.
            CallScreen.InCall ->
                InCallScreen(view, front, actions, appearance.inCallLayout, extras, { onKeypad(true) })

            CallScreen.SeveralCalls ->
                SeveralCallsScreen(view, front, actions, extras, onKeypad = { onKeypad(true) })
        }
        // Says that the call was answered, held and so on. The running timer is never announced.
        Announcement(if (front.state == CallState.Ringing) "" else stateWords(front.state))
    }
}
