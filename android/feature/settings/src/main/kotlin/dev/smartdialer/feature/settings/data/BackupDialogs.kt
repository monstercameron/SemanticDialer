package dev.smartdialer.feature.settings.data

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.smartdialer.feature.settings.R
import dev.smartdialer.feature.settings.common.RadioOptions
import dev.smartdialer.feature.settings.common.SettingsDialog
import dev.smartdialer.feature.settings.ports.BackupImportMode
import dev.smartdialer.feature.settings.ports.BackupResult
import dev.smartdialer.feature.settings.ports.MIN_BACKUP_PASSPHRASE
import dev.smartdialer.ui.components.SwitchRow
import dev.smartdialer.ui.components.autoFocusKeyboard

@Composable
internal fun ExportDialog(
    includeRecordings: Boolean,
    onIncludeRecordings: (Boolean) -> Unit,
    askPassphrase: Boolean,
    onDismiss: () -> Unit,
    onExport: (CharArray) -> Unit,
) {
    // Deliberately not saved: a passphrase is never written anywhere.
    val passphrase = remember { TextFieldState() }
    SettingsDialog(
        stringResource(R.string.settings_data_export),
        onDismiss = onDismiss,
        confirmLabel = stringResource(R.string.settings_data_export_action),
        confirmEnabled = !askPassphrase ||
            (passphrase.text.isNotBlank() && passphrase.text.length >= MIN_BACKUP_PASSPHRASE),
        onConfirm = { onExport(passphrase.take()) },
        dismissLabel = stringResource(R.string.settings_cancel_action),
    ) {
        SwitchRow(
            stringResource(R.string.settings_data_include_recordings),
            includeRecordings,
            onIncludeRecordings,
            supporting = stringResource(R.string.settings_data_one_file),
        )
        Text(stringResource(R.string.settings_data_export_holds))
        if (askPassphrase) {
            PassphraseField(passphrase, stringResource(R.string.settings_data_passphrase_rule, MIN_BACKUP_PASSPHRASE))
        }
    }
}

/** Asked every time, so the choice starts at merge again. */
@Composable
internal fun ImportDialog(
    askPassphrase: Boolean,
    recovery: Boolean,
    onDismiss: () -> Unit,
    onImport: (CharArray, BackupImportMode) -> Unit,
) {
    val passphrase = remember { TextFieldState() }
    var mode by rememberSaveable { mutableStateOf(BackupImportMode.Merge) }
    SettingsDialog(
        stringResource(R.string.settings_data_import_backup),
        onDismiss = onDismiss,
        confirmLabel = stringResource(R.string.settings_data_import_action),
        confirmEnabled = !askPassphrase || passphrase.text.isNotBlank(),
        onConfirm = { onImport(passphrase.take(), mode) },
        dismissLabel = stringResource(R.string.settings_cancel_action),
    ) {
        if (recovery) {
            // There is nothing to merge with or to replace.
            Text(stringResource(R.string.settings_data_recovery_warning))
        } else {
            val options = listOf(
                BackupImportMode.Merge to stringResource(R.string.settings_data_merge),
                BackupImportMode.Replace to stringResource(R.string.settings_data_replace),
            )
            RadioOptions(options, mode) { mode = it }
        }
        Text(stringResource(R.string.settings_data_import_holds))
        if (askPassphrase) PassphraseField(passphrase)
    }
}

/** The typed characters, as the array that can be cleared after use. */
private fun TextFieldState.take(): CharArray = CharArray(text.length) { text[it] }

@Composable
private fun PassphraseField(state: TextFieldState, rule: String? = null) {
    OutlinedSecureTextField(
        state,
        Modifier.fillMaxWidth().autoFocusKeyboard(),
        label = { Text(stringResource(R.string.settings_data_passphrase_field)) },
        supportingText = rule?.let { { Text(it) } },
    )
}

/** The line under "Export everything". */
@Composable
internal fun exportText(status: ExportStatus?, simulated: Boolean): String = when (status) {
    null -> stringResource(R.string.settings_data_encrypted_file)

    ExportStatus.Running -> stringResource(R.string.settings_data_exporting)

    is ExportStatus.Finished -> when {
        status.result != BackupResult.Done -> resultText(status.result)
        !simulated -> stringResource(R.string.settings_data_exported)
        status.withRecordings -> stringResource(R.string.settings_data_simulated_export_with)
        else -> stringResource(R.string.settings_data_simulated_export_without)
    }
}

/** The line under "Import a backup". */
@Composable
internal fun importText(status: ImportStatus?, simulated: Boolean): String = when (status) {
    null -> stringResource(R.string.settings_data_import_asks)

    ImportStatus.Running -> stringResource(R.string.settings_data_importing)

    is ImportStatus.Finished -> {
        val merged = status.mode == BackupImportMode.Merge
        when {
            status.result != BackupResult.Done -> resultText(status.result)

            simulated -> stringResource(
                if (merged) R.string.settings_data_simulated_merge else R.string.settings_data_simulated_replace,
            )

            else -> stringResource(if (merged) R.string.settings_data_merged else R.string.settings_data_replaced)
        }
    }
}

@Composable
private fun resultText(result: BackupResult): String = stringResource(
    when (result) {
        BackupResult.Done -> R.string.settings_data_exported

        is BackupResult.WrittenIncomplete -> R.string.settings_data_exported_incomplete

        is BackupResult.Imported -> when {
            result.intoNewDatabase -> R.string.settings_data_recovered
            else -> R.string.settings_data_imported_check
        }

        BackupResult.WrongPassphrase -> R.string.settings_data_wrong_passphrase

        BackupResult.Damaged -> R.string.settings_data_damaged_backup

        BackupResult.Failed -> R.string.settings_data_backup_failed
    },
)
