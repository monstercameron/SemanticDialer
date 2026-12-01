package dev.smartdialer.feature.settings.data

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Save
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.feature.settings.R
import dev.smartdialer.feature.settings.common.Chevron
import dev.smartdialer.feature.settings.common.Gated
import dev.smartdialer.feature.settings.common.rememberGate
import dev.smartdialer.model.FileRef
import dev.smartdialer.ui.a11y.Announcement
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.nav.Navigator

private const val BACKUP_FILE_NAME = "smart-dialer-backup"
private const val BACKUP_FILE_TYPE = "application/octet-stream"

private enum class BackupDialog { Export, Import }

/** The export file: writing it and reading one back. */
@Composable
internal fun BackupSection(model: BackupViewModel, navigator: Navigator) {
    val state by model.state.collectAsState()
    var dialog by rememberSaveable { mutableStateOf<BackupDialog?>(null) }
    val create = rememberLauncherForActivityResult(CreateDocument(BACKUP_FILE_TYPE)) { uri ->
        if (uri == null) model.abandon() else model.export(FileRef(uri.toString()))
    }
    val open = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri == null) model.abandon() else model.import(FileRef(uri.toString()))
    }
    // Nothing to offer without an implementation, whatever the feature switch says.
    val available = model.available

    val rows = @Composable {
        SegmentedGroup(title = stringResource(R.string.settings_data_backup)) {
            val canExport = available && !state.recovery
            ListRow(
                stringResource(R.string.settings_data_export),
                supporting = when {
                    !available -> notEnabledText()
                    state.recovery -> stringResource(R.string.settings_data_nothing_to_export)
                    else -> exportText(state.export, model.simulated)
                },
                icon = Icons.Rounded.Save,
                trailing = { Chevron() },
                onClick = if (canExport) ({ dialog = BackupDialog.Export }) else null,
            )
            ListRow(
                stringResource(R.string.settings_data_import_backup),
                supporting = when {
                    !available -> notEnabledText()
                    state.recovery && state.import == null -> stringResource(R.string.settings_data_recovery_offer)
                    else -> importText(state.import, model.simulated)
                },
                icon = Icons.Rounded.Restore,
                trailing = { Chevron() },
                onClick = if (available) ({ dialog = BackupDialog.Import }) else null,
            )
        }
    }
    // The feature pauses while the saved data cannot be opened, which is when recovery is for.
    if (state.recovery) rows() else Gated(rememberGate(FeatureId.Backup), navigator, rows)
    state.notice?.let { BackupNoticeDialog(it, model::acknowledge) }
    val exported = state.export as? ExportStatus.Finished
    val imported = state.import as? ImportStatus.Finished
    Announcement(
        when {
            imported != null -> importText(imported, model.simulated)
            exported != null -> exportText(exported, model.simulated)
            else -> ""
        },
    )

    when (dialog) {
        BackupDialog.Export -> ExportDialog(
            state.includeRecordings,
            model::setIncludeRecordings,
            askPassphrase = !model.simulated,
            onDismiss = { dialog = null },
        ) { passphrase ->
            dialog = null
            model.prepare(passphrase)
            if (model.simulated) model.export(FileRef(SAMPLE_SOURCE)) else create.launch(BACKUP_FILE_NAME)
        }

        BackupDialog.Import -> ImportDialog(
            askPassphrase = !model.simulated,
            recovery = state.recovery,
            onDismiss = { dialog = null },
            onImport = { passphrase, mode ->
                dialog = null
                model.prepare(passphrase, mode)
                if (model.simulated) model.import(FileRef(SAMPLE_SOURCE)) else open.launch(arrayOf("*/*"))
            },
        )

        null -> Unit
    }
}
