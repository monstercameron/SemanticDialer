package dev.smartdialer.feature.calls.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.calls.R
import dev.smartdialer.feature.calls.recording.RecordingUi
import dev.smartdialer.feature.calls.state.CallActions
import dev.smartdialer.feature.calls.state.CallerView
import dev.smartdialer.feature.calls.state.CallsView
import dev.smartdialer.feature.calls.state.avatarName
import dev.smartdialer.model.InCallLayout
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.Avatar

/**
 * One call in progress, which may be a conference: who it is, the eight controls, the captions
 * switch and End call. While captions are on they take the place of the caller's picture. Where
 * recording is unavailable the reason stands under the controls.
 */
@Composable
internal fun InCallScreen(
    view: CallsView,
    call: CallerView,
    actions: CallActions,
    layout: InCallLayout,
    extras: CallExtras,
    onKeypad: () -> Unit,
    onText: () -> Unit,
    modifier: Modifier = Modifier,
    captions: CaptionsView? = null,
) {
    val notice = rememberNotice()
    val recording = view.recording
    val captionsOn = captions?.on == true
    var showAllControls by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(captionsOn) {
        if (!captionsOn) showAllControls = false
    }

    if (captions != null && captionsOn && !showAllControls && !extras.noteOpen) {
        ExpandedCaptionsScreen(
            view = view,
            call = call,
            actions = actions,
            captions = captions,
            extras = extras,
            onKeypad = onKeypad,
            onShowAllControls = { showAllControls = true },
            modifier = modifier,
        )
        return
    }

    val controls = inCallControls(view, call, actions, extras, onKeypad, notYet = notice::show)
    CallSurface(modifier) {
        CallLayout(
            caller = { size ->
                StatusLine(callStatus(call, withSim = true))
                CallerName(titleText(call.title), size)
                Spacer(Modifier.height(if (size.tight) 4.dp else 16.dp))
                val picture = extras.picture
                val side = size.avatar(140.dp, asking = recording == RecordingUi.Telling)
                if (captions != null && captionsOn) {
                    CaptionsPanel(captions, call, size, onExpand = { showAllControls = false })
                } else if (picture != null) {
                    SmallPortrait(picture, side)
                } else {
                    Avatar(call.title.avatarName, size = side, shaped = true, spam = call.spam)
                }
            },
            controls = { size ->
                // A reason that recording cannot be used stands under the controls.
                val unusable = recording == RecordingUi.Unavailable || recording is RecordingUi.Paused
                if (!unusable) {
                    RecordingCard(recording, size, extras.onRecordingRules)
                    // The captions already show the latest words.
                    if (recording is RecordingUi.On && captions?.on != true) extras.transcriptPeek?.invoke()
                }
                TextCard(view.rtt, call.id, actions, onText)
                ControlGrid(controls, layout, size)
                captions?.let { CaptionsButton(it) }
                PauseCard(view.waitingToSend) { actions.continuePostDial(call.id, it) }
                if (extras.noteOpen) extras.note?.invoke()
                if (view.members.isNotEmpty()) {
                    CallList(
                        stringResource(R.string.calls_in_this_call),
                        view.members,
                        onSeparate = actions::separate,
                    )
                }
                if (unusable) RecordingCard(recording, size, onRules = null)
            },
            pinned = { size ->
                // Only where a button can need it.
                val unfinished = extras.onNote == null || extras.onAddCall == null || extras.onTypeToSpeak == null
                if (unfinished) NoticeLine(notice)
                EndCallButton(size) { actions.end(call.id) }
            },
        )
    }
}

@Composable
internal fun EndCallButton(size: CallSize, onClick: () -> Unit) {
    ActionButton(
        stringResource(R.string.calls_end),
        onClick,
        Modifier.fillMaxWidth(),
        icon = Icons.Rounded.CallEnd,
        style = ActionStyle.End,
        size = if (size.tight) ActionSize.Medium else ActionSize.Large,
    )
}
