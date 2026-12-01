package dev.smartdialer.feature.settings.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.settings.R
import dev.smartdialer.ui.components.ListRow

/**
 * A dialog whose content scrolls, so every control stays reachable on short screens. A content that
 * scrolls itself, such as a long list, passes [scrolls] as false.
 */
@Composable
internal fun SettingsDialog(
    title: String,
    onDismiss: () -> Unit,
    confirmLabel: String = stringResource(R.string.settings_done_action),
    onConfirm: () -> Unit = onDismiss,
    confirmEnabled: Boolean = true,
    dismissLabel: String? = null,
    scrolls: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            val modifier = if (scrolls) Modifier.verticalScroll(rememberScrollState()) else Modifier
            Column(modifier, content = content)
        },
        confirmButton = { TextButton(onClick = onConfirm, enabled = confirmEnabled) { Text(confirmLabel) } },
        dismissButton = dismissLabel?.let { label -> { TextButton(onClick = onDismiss) { Text(label) } } },
    )
}

/** Radio rows for picking exactly one option inside a dialog. */
@Composable
internal fun <T> RadioOptions(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Column(Modifier.selectableGroup()) {
        options.forEach { (value, label) ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .selectable(selected = value == selected, role = Role.RadioButton, onClick = { onSelect(value) }),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = value == selected, onClick = null)
                Box(Modifier.weight(1f)) { Text(label, style = MaterialTheme.typography.bodyLarge) }
            }
        }
    }
}

/**
 * A row of a segmented group that is one of several choices. Mark that group as a
 * `selectableGroup`. [description] replaces what a screen reader says, when [supporting] would not
 * read well aloud.
 */
@Composable
internal fun RadioRow(
    title: String,
    supporting: String,
    selected: Boolean,
    onClick: () -> Unit,
    description: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    ListRow(
        title,
        modifier = Modifier.semantics {
            role = Role.RadioButton
            this.selected = selected
            if (description != null) contentDescription = description
        },
        supporting = supporting,
        icon = if (selected) Icons.Rounded.RadioButtonChecked else Icons.Rounded.RadioButtonUnchecked,
        trailing = trailing,
        onClick = onClick,
    )
}

/** Filter chips that wrap onto more lines, with exactly one selected. */
@Composable
internal fun <T> WrappingChips(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    FlowRow(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, label) ->
            val on = value == selected
            FilterChip(
                selected = on,
                onClick = { onSelect(value) },
                label = { Text(label) },
                modifier = Modifier.semantics { role = Role.RadioButton },
                leadingIcon = if (on) {
                    { Icon(Icons.Rounded.Check, contentDescription = null, Modifier.size(FilterChipDefaults.IconSize)) }
                } else {
                    null
                },
            )
        }
    }
}
