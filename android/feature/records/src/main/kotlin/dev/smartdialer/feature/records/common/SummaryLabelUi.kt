// Shared Material 3 pills, top filter bar, and tap-to-edit dialog for Jev-Style-2B triage labels.

package dev.smartdialer.feature.records.common

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LocalShipping
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PriorityHigh
import androidx.compose.material.icons.rounded.Report
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.records.R
import dev.smartdialer.model.SummaryLabel
import dev.smartdialer.ui.components.FilterChipRow

@StringRes
internal fun summaryLabelRes(label: SummaryLabel): Int = when (label) {
    SummaryLabel.Urgent -> R.string.records_label_urgent
    SummaryLabel.FollowUp -> R.string.records_label_follow_up
    SummaryLabel.Appointment -> R.string.records_label_appointment
    SummaryLabel.Finance -> R.string.records_label_finance
    SummaryLabel.Health -> R.string.records_label_health
    SummaryLabel.Delivery -> R.string.records_label_delivery
    SummaryLabel.Personal -> R.string.records_label_personal
    SummaryLabel.Spam -> R.string.records_label_spam
    SummaryLabel.Fyi -> R.string.records_label_fyi
}

private data class LabelVisual(
    @param:StringRes val textRes: Int,
    val icon: ImageVector,
    val container: Color,
    val content: Color,
)

@Composable
private fun visualFor(label: SummaryLabel): LabelVisual {
    val colors = MaterialTheme.colorScheme
    return when (label) {
        SummaryLabel.Urgent -> LabelVisual(
            R.string.records_label_urgent,
            Icons.Rounded.PriorityHigh,
            colors.errorContainer,
            colors.onErrorContainer,
        )

        SummaryLabel.FollowUp -> LabelVisual(
            R.string.records_label_follow_up,
            Icons.AutoMirrored.Rounded.Reply,
            colors.primaryContainer,
            colors.onPrimaryContainer,
        )

        SummaryLabel.Appointment -> LabelVisual(
            R.string.records_label_appointment,
            Icons.Rounded.Event,
            colors.tertiaryContainer,
            colors.onTertiaryContainer,
        )

        SummaryLabel.Finance -> LabelVisual(
            R.string.records_label_finance,
            Icons.Rounded.Payments,
            colors.secondaryContainer,
            colors.onSecondaryContainer,
        )

        SummaryLabel.Health -> LabelVisual(
            R.string.records_label_health,
            Icons.Rounded.MedicalServices,
            colors.tertiaryContainer,
            colors.onTertiaryContainer,
        )

        SummaryLabel.Delivery -> LabelVisual(
            R.string.records_label_delivery,
            Icons.Rounded.LocalShipping,
            colors.primaryContainer,
            colors.onPrimaryContainer,
        )

        SummaryLabel.Personal -> LabelVisual(
            R.string.records_label_personal,
            Icons.Rounded.Person,
            colors.secondaryContainer,
            colors.onSecondaryContainer,
        )

        SummaryLabel.Spam -> LabelVisual(
            R.string.records_label_spam,
            Icons.Rounded.Report,
            colors.error,
            colors.onError,
        )

        SummaryLabel.Fyi -> LabelVisual(
            R.string.records_label_fyi,
            Icons.Rounded.Info,
            colors.secondaryContainer,
            colors.onSecondaryContainer,
        )
    }
}

/** Compact colored multi-label pills for list rows and detail headers. */
@Composable
internal fun SummaryLabelPills(
    labels: Set<SummaryLabel>,
    modifier: Modifier = Modifier,
    onEdit: (() -> Unit)? = null,
) {
    if (labels.isEmpty() && onEdit == null) return
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        SummaryLabel.entries.filter { it in labels }.forEach { label ->
            val v = visualFor(label)
            Surface(
                onClick = { onEdit?.invoke() },
                enabled = onEdit != null,
                color = v.container,
                shape = RoundedCornerShape(8.dp),
            ) {
                Row(
                    Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(v.icon, contentDescription = null, modifier = Modifier.size(13.dp), tint = v.content)
                    Text(
                        stringResource(v.textRes),
                        style = MaterialTheme.typography.labelSmall,
                        color = v.content,
                        maxLines = 1,
                    )
                }
            }
        }
        if (onEdit != null) {
            val colors = MaterialTheme.colorScheme
            Surface(
                onClick = onEdit,
                color = colors.surfaceVariant,
                shape = RoundedCornerShape(8.dp),
            ) {
                Row(
                    Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        Icons.Rounded.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(12.dp),
                        tint = colors.onSurfaceVariant,
                    )
                    Text(
                        stringResource(
                            if (labels.isEmpty()) R.string.records_label_add else R.string.records_label_edit,
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** Top-of-page horizontal filter chip bar for triage labels (All, Urgent, Follow-up, Appointment, Spam, FYI). */
@Composable
internal fun SummaryLabelFilterRow(
    selected: SummaryLabel?,
    onSelect: (SummaryLabel?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val labels = listOf(stringResource(R.string.records_label_filter_all)) +
        SummaryLabel.entries.map { stringResource(summaryLabelRes(it)) }
    val selectedIndex = selected?.let { it.ordinal + 1 } ?: 0
    FilterChipRow(
        options = labels,
        selected = selectedIndex,
        onSelect = { index -> onSelect(if (index == 0) null else SummaryLabel.entries[index - 1]) },
        modifier = modifier,
    )
}

/** Tap-to-edit dialog enforcing exclusive Spam and multi-label action tags. */
@Composable
internal fun SummaryLabelEditorDialog(
    current: Set<SummaryLabel>,
    onSave: (Set<SummaryLabel>) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember(current) { mutableStateOf(current) }

    fun toggle(label: SummaryLabel) {
        draft = when {
            label in draft -> draft - label
            label == SummaryLabel.Spam -> setOf(SummaryLabel.Spam)
            label == SummaryLabel.Fyi -> setOf(SummaryLabel.Fyi)
            else -> (draft - SummaryLabel.Spam - SummaryLabel.Fyi) + label
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.records_label_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SummaryLabel.entries.forEach { label ->
                    val checked = label in draft
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { toggle(label) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = checked, onCheckedChange = { toggle(label) })
                        Text(
                            stringResource(summaryLabelRes(label)),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(draft) }) {
                Text(stringResource(R.string.records_label_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.records_label_cancel))
            }
        },
    )
}
