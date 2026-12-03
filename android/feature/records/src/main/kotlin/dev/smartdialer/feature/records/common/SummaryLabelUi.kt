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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.rounded.Delete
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import dev.smartdialer.model.CustomLabel
import dev.smartdialer.model.MAX_CUSTOM_LABELS
import dev.smartdialer.model.MAX_CUSTOM_LABEL_DESCRIPTION_CHARS
import dev.smartdialer.model.MAX_CUSTOM_LABEL_NAME_CHARS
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
    customLabels: List<CustomLabel> = emptyList(),
    customLabelIds: Set<String> = emptySet(),
    onEdit: (() -> Unit)? = null,
) {
    val activeCustom = customLabels.filter { it.id in customLabelIds }
    if (labels.isEmpty() && activeCustom.isEmpty() && onEdit == null) return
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
        val colors = MaterialTheme.colorScheme
        activeCustom.forEach { custom ->
            Surface(
                onClick = { onEdit?.invoke() },
                enabled = onEdit != null,
                color = colors.tertiaryContainer,
                shape = RoundedCornerShape(8.dp),
            ) {
                Row(
                    Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.Label,
                        contentDescription = null,
                        modifier = Modifier.size(13.dp),
                        tint = colors.onTertiaryContainer,
                    )
                    Text(
                        custom.name,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onTertiaryContainer,
                        maxLines = 1,
                    )
                }
            }
        }
        if (onEdit != null) {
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
                            if (labels.isEmpty() && activeCustom.isEmpty()) {
                                R.string.records_label_add
                            } else {
                                R.string.records_label_edit
                            },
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

/** Top-of-page horizontal filter chip bar for built-in + custom labels, with optional "+ Labels" chip. */
@Composable
internal fun SummaryLabelFilterRow(
    selected: SummaryLabel?,
    onSelect: (SummaryLabel?) -> Unit,
    modifier: Modifier = Modifier,
    customLabels: List<CustomLabel> = emptyList(),
    selectedCustomId: String? = null,
    onSelectCustom: (String?) -> Unit = {},
    onManageLabels: (() -> Unit)? = null,
) {
    val builtInCount = SummaryLabel.entries.size
    val options = buildList {
        add(stringResource(R.string.records_label_filter_all))
        SummaryLabel.entries.forEach { add(stringResource(summaryLabelRes(it))) }
        customLabels.forEach { add(it.name) }
        if (onManageLabels != null) add(stringResource(R.string.records_label_manage_chip))
    }
    val selectedIndex = when {
        selected != null -> selected.ordinal + 1
        selectedCustomId != null -> {
            val idx = customLabels.indexOfFirst { it.id == selectedCustomId }
            if (idx >= 0) 1 + builtInCount + idx else 0
        }
        else -> 0
    }
    FilterChipRow(
        options = options,
        selected = selectedIndex,
        onSelect = { index ->
            val manageIndex = if (onManageLabels != null) options.lastIndex else -1
            when {
                index == manageIndex -> onManageLabels?.invoke()
                index == 0 -> {
                    onSelect(null)
                    onSelectCustom(null)
                }
                index <= builtInCount -> {
                    onSelectCustom(null)
                    onSelect(SummaryLabel.entries[index - 1])
                }
                else -> {
                    val custom = customLabels.getOrNull(index - 1 - builtInCount)
                    onSelect(null)
                    onSelectCustom(custom?.id)
                }
            }
        },
        modifier = modifier,
    )
}

/** Tap-to-edit dialog enforcing exclusive Spam and multi-label built-in + custom tags. */
@Composable
internal fun SummaryLabelEditorDialog(
    current: Set<SummaryLabel>,
    onSave: (Set<SummaryLabel>, Set<String>) -> Unit,
    onDismiss: () -> Unit,
    currentCustomIds: Set<String> = emptySet(),
    customLabels: List<CustomLabel> = emptyList(),
    onManageCustomLabels: (() -> Unit)? = null,
) {
    var draft by remember(current) { mutableStateOf(current) }
    var draftCustom by remember(currentCustomIds) { mutableStateOf(currentCustomIds) }

    fun toggleBuiltIn(label: SummaryLabel) {
        when {
            label in draft -> draft = draft - label
            label == SummaryLabel.Spam -> {
                draft = setOf(SummaryLabel.Spam)
                draftCustom = emptySet()
            }
            label == SummaryLabel.Fyi -> {
                draft = setOf(SummaryLabel.Fyi)
                draftCustom = emptySet()
            }
            else -> draft = (draft - SummaryLabel.Spam - SummaryLabel.Fyi) + label
        }
    }

    fun toggleCustom(id: String) {
        if (id in draftCustom) {
            draftCustom = draftCustom - id
        } else {
            draft = draft - SummaryLabel.Spam - SummaryLabel.Fyi
            draftCustom = draftCustom + id
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.records_label_dialog_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                SummaryLabel.entries.forEach { label ->
                    val checked = label in draft
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { toggleBuiltIn(label) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = checked, onCheckedChange = { toggleBuiltIn(label) })
                        Text(
                            stringResource(summaryLabelRes(label)),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
                if (customLabels.isNotEmpty()) {
                    HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    customLabels.forEach { custom ->
                        val checked = custom.id in draftCustom
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { toggleCustom(custom.id) }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = checked, onCheckedChange = { toggleCustom(custom.id) })
                            Column {
                                Text(custom.name, style = MaterialTheme.typography.bodyLarge)
                                if (custom.description.isNotBlank()) {
                                    Text(
                                        custom.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
                if (onManageCustomLabels != null) {
                    TextButton(
                        onClick = onManageCustomLabels,
                        modifier = Modifier.padding(top = 6.dp),
                    ) {
                        Text(
                            stringResource(
                                R.string.records_label_manage_button,
                                customLabels.size,
                                MAX_CUSTOM_LABELS,
                            ),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(draft, draftCustom) }) {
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

/** Dialog to add and delete user-defined custom labels within on-device model capacity. */
@Composable
internal fun ManageCustomLabelsDialog(
    customLabels: List<CustomLabel>,
    onAdd: (name: String, description: String) -> Boolean,
    onRemove: (id: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var duplicateError by remember { mutableStateOf(false) }
    val atCapacity = customLabels.size >= MAX_CUSTOM_LABELS

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(R.string.records_label_manage_title, customLabels.size, MAX_CUSTOM_LABELS))
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    stringResource(R.string.records_label_manage_subtitle, MAX_CUSTOM_LABELS),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (customLabels.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        customLabels.forEach { custom ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(custom.name, style = MaterialTheme.typography.bodyLarge)
                                    if (custom.description.isNotBlank()) {
                                        Text(
                                            custom.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                IconButton(onClick = { onRemove(custom.id) }) {
                                    Icon(
                                        Icons.Rounded.Delete,
                                        contentDescription = stringResource(R.string.records_label_custom_delete_description),
                                    )
                                }
                            }
                        }
                    }
                    HorizontalDivider()
                }
                if (atCapacity) {
                    Text(
                        stringResource(R.string.records_label_manage_full, MAX_CUSTOM_LABELS),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                } else {
                    OutlinedTextField(
                        value = name,
                        onValueChange = {
                            name = it.take(MAX_CUSTOM_LABEL_NAME_CHARS)
                            duplicateError = false
                        },
                        label = { Text(stringResource(R.string.records_label_custom_name)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it.take(MAX_CUSTOM_LABEL_DESCRIPTION_CHARS) },
                        label = { Text(stringResource(R.string.records_label_custom_description)) },
                        placeholder = { Text(stringResource(R.string.records_label_custom_description_hint)) },
                        maxLines = 2,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (duplicateError) {
                        Text(
                            stringResource(R.string.records_label_custom_duplicate),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    TextButton(
                        onClick = {
                            if (onAdd(name, description)) {
                                name = ""
                                description = ""
                                duplicateError = false
                            } else {
                                duplicateError = true
                            }
                        },
                        enabled = name.isNotBlank(),
                    ) {
                        Text(stringResource(R.string.records_label_custom_add_button))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.records_label_done))
            }
        },
    )
}
