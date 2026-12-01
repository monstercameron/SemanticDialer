package dev.smartdialer.feature.settings.data

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.settings.R
import dev.smartdialer.feature.settings.common.SettingsDialog
import dev.smartdialer.model.ModelKind

/** What can be done with one kind of model: pick it, stop its import or delete it. */
@Composable
internal fun ModelDialog(
    kind: ModelKind,
    row: ModelRow,
    sample: Boolean,
    onFiles: () -> Unit,
    onFolder: () -> Unit,
    onCancelImport: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    SettingsDialog(
        stringResource(kind.title),
        onDismiss = onDismiss,
        confirmLabel = stringResource(R.string.settings_done_action),
    ) {
        Text(modelText(kind, row, sample), style = MaterialTheme.typography.bodyMedium)

        @Composable
        fun Choice(label: Int, action: () -> Unit) {
            TextButton(
                onClick = {
                    onDismiss()
                    action()
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(stringResource(label)) }
        }
        if (row.progress != null) {
            Choice(R.string.settings_data_cancel_import_action, onCancelImport)
        } else {
            if (sample) {
                Choice(R.string.settings_data_import_again_action, onFiles)
            } else {
                Choice(R.string.settings_data_pick_files_action, onFiles)
                Choice(R.string.settings_data_pick_folder_action, onFolder)
            }
            if (row.model != null) Choice(R.string.settings_data_delete_model_action, onDelete)
        }
    }
}
