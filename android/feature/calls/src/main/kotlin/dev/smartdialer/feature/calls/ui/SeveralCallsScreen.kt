@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package dev.smartdialer.feature.calls.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMerge
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SwapCalls
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.calls.R
import dev.smartdialer.feature.calls.recording.isRunning
import dev.smartdialer.feature.calls.state.CallActions
import dev.smartdialer.feature.calls.state.CallerView
import dev.smartdialer.feature.calls.state.CallsView
import dev.smartdialer.feature.calls.state.avatarName
import dev.smartdialer.model.CallState
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.Avatar
import dev.smartdialer.ui.components.LoadingShape

/**
 * More than one call: the one in front, the others listed (and, for a conference in front, who is
 * in it), then Swap, Merge, Keypad and End call. A held front call can be resumed and a muted
 * microphone turned on.
 */
@Composable
internal fun SeveralCallsScreen(
    view: CallsView,
    call: CallerView,
    actions: CallActions,
    extras: CallExtras,
    onKeypad: () -> Unit,
    modifier: Modifier = Modifier,
    onText: () -> Unit = {},
    captions: CaptionsView? = null,
) {
    CallSurface(modifier) {
        CallLayout(
            caller = { size ->
                val status = callStatus(call, withSim = true)
                if (call.state == CallState.Dialing) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LoadingShape(size = 24.dp)
                        StatusLine(status)
                    }
                } else {
                    StatusLine(status)
                }
                CallerName(titleText(call.title), size)
                Spacer(Modifier.height(if (size.tight) 4.dp else 16.dp))
                if (captions?.on == true) {
                    CaptionsPanel(captions, call, size)
                } else {
                    Avatar(call.title.avatarName, size = size.avatar(140.dp), shaped = true, spam = call.spam)
                }
            },
            controls = { size ->
                // The two-call design has no Record control, but recording is never out of sight.
                if (view.recording.isRunning) RecordingCard(view.recording, size, extras.onRecordingRules)
                TextCard(view.rtt, call.id, actions, onText)
                val allHeld = view.others.all { it.state == CallState.Holding }
                CallList(
                    stringResource(if (allHeld) R.string.calls_status_on_hold else R.string.calls_other_calls),
                    view.others,
                )
                if (view.members.isNotEmpty()) {
                    CallList(
                        stringResource(R.string.calls_in_this_call),
                        view.members,
                        onSeparate = actions::separate,
                    )
                }
                PauseCard(view.waitingToSend) { actions.continuePostDial(call.id, it) }
                SeveralButtons(view, call, actions, size, onKeypad)
                captions?.let { CaptionsButton(it) }
                if (view.controls.held) {
                    ActionButton(
                        stringResource(R.string.calls_resume),
                        { actions.toggleHold(call.id) },
                        Modifier.fillMaxWidth(),
                        icon = Icons.Rounded.PlayArrow,
                        size = ActionSize.Small,
                    )
                }
                if (view.audio.muted) UnmuteButton(actions)
            },
            pinned = { size -> EndCallButton(size) { actions.end(call.id) } },
        )
    }
}

@Composable
private fun SeveralButtons(
    view: CallsView,
    call: CallerView,
    actions: CallActions,
    size: CallSize,
    onKeypad: () -> Unit,
) {
    val buttonSize = if (size.short) ActionSize.Small else ActionSize.Medium
    ButtonGroup(stacked = size.largeText) { each ->
        ActionButton(
            stringResource(R.string.calls_swap),
            { actions.swap(call.id) },
            each,
            icon = Icons.Rounded.SwapCalls,
            size = buttonSize,
            enabled = view.controls.canSwap,
        )
        ActionButton(
            stringResource(R.string.calls_merge),
            { actions.merge(call.id) },
            each,
            icon = Icons.AutoMirrored.Rounded.CallMerge,
            style = ActionStyle.Filled,
            size = buttonSize,
            enabled = view.controls.merge != null,
        )
        ActionButton(
            stringResource(R.string.calls_control_keypad),
            onKeypad,
            each,
            icon = Icons.Rounded.Dialpad,
            size = buttonSize,
        )
    }
}
