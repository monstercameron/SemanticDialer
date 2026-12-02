package dev.smartdialer.feature.records.messages

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
import dev.smartdialer.feature.records.common.RowFormats
import dev.smartdialer.feature.records.common.label
import dev.smartdialer.feature.records.common.segmentShape
import dev.smartdialer.model.MessageOrigin
import dev.smartdialer.ui.components.Avatar

/** One message of the list: who, when, how long, and the start of what was said. */
@Composable
internal fun MessageRow(
    item: MessageItem,
    index: Int,
    count: Int,
    formats: RowFormats,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val message = item.message
    val unread = stringResource(R.string.records_messages_unread_state)
    val open = stringResource(R.string.records_messages_open_action)
    val day = remember(message.receivedAt, formats) { formats.times.day(message.receivedAt, formats.now) }
    val durations = formats.durations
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
                        item.who.label(formats.numbers),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (message.unread) FontWeight.ExtraBold else null,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            meta,
                            Modifier.semantics { contentDescription = spokenMeta },
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                        )
                        OriginTag(message.origin)
                    }
                }
                // The row's state says the same in words.
                if (message.unread) Box(Modifier.size(8.dp).background(colors.primary, CircleShape))
                Icon(
                    Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = colors.onSurfaceVariant,
                )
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

@Composable
private fun OriginTag(origin: MessageOrigin) {
    val label = stringResource(
        when (origin) {
            MessageOrigin.TakenHere -> R.string.records_messages_filter_taken
            MessageOrigin.Screened -> R.string.records_messages_filter_screened
            MessageOrigin.CarrierVoicemail -> R.string.records_messages_filter_voicemail
        },
    )
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(8.dp)) {
        Text(
            label,
            Modifier.padding(horizontal = 8.dp, vertical = 1.dp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            maxLines = 1,
        )
    }
}
