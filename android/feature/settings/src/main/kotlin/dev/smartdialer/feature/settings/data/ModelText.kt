// Models in words.

package dev.smartdialer.feature.settings.data

import android.text.format.Formatter
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import dev.smartdialer.domain.speech.DeleteResult
import dev.smartdialer.domain.speech.ImportRejection
import dev.smartdialer.feature.settings.R
import dev.smartdialer.model.ModelKind
import dev.smartdialer.ui.format.isolate
import java.text.NumberFormat

@Composable
internal fun notEnabledText(): String = stringResource(R.string.settings_setup_not_enabled)

/** The line under a model's name: what is running, what went wrong, or what is there. */
@Composable
internal fun modelText(kind: ModelKind, row: ModelRow, sample: Boolean): String {
    val progress = row.progress
    val problem = row.problem
    val model = row.model
    return when {
        progress != null -> {
            val percent = NumberFormat.getPercentInstance(LocalConfiguration.current.locales[0])
            stringResource(R.string.settings_data_importing_progress, percent.format(progress.toDouble()))
        }

        problem != null -> problemText(problem)

        model != null && sample -> stringResource(R.string.settings_data_sample_import)

        model != null -> stringResource(
            R.string.settings_data_model_imported,
            isolate(model.name),
            fileSize(model.sizeBytes),
        )

        // Without a voice model the phone's own voice speaks.
        kind == ModelKind.Voice -> stringResource(R.string.settings_system_voice)

        else -> stringResource(R.string.settings_data_not_imported)
    }
}

@Composable
private fun fileSize(bytes: Long): String = Formatter.formatShortFileSize(LocalContext.current, bytes)

@Composable
private fun problemText(problem: ModelProblem): String = when (problem) {
    is ModelProblem.Rejected -> when (val reason = problem.reason) {
        ImportRejection.UnknownFiles -> stringResource(R.string.settings_data_unknown_files)

        is ImportRejection.MissingFiles -> stringResource(
            R.string.settings_data_missing_files,
            reason.names.joinToString("\n") { isolate(it) },
        )

        is ImportRejection.DamagedFile -> stringResource(R.string.settings_data_damaged_file, isolate(reason.name))

        is ImportRejection.NotEnoughSpace -> stringResource(
            R.string.settings_data_no_space,
            fileSize(reason.neededBytes),
            fileSize(reason.availableBytes),
        )

        ImportRejection.Unreadable -> stringResource(R.string.settings_data_unreadable_files)

        ImportRejection.InUse -> stringResource(R.string.settings_data_model_in_use)
    }

    is ModelProblem.NotDeleted -> stringResource(
        if (problem.result == DeleteResult.InUse) {
            R.string.settings_data_model_in_use
        } else {
            R.string.settings_data_not_deleted
        },
    )
}

/** What to say aloud when something finished, or nothing. */
@Composable
internal fun eventText(event: Pair<ModelKind, ModelEvent>?): String {
    if (event == null) return ""
    val (kind, what) = event
    val resource = when (what) {
        ModelEvent.Imported -> R.string.settings_data_announce_imported
        ModelEvent.Deleted -> R.string.settings_data_announce_deleted
        ModelEvent.Failed -> R.string.settings_data_announce_failed
    }
    return stringResource(resource, stringResource(kind.title))
}
