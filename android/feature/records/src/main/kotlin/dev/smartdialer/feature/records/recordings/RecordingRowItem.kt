package dev.smartdialer.feature.records.recordings

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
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
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.records.R
import dev.smartdialer.feature.records.common.Found
import dev.smartdialer.feature.records.common.RowFormats
import dev.smartdialer.feature.records.common.SummaryLabelPills
import dev.smartdialer.feature.records.common.label
import dev.smartdialer.feature.records.common.segmentShape
import dev.smartdialer.model.CustomLabel
import dev.smartdialer.model.SummaryLabel
import dev.smartdialer.ui.components.Avatar

/** The part of a long text around the first match, so the match stays in view. */
internal data class Snippet(val text: String, val cut: Boolean)

internal fun snippet(text: String, query: String): Snippet {
    val flat = text.replace('\n', ' ')
    val at = flat.indexOf(query, ignoreCase = true)
    if (at <= SNIPPET_LEAD_LIMIT) return Snippet(flat, cut = false)
    var from = at - SNIPPET_LEAD
    // Never in the middle of a character made of two.
    if (flat[from].isLowSurrogate()) from--
    return Snippet(flat.substring(from), cut = true)
}

private const val SNIPPET_LEAD_LIMIT = 40
private const val SNIPPET_LEAD = 30

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun RecordingRowItem(
    row: RecordingRow,
    query: String,
    index: Int,
    count: Int,
    formats: RowFormats,
    modifier: Modifier = Modifier,
    selecting: Boolean = false,
    selected: Boolean = false,
    labels: Set<SummaryLabel> = emptySet(),
    customLabels: List<CustomLabel> = emptyList(),
    customLabelIds: Set<String> = emptySet(),
    showKindTag: Boolean = false,
    onLongClick: () -> Unit = {},
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val open = stringResource(R.string.records_recordings_open_action)
    val time = remember(row.startedAt, formats) { formats.times.dayAndTime(row.startedAt, formats.now) }
    val durations = formats.durations

    @Composable
    fun meta(length: String): String {
        val first = stringResource(R.string.records_meta_pair, time, length)
        return row.place?.let { stringResource(R.string.records_meta_pair, first, it) } ?: first
    }
    val shownMeta = meta(durations.clock(row.duration))
    val spokenMeta = meta(durations.spoken(row.duration))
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
                }
            },
        shape = shape,
        color = if (selected) colors.secondaryContainer else colors.surfaceBright,
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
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
                Avatar(row.who.avatarName)
            }
            Column(Modifier.weight(1f)) {
                Text(row.who.label(formats.numbers), style = MaterialTheme.typography.titleMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        shownMeta,
                        Modifier.semantics { contentDescription = spokenMeta },
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                    if (showKindTag) {
                        Surface(color = colors.primaryContainer, shape = RoundedCornerShape(8.dp)) {
                            Row(
                                Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.GraphicEq,
                                    contentDescription = null,
                                    modifier = Modifier.size(13.dp),
                                    tint = colors.onPrimaryContainer,
                                )
                                Text(
                                    stringResource(R.string.records_tag_recording),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onPrimaryContainer,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
                if (labels.isNotEmpty()) {
                    SummaryLabelPills(
                    labels = labels,
                    modifier = Modifier.padding(top = 4.dp),
                    customLabels = customLabels,
                    customLabelIds = customLabelIds,
                )
                }
                val line = row.line
                if (!line.isNullOrEmpty()) {
                    val part = remember(line, query, row.matched) {
                        if (row.matched) snippet(line, query) else Snippet(line, cut = false)
                    }
                    Found(
                        if (part.cut) stringResource(R.string.records_recordings_snippet_cut, part.text) else part.text,
                        if (row.matched) query else "",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        maxLines = 2,
                    )
                }
            }
            if (!selecting) {
                Icon(
                    Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = colors.onSurfaceVariant,
                )
            }
        }
    }
}
