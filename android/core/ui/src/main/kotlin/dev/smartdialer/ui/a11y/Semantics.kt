package dev.smartdialer.ui.a11y

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp

/** Something a screen reader user can do with a row, besides pressing it. [label] is translated. */
class RowAction(val label: String, val run: () -> Unit)

/**
 * Makes a row built by hand one item for a screen reader: its texts are read together, [state] says
 * what condition it is in ("Unread"), and [actions] are offered in the reader's actions menu.
 *
 * A row with buttons or swipe gestures offers each of them in [actions], and its buttons get
 * [coveredByRow] so that they are not separate stops. `ListRow` and `SwitchRow` already merge.
 */
fun Modifier.mergedRow(state: String? = null, actions: List<RowAction> = emptyList()): Modifier =
    semantics(mergeDescendants = true) {
        if (state != null) stateDescription = state
        if (actions.isNotEmpty()) {
            customActions = actions.map { action ->
                CustomAccessibilityAction(action.label) {
                    action.run()
                    true
                }
            }
        }
    }

/**
 * Hides a part of a row from screen readers. Only for a part whose words and actions the row itself
 * already gives, such as a trailing button listed in [mergedRow]'s actions.
 */
fun Modifier.coveredByRow(): Modifier = clearAndSetSemantics {}

/**
 * Has a screen reader say this text again when it changes. [urgent] interrupts what is being said:
 * only for something the user must act on now. Never put it on a running timer.
 */
fun Modifier.announceChanges(urgent: Boolean = false): Modifier = semantics {
    liveRegion = if (urgent) LiveRegionMode.Assertive else LiveRegionMode.Polite
}

/**
 * Says [message] when it changes, for a change that no text on screen shows, such as recording
 * starting. Keep it composed all the time and pass an empty message while there is nothing to say:
 * text that only appears together with its announcement may not be read. When the text is visible,
 * use [announceChanges] on it instead.
 */
@Composable
fun Announcement(message: String, modifier: Modifier = Modifier, urgent: Boolean = false) {
    // One density-independent pixel: a node of no size is not reported to screen readers.
    Box(
        modifier.size(1.dp).announceChanges(urgent).semantics {
            if (message.isNotEmpty()) contentDescription = message
        },
    )
}
