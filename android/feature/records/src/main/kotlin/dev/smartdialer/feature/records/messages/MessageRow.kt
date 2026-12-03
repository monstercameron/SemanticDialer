package dev.smartdialer.feature.records.messages

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material.icons.rounded.CellTower
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected as semanticsSelected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.records.R
import dev.smartdialer.feature.records.common.RowFormats
import dev.smartdialer.feature.records.common.SummaryLabelPills
import dev.smartdialer.feature.records.common.label
import dev.smartdialer.feature.records.common.segmentShape
import dev.smartdialer.model.CustomLabel
import dev.smartdialer.model.MessageOrigin
import dev.smartdialer.model.SummaryLabel
import dev.smartdialer.ui.components.Avatar

/** One message of the list: who, when, how long, and the start of what was said. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MessageRow(
    item: MessageItem,
    index: Int,
    count: Int,
    formats: RowFormats,
    modifier: Modifier = Modifier,
    labels: Set<SummaryLabel> = emptySet(),
    customLabels: List<CustomLabel> = emptyList(),
    customLabelIds: Set<String> = emptySet(),
    selecting: Boolean = false,
    selected: Boolean = false,
    onLongClick: () -> Unit = {},
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val message = item.message
    val unread = stringResource(R.string.records_messages_unread_state)
    val open = stringResource(R.string.records_messages_open_action)
    val day = remember(message.receivedAt, formats) { formats.times.day(message.receivedAt, formats.now) }
    val durations = formats.durations
    val meta = stringResource(R.string.records_meta_pair, day, durations.clock(message.duration))
    val spokenMeta = stringResource(R.string.records_meta_pair, day, durations.spoken(message.duration))
    val shape = segmentShape(index, count)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .combinedClickable(
                role = if (selecting) Role.Checkbox else Role.Button,
                onClickLabel = if (selecting) null else open,
                onClick = onClick,
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongClick()
                },
            )
            .semantics {
                if (selecting) {
                    semanticsSelected = selected
                } else {
                    role = Role.Button
                    onClick(label = open, action = null)
                    if (message.unread) stateDescription = unread
                }
            },
        shape = shape,
        color = if (selected) colors.secondaryContainer else colors.surfaceBright,
    ) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                if (selecting) {
                    Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                        Icon(
                            if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                            contentDescription = null,
                            modifier = Modifier.size(28.dp),
                            tint = if (selected) colors.primary else colors.onSurfaceVariant,
                        )
                    }
                } else {
                    Avatar(item.who.avatarName)
                }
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
                    if (labels.isNotEmpty()) {
                        SummaryLabelPills(
                        labels = labels,
                        modifier = Modifier.padding(top = 4.dp),
                        customLabels = customLabels,
                        customLabelIds = customLabelIds,
                    )
                    }
                }
                // The row's state says the same in words.
                if (!selecting) {
                    if (message.unread) Box(Modifier.size(8.dp).background(colors.primary, CircleShape))
                    Icon(
                        Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = colors.onSurfaceVariant,
                    )
                }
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
internal fun OriginTag(origin: MessageOrigin, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val (labelRes, icon, container, content) = when (origin) {
        MessageOrigin.TakenHere -> Quad(
            R.string.records_messages_filter_taken,
            Icons.Rounded.PhoneAndroid,
            colors.primaryContainer,
            colors.onPrimaryContainer,
        )

        MessageOrigin.Screened -> Quad(
            R.string.records_messages_filter_screened,
            Icons.Rounded.Shield,
            colors.secondaryContainer,
            colors.onSecondaryContainer,
        )

        MessageOrigin.CarrierVoicemail -> Quad(
            R.string.records_messages_filter_voicemail,
            Icons.Rounded.CellTower,
            colors.tertiaryContainer,
            colors.onTertiaryContainer,
        )
    }
    Surface(modifier = modifier, color = container, shape = RoundedCornerShape(8.dp)) {
        Row(
            Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(13.dp),
                tint = content,
            )
            Text(
                stringResource(labelRes),
                style = MaterialTheme.typography.labelSmall,
                color = content,
                maxLines = 1,
            )
        }
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
