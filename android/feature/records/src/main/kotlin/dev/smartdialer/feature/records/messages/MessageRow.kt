package dev.smartdialer.feature.records.messages

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.records.R
import dev.smartdialer.feature.records.common.label
import dev.smartdialer.feature.records.common.rememberNow
import dev.smartdialer.feature.records.common.segmentShape
import dev.smartdialer.ui.components.Avatar
import dev.smartdialer.ui.format.rememberCallTimeFormat
import dev.smartdialer.ui.format.rememberDurationFormat
import dev.smartdialer.ui.format.rememberPhoneNumberFormat

/** One message of the list: who, when, how long, and the start of what was said. */
@Composable
internal fun MessageRow(item: MessageItem, index: Int, count: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val message = item.message
    val unread = stringResource(R.string.records_messages_unread_state)
    val open = stringResource(R.string.records_messages_open_action)
    val day = rememberCallTimeFormat().day(message.receivedAt, rememberNow())
    val durations = rememberDurationFormat()
    val meta = stringResource(R.string.records_meta_pair, day, durations.clock(message.duration))
    val spokenMeta = stringResource(R.string.records_meta_pair, day, durations.spoken(message.duration))
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().semantics {
            role = Role.Button
            onClick(label = open, action = null)
            if (message.unread) stateDescription = unread
        },
        shape = segmentShape(index, count),
        color = colors.surfaceBright,
    ) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Avatar(item.who.avatarName)
                Column(Modifier.weight(1f)) {
                    Text(
                        item.who.label(rememberPhoneNumberFormat()),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (message.unread) FontWeight.ExtraBold else null,
                    )
                    Text(
                        meta,
                        Modifier.semantics { contentDescription = spokenMeta },
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                }
                // The row's state says the same in words.
                if (message.unread) Box(Modifier.size(8.dp).background(colors.primary, CircleShape))
            }
            val transcript = message.transcript
            if (!transcript.isNullOrBlank()) {
                Text(
                    transcript,
                    Modifier.padding(start = 56.dp, top = 8.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (message.unread) colors.onSurface else colors.onSurfaceVariant,
                    // A long message is read in full on its own page.
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
