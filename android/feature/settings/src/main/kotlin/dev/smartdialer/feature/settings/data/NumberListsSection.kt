package dev.smartdialer.feature.settings.data

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ListAlt
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.PhoneDisabled
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.feature.settings.R
import dev.smartdialer.feature.settings.common.Footnote
import dev.smartdialer.feature.settings.common.Gated
import dev.smartdialer.feature.settings.common.notEnabledHere
import dev.smartdialer.feature.settings.common.rememberGate
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.NumberListKind
import dev.smartdialer.ui.a11y.Announcement
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.nav.LocalRoute
import dev.smartdialer.ui.nav.Navigator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.NumberFormat

/** The spam list, the caller names and the do-not-call registry, each replaced whole by an import. */
@Composable
internal fun NumberListsSection(model: NumberListsViewModel, navigator: Navigator) {
    val state by model.state.collectAsState()
    val sample = LocalRoute.current.origin == DataOrigin.Sample
    val resolver = LocalContext.current.applicationContext.contentResolver
    var picking by rememberSaveable { mutableStateOf<NumberListKind?>(null) }
    val picker = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        val kind = picking
        picking = null
        if (kind != null && uri != null) {
            model.import(kind, FileRef(uri.toString())) { fileName(resolver, uri) }
        }
    }

    fun import(kind: NumberListKind) {
        if (sample) {
            model.simulate(kind)
        } else {
            picking = kind
            picker.launch(arrayOf("*/*"))
        }
    }

    Gated(rememberGate(FeatureId.SpamLists), navigator) {
        SegmentedGroup(title = stringResource(R.string.settings_data_lists)) {
            ImportRow(
                stringResource(R.string.settings_data_spam_list),
                listText(NumberListKind.Spam, state),
                Icons.AutoMirrored.Rounded.ListAlt,
            ) { import(NumberListKind.Spam) }
            val names = stringResource(R.string.settings_data_caller_names)
            if (notEnabledHere(FeatureId.CallerNames)) {
                ListRow(names, supporting = notEnabledText(), icon = Icons.Rounded.Badge)
            } else {
                ImportRow(names, listText(NumberListKind.CallerNames, state), Icons.Rounded.Badge) {
                    import(NumberListKind.CallerNames)
                }
            }
            ImportRow(
                stringResource(R.string.settings_data_do_not_call),
                listText(NumberListKind.DoNotCall, state),
                Icons.Rounded.PhoneDisabled,
            ) { import(NumberListKind.DoNotCall) }
        }
        Footnote(stringResource(R.string.settings_data_do_not_call_meaning))
    }
    val failed = state.status.values.any { it == ListImportStatus.Unreadable }
    Announcement(if (failed) stringResource(R.string.settings_data_list_unreadable) else "")
}

/** What the picker calls the file, or the end of its address. */
private suspend fun fileName(resolver: ContentResolver, uri: Uri): String = withContext(Dispatchers.IO) {
    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    } ?: uri.lastPathSegment.orEmpty()
}

@Composable
private fun listText(kind: NumberListKind, state: NumberListsState): String {
    val imported = state.lists[kind]
    val numbers = imported?.let { numbersText(it.list.entries) }
    return when (state.status[kind]) {
        ListImportStatus.Running -> stringResource(R.string.settings_data_importing)

        ListImportStatus.Unreadable -> stringResource(R.string.settings_data_list_unreadable)

        ListImportStatus.Simulated -> if (numbers == null) {
            stringResource(R.string.settings_data_sample_import)
        } else {
            stringResource(R.string.settings_data_sample_list_import, numbers)
        }

        ListImportStatus.Imported, null -> when {
            imported == null || numbers == null -> stringResource(
                if (kind == NumberListKind.CallerNames) {
                    R.string.settings_data_none
                } else {
                    R.string.settings_data_not_imported
                },
            )

            else -> {
                val days = imported.daysAgo
                val age = if (days == 0) {
                    stringResource(R.string.settings_data_imported_today)
                } else {
                    pluralStringResource(R.plurals.settings_data_imported_days, days, days)
                }
                val line = stringResource(R.string.settings_data_both, age, numbers)
                val skipped = imported.list.rejected
                if (skipped == 0) {
                    line
                } else {
                    val rows = pluralStringResource(R.plurals.settings_data_rows_skipped, skipped, skipped)
                    stringResource(R.string.settings_data_both, line, rows)
                }
            }
        }
    }
}

/** "41,200 numbers", grouped as the locale writes numbers. */
@Composable
private fun numbersText(count: Int): String {
    val written = NumberFormat.getIntegerInstance(LocalConfiguration.current.locales[0]).format(count)
    return pluralStringResource(R.plurals.settings_data_numbers, count, written)
}
