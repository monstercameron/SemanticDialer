package dev.smartdialer.feature.calls.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Headset
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.calls.R
import dev.smartdialer.feature.calls.state.CallActions
import dev.smartdialer.feature.calls.state.RouteOption
import dev.smartdialer.model.AudioRouteId
import dev.smartdialer.model.AudioRouteKind
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.format.isolate

/** The sound outputs the phone reports, with the one in use marked. */
@Composable
internal fun AudioOutputs(routes: List<RouteOption>, onRoute: (AudioRouteId) -> Unit) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceBright,
    ) {
        Column(Modifier.padding(vertical = 8.dp).selectableGroup()) {
            Text(
                stringResource(R.string.calls_audio_title),
                Modifier.padding(horizontal = 20.dp, vertical = 4.dp).semantics { heading() },
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            routes.forEach { route -> Output(route) { onRoute(route.id) } }
        }
    }
}

@Composable
private fun Output(route: RouteOption, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(route.selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 20.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val (icon, name) = when (route.kind) {
            AudioRouteKind.Earpiece -> Icons.Rounded.PhoneInTalk to R.string.calls_audio_phone
            AudioRouteKind.WiredHeadset -> Icons.Rounded.Headset to R.string.calls_audio_wired
            AudioRouteKind.Speaker -> Icons.AutoMirrored.Rounded.VolumeUp to R.string.calls_audio_speaker
            AudioRouteKind.Bluetooth -> Icons.Rounded.Bluetooth to R.string.calls_audio_bluetooth
            AudioRouteKind.Other -> Icons.AutoMirrored.Rounded.VolumeUp to R.string.calls_audio_other
        }
        Icon(icon, contentDescription = null)
        Column(Modifier.weight(1f)) {
            val device = route.deviceName
            Text(device?.let { isolate(it) } ?: stringResource(name), style = MaterialTheme.typography.bodyLarge)
            if (device != null) {
                Text(
                    stringResource(name),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        // The selected state is already told; the mark is for the eye.
        if (route.selected) Icon(Icons.Rounded.Check, contentDescription = null)
    }
}

/** Shown on screens that have no Mute control, so that a muted microphone is never stuck. */
@Composable
internal fun UnmuteButton(actions: CallActions) {
    ActionButton(
        stringResource(R.string.calls_muted_unmute),
        actions::toggleMute,
        Modifier.fillMaxWidth(),
        icon = Icons.Rounded.MicOff,
        size = ActionSize.Small,
    )
}
