package dev.smartdialer.feature.calls.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.StickyNote2
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AddIcCall
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.calls.R
import dev.smartdialer.feature.calls.recording.RecordingUi
import dev.smartdialer.feature.calls.recording.canToggle
import dev.smartdialer.feature.calls.recording.isRunning
import dev.smartdialer.feature.calls.state.CallActions
import dev.smartdialer.feature.calls.state.CallerView
import dev.smartdialer.feature.calls.state.CallsView
import dev.smartdialer.model.InCallLayout
import dev.smartdialer.ui.components.ToggleControl

/** One button of the in-call grid. */
internal class Control(
    val icon: ImageVector,
    val label: String,
    val checked: Boolean = false,
    val enabled: Boolean = true,
    /** Read out by screen readers in place of on or off. */
    val state: String? = null,
    /** False for a control that only does something, which is announced as a button. */
    val toggles: Boolean = true,
    val onClick: () -> Unit,
)

/**
 * The eight in-call controls, in their designed order. A control given no action in [extras] is
 * drawn as designed, but calls [notYet].
 */
@Composable
internal fun inCallControls(
    view: CallsView,
    call: CallerView,
    actions: CallActions,
    extras: CallExtras,
    onKeypad: () -> Unit,
    notYet: () -> Unit,
): List<Control> {
    val notEnabled = stringResource(R.string.calls_not_enabled)
    val recording = view.recording
    val audio = view.audio
    val speakerReason = when {
        audio.speakerTarget != null -> null
        audio.speakerOn -> stringResource(R.string.calls_speaker_only_output_description)
        else -> stringResource(R.string.calls_speaker_no_output_description)
    }

    @Composable
    fun optional(
        icon: ImageVector,
        label: Int,
        action: (() -> Unit)?,
        checked: Boolean = false,
        toggles: Boolean = true,
    ) = Control(
        icon,
        stringResource(label),
        checked,
        state = if (action == null) notEnabled else null,
        toggles = toggles,
        onClick = action ?: notYet,
    )
    return listOf(
        Control(
            Icons.Rounded.Dialpad,
            stringResource(R.string.calls_control_keypad),
            toggles = false,
            onClick = onKeypad,
        ),
        Control(
            if (audio.muted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
            stringResource(R.string.calls_control_mute),
            audio.muted,
            onClick = actions::toggleMute,
        ),
        Control(
            Icons.AutoMirrored.Rounded.VolumeUp,
            stringResource(R.string.calls_control_speaker),
            audio.speakerOn,
            enabled = audio.speakerTarget != null,
            state = speakerReason,
            onClick = actions::toggleSpeaker,
        ),
        Control(
            Icons.Rounded.RadioButtonChecked,
            stringResource(R.string.calls_control_record),
            recording.isRunning,
            enabled = recording.canToggle,
            state = if (recording == RecordingUi.Unavailable || recording is RecordingUi.Paused) {
                stringResource(R.string.calls_not_available_description)
            } else {
                null
            },
            onClick = { actions.toggleRecording(call.id) },
        ),
        Control(
            Icons.Rounded.Pause,
            stringResource(R.string.calls_control_hold),
            view.controls.held,
            view.controls.holdEnabled,
            onClick = { actions.toggleHold(call.id) },
        ),
        optional(Icons.Rounded.AddIcCall, R.string.calls_control_add_call, extras.onAddCall, toggles = false),
        optional(
            Icons.Rounded.Keyboard,
            R.string.calls_control_type_to_speak,
            extras.onTypeToSpeak,
            toggles = false,
        ),
        optional(
            Icons.AutoMirrored.Rounded.StickyNote2,
            R.string.calls_control_note,
            extras.onNote,
            checked = extras.noteOpen,
        ),
    )
}

/** Four across, or two large pills. Large text takes fewer columns, so that labels fit. */
@Composable
internal fun ControlGrid(controls: List<Control>, layout: InCallLayout, size: CallSize) {
    val pills = layout == InCallLayout.LargePills
    val columns = when {
        pills -> if (size.largeText) 1 else 2
        else -> if (size.largeText) 2 else 4
    }
    Column(verticalArrangement = Arrangement.spacedBy(if (pills || size.short) 6.dp else 12.dp)) {
        controls.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { control ->
                    val state = control.state
                    val described = if (state == null) Modifier else Modifier.semantics { stateDescription = state }
                    ToggleControl(
                        control.icon,
                        control.label,
                        control.checked,
                        control.onClick,
                        described.weight(1f),
                        horizontal = pills,
                        enabled = control.enabled,
                        toggles = control.toggles,
                    )
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
