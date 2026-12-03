package dev.smartdialer.feature.settings.data

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.feature.settings.R
import dev.smartdialer.feature.settings.common.Footnote
import dev.smartdialer.feature.settings.common.notEnabledHere
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.ModelKind
import dev.smartdialer.ui.a11y.Announcement
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.nav.LocalRoute

internal val ModelKind.title: Int
    get() = when (this) {
        ModelKind.LiveTranscription -> R.string.settings_data_model_live
        ModelKind.Transcription -> R.string.settings_data_model_transcription
        ModelKind.Voice -> R.string.settings_data_model_voice
        ModelKind.Summary -> R.string.settings_data_model_summary
        ModelKind.Decision -> R.string.settings_data_model_decision
    }

private val ModelKind.icon: ImageVector
    get() = when (this) {
        ModelKind.LiveTranscription -> Icons.Rounded.Subtitles
        ModelKind.Transcription -> Icons.Rounded.Mic
        ModelKind.Voice -> Icons.Rounded.RecordVoiceOver
        ModelKind.Summary -> Icons.Rounded.AutoAwesome
        ModelKind.Decision -> Icons.AutoMirrored.Rounded.Label
    }

/** The speech and summary models. Real ones come from the system file picker. */
@Composable
internal fun ModelsSection(model: ModelsViewModel) {
    val state by model.state.collectAsState()
    val sample = LocalRoute.current.origin == DataOrigin.Sample
    var chosen by rememberSaveable { mutableStateOf<ModelKind?>(null) }
    // Which kind the open picker is for.
    var picking by rememberSaveable { mutableStateOf<ModelKind?>(null) }

    fun picked(uris: List<Uri>) {
        val kind = picking ?: return
        picking = null
        model.import(kind, uris.map { FileRef(it.toString()) })
    }
    val files = rememberLauncherForActivityResult(OpenMultipleDocuments()) { picked(it) }
    val folder = rememberLauncherForActivityResult(OpenDocumentTree()) { picked(listOfNotNull(it)) }

    // Importing works by itself; only the features that would use a model may be switched off.
    SegmentedGroup(title = stringResource(R.string.settings_data_models)) {
        val rows = state.rows
        if (rows == null) {
            ListRow(stringResource(R.string.settings_setup_models), supporting = notEnabledText())
        } else {
            rows.forEach { (kind, row) ->
                ImportRow(
                    stringResource(kind.title),
                    modelText(kind, row, sample),
                    kind.icon,
                    imported = row.model != null,
                ) {
                    // A sample import reads nothing, so there is nothing to choose.
                    if (sample && row.model == null) {
                        model.import(kind, listOf(FileRef(SAMPLE_SOURCE)))
                    } else {
                        chosen = kind
                    }
                }
            }
        }
    }
    if (notEnabledHere(FeatureId.Transcripts)) Footnote(stringResource(R.string.settings_data_models_unused))
    Announcement(eventText(state.event))

    val kind = chosen
    val row = state.rows?.get(kind)
    if (kind != null && row != null) {
        ModelDialog(
            kind,
            row,
            sample,
            onFiles = {
                if (sample) {
                    model.import(kind, listOf(FileRef(SAMPLE_SOURCE)))
                } else {
                    picking = kind
                    files.launch(arrayOf("*/*"))
                }
            },
            onFolder = {
                picking = kind
                folder.launch(null)
            },
            onCancelImport = { model.cancel(kind) },
            onDelete = { model.delete(kind) },
            onDismiss = { chosen = null },
        )
    }
}

/** Stands for a file where a sample import needs one. Nothing reads it. */
internal const val SAMPLE_SOURCE = "sample:file"
