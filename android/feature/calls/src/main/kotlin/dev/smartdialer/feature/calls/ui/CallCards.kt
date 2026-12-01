package dev.smartdialer.feature.calls.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.calls.R
import dev.smartdialer.feature.calls.state.CallerView
import dev.smartdialer.feature.calls.state.avatarName
import dev.smartdialer.model.CallId
import dev.smartdialer.ui.a11y.announceChanges
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.Avatar
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.format.isolateLtr

/** A titled list of calls. A conference member that may be split off has a button for it. */
@Composable
internal fun CallList(title: String, calls: List<CallerView>, onSeparate: ((CallId) -> Unit)? = null) {
    SegmentedGroup(title = title) {
        calls.forEach { call ->
            val name = titleText(call.title)
            val split: (@Composable () -> Unit)? = if (onSeparate != null && call.canSeparate) {
                {
                    val description = stringResource(R.string.calls_split_description, name)
                    IconButton(onClick = { onSeparate(call.id) }) {
                        Icon(Icons.AutoMirrored.Rounded.CallSplit, contentDescription = description)
                    }
                }
            } else {
                null
            }
            ListRow(
                name,
                supporting = callStatus(call, listed = true).shown,
                leading = { Avatar(call.title.avatarName, spam = call.spam) },
                trailing = split,
            )
        }
    }
}

/** Asks before sending the keys of a dialed number that wait after a pause. */
@Composable
internal fun PauseCard(waiting: String?, onAnswer: (proceed: Boolean) -> Unit) {
    if (waiting == null) return
    Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceBright,
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                stringResource(R.string.calls_pause_title, isolateLtr(waiting)),
                Modifier.padding(bottom = 8.dp).announceChanges(),
                style = MaterialTheme.typography.bodyLarge,
            )
            ButtonGroup(stacked = largeText()) { each ->
                ActionButton(
                    stringResource(R.string.calls_pause_cancel),
                    { onAnswer(false) },
                    each,
                    size = ActionSize.Small,
                )
                ActionButton(
                    stringResource(R.string.calls_pause_send),
                    { onAnswer(true) },
                    each,
                    style = ActionStyle.Filled,
                    size = ActionSize.Small,
                )
            }
        }
    }
}
