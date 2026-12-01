package dev.smartdialer.feature.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ListAlt
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BackHand
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.Banner
import dev.smartdialer.ui.components.ConnectedChoice
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.components.SwitchRow
import dev.smartdialer.ui.data.AnswerStyle
import dev.smartdialer.ui.data.LocalAppState
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

private enum class BackupDialog { Export, Import }

private enum class ImportMode(val label: String) {
    Merge("Merge with what is on this phone"),
    Replace("Replace what is on this phone"),
}

@Composable
internal fun OfflineDataPage(navigator: Navigator, modifier: Modifier) {
    val state = rememberSettingsState()
    var dialog by remember { mutableStateOf<BackupDialog?>(null) }

    SettingsScaffold("Offline data", navigator, modifier) {
        Banner(
            "This app can’t go online. Import files you download yourself.",
            Icons.Rounded.WifiOff,
            Modifier.padding(bottom = BlockGap),
        )
        SegmentedGroup(title = "Speech and summaries") {
            ImportRow(
                "Speech-to-text model",
                if (state.speechModelImported) "Sample import, no file was read" else "Not imported",
                Icons.Rounded.Mic,
            ) { state.speechModelImported = true }
            ListRow("Voice", supporting = "Android system voice", icon = Icons.Rounded.RecordVoiceOver)
            ImportRow(
                "Summary model",
                if (state.summaryModelImported) "Sample import, no file was read" else "Not imported",
                Icons.Rounded.AutoAwesome,
            ) { state.summaryModelImported = true }
        }
        SegmentedGroup(title = "Number lists") {
            ImportRow(
                "Spam list",
                if (state.spamListReimported) {
                    "Sample import just now · 41,200 numbers"
                } else {
                    "Imported 12 days ago · 41,200 numbers"
                },
                Icons.AutoMirrored.Rounded.ListAlt,
            ) { state.spamListReimported = true }
            ImportRow(
                "Caller names",
                if (state.namesImported) "Sample import, no file was read" else "None",
                Icons.Rounded.Badge,
            ) { state.namesImported = true }
        }
        SegmentedGroup(title = "Backup") {
            ListRow(
                "Export everything",
                supporting = state.exportStatus ?: "Encrypted file",
                icon = Icons.Rounded.Save,
                trailing = { Chevron() },
                onClick = { dialog = BackupDialog.Export },
            )
            ListRow(
                "Import a backup",
                supporting = state.importStatus ?: "Merge or replace, asked each time",
                icon = Icons.Rounded.Restore,
                trailing = { Chevron() },
                onClick = { dialog = BackupDialog.Import },
            )
        }
        Footnote("Sample figures, for layout only.")
    }

    when (dialog) {
        BackupDialog.Export -> SettingsDialog(
            "Export everything",
            onDismiss = { dialog = null },
            confirmLabel = "Export",
            onConfirm = {
                val scope = if (state.includeRecordings) "with recordings" else "without recordings"
                state.exportStatus = "Simulated export $scope. No file was written."
                dialog = null
            },
            dismissLabel = "Cancel",
        ) {
            SwitchRow(
                "Include recordings",
                state.includeRecordings,
                { state.includeRecordings = it },
                supporting = "One encrypted file",
            )
        }

        BackupDialog.Import -> {
            // Asked every time, so the choice starts at merge again.
            var mode by remember { mutableStateOf(ImportMode.Merge) }
            SettingsDialog(
                "Import a backup",
                onDismiss = { dialog = null },
                confirmLabel = "Import",
                onConfirm = {
                    state.importStatus = "Simulated ${mode.name.lowercase()}. No file was read."
                    dialog = null
                },
                dismissLabel = "Cancel",
            ) {
                RadioOptions(ImportMode.entries.map { it to it.label }, mode) { mode = it }
            }
        }

        null -> Unit
    }
}

@Composable
private fun ImportRow(title: String, supporting: String, icon: ImageVector, onImport: () -> Unit) {
    ListRow(
        title,
        supporting = supporting,
        icon = icon,
        trailing = { Icon(Icons.Rounded.UploadFile, contentDescription = "Import") },
        onClick = onImport,
    )
}

@Composable
internal fun GesturesPage(navigator: Navigator, modifier: Modifier) {
    val state = rememberSettingsState()
    val app = LocalAppState.current
    SettingsScaffold("Gestures", navigator, modifier) {
        SegmentedGroup(title = "Motion") {
            SwitchRow(
                "Flip to silence",
                state.flipToSilence,
                { state.flipToSilence = it },
                supporting = "Place face down while ringing",
                icon = Icons.Rounded.ScreenRotation,
            )
            SwitchRow(
                "Pocket protection",
                state.pocketProtection,
                { state.pocketProtection = it },
                supporting = "Ignore touches when covered",
                icon = Icons.Rounded.BackHand,
            )
        }
        Labeled("Answering calls") {
            ConnectedChoice(
                AnswerStyle.entries.map { it to it.label },
                app.answerStyle,
                { app.answerStyle = it },
                Modifier.fillMaxWidth(),
            )
        }
        ActionButton(
            "Preview",
            onClick = { navigator.open(Page.Incoming) },
            modifier = Modifier.fillMaxWidth(),
            icon = Icons.Rounded.Visibility,
            size = ActionSize.Medium,
        )
    }
}
