@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package dev.smartdialer.feature.calls.preview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.calls.R
import dev.smartdialer.ui.format.isolate

/** Ringing is previewed only on request, and this stage has no audio. */
@Composable
internal fun RingPreview(ring: RingSummary) {
    var playing by rememberSaveable(ring.toString()) { mutableStateOf(false) }
    Button(
        onClick = { playing = !playing },
        shapes = ButtonDefaults.shapes(),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surfaceBright.copy(alpha = 0.9f),
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        val icon = when {
            playing -> Icons.Rounded.Stop
            ring.silent -> Icons.Rounded.NotificationsOff
            else -> Icons.Rounded.PlayArrow
        }
        Icon(icon, contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text(
            if (playing) stringResource(R.string.calls_ring_stop) else ringText(ring),
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

@Composable
private fun ringText(ring: RingSummary): String {
    val tone = ring.tone?.let { isolate(it) }
    val vibration = ring.vibration?.let { isolate(it) }
    return when {
        tone != null && vibration != null ->
            stringResource(R.string.calls_ring_tone_and_vibration, tone, vibration)

        tone != null -> stringResource(R.string.calls_ring_tone, tone)

        vibration != null -> stringResource(R.string.calls_ring_vibration, vibration)

        else -> stringResource(R.string.calls_ring_silent)
    }
}

/** The latest words of the call, which open the transcript. */
@Composable
internal fun LivePeek(latest: String?, onClick: () -> Unit) {
    val text = latest?.let { stringResource(R.string.calls_transcript_quote, isolate(it)) }
        ?: stringResource(R.string.calls_transcript_peek)
    val description = stringResource(R.string.calls_transcript_open_description, text)
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().semantics {
            role = Role.Button
            contentDescription = description
        },
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceBright,
    ) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.AutoMirrored.Rounded.Notes, contentDescription = null)
            Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Icon(Icons.Rounded.ChevronRight, contentDescription = null)
        }
    }
}

@Composable
internal fun NoteField(value: String, onValueChange: (String) -> Unit) {
    val description = stringResource(R.string.calls_note_description)
    TextField(
        value,
        onValueChange,
        Modifier.fillMaxWidth().semantics { contentDescription = description },
        placeholder = { Text(stringResource(R.string.calls_note_hint)) },
        shape = RoundedCornerShape(16.dp),
        colors = TextFieldDefaults.colors(
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
    )
}
