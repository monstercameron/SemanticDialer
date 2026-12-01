package dev.smartdialer.feature.settings.assistant

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoDelete
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.feature.settings.R
import dev.smartdialer.feature.settings.common.BlockGap
import dev.smartdialer.feature.settings.common.Chevron
import dev.smartdialer.feature.settings.common.RadioOptions
import dev.smartdialer.feature.settings.common.SettingsDialog
import dev.smartdialer.feature.settings.common.SettingsScaffold
import dev.smartdialer.feature.settings.common.pageViewModel
import dev.smartdialer.feature.settings.common.rememberGate
import dev.smartdialer.model.Retention
import dev.smartdialer.ui.components.Banner
import dev.smartdialer.ui.components.BannerKind
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.components.SwitchRow
import dev.smartdialer.ui.format.CountOf
import dev.smartdialer.ui.format.countText
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.LocalRepositories
import dev.smartdialer.ui.nav.Navigator

private enum class RecordingDialog { Selected, Retention }

@Composable
internal fun RecordingSettingsPage(navigator: Navigator, modifier: Modifier) {
    val repositories = LocalRepositories.current
    val model = pageViewModel { RecordingViewModel(repositories.settings.recording, repositories.contacts) }
    val settings by model.settings.collectAsState()
    val saveFailed by model.saveFailed.collectAsState()
    var dialog by rememberSaveable { mutableStateOf<RecordingDialog?>(null) }

    SettingsScaffold(
        stringResource(R.string.settings_recording_title),
        navigator,
        modifier,
        gate = rememberGate(FeatureId.Recording),
        saveFailed = saveFailed,
    ) {
        Banner(
            stringResource(R.string.settings_recording_law),
            Icons.Rounded.Gavel,
            Modifier.padding(bottom = BlockGap),
            kind = BannerKind.Warning,
        )
        SegmentedGroup(title = stringResource(R.string.settings_recording_automatic)) {
            SwitchRow(
                stringResource(R.string.settings_recording_unknown),
                settings.unknownNumbers,
                model::setUnknownNumbers,
                icon = Icons.Rounded.PersonSearch,
            )
            SwitchRow(
                stringResource(R.string.settings_recording_all_contacts),
                settings.allContacts,
                model::setAllContacts,
                icon = Icons.Rounded.Contacts,
            )
            ListRow(
                stringResource(R.string.settings_recording_selected),
                supporting = countText(CountOf.Chosen, settings.selectedPeople.size),
                icon = Icons.Rounded.Group,
                trailing = { Chevron() },
                onClick = { dialog = RecordingDialog.Selected },
            )
        }
        SegmentedGroup(title = stringResource(R.string.settings_recording_notice)) {
            ListRow(
                stringResource(R.string.settings_recording_rules),
                supporting = stringResource(R.string.settings_recording_rules_supporting),
                icon = Icons.Rounded.LocationOn,
                trailing = { Chevron() },
                onClick = { navigator.open(Destination.RecordingRules()) },
            )
        }
        SegmentedGroup(title = stringResource(R.string.settings_recording_after)) {
            SwitchRow(
                stringResource(R.string.settings_recording_transcribe),
                settings.transcribe,
                model::setTranscribe,
                icon = Icons.AutoMirrored.Rounded.Notes,
            )
            SwitchRow(
                stringResource(R.string.settings_recording_summarize),
                settings.summarize,
                model::setSummarize,
                icon = Icons.Rounded.AutoAwesome,
            )
            ListRow(
                stringResource(R.string.settings_recording_delete_after),
                supporting = if (settings.retention == Retention.Never) {
                    stringResource(R.string.settings_recording_kept)
                } else {
                    retentionText(settings.retention)
                },
                icon = Icons.Rounded.AutoDelete,
                trailing = { Chevron() },
                onClick = { dialog = RecordingDialog.Retention },
            )
        }
    }

    when (dialog) {
        RecordingDialog.Selected -> {
            val contacts by model.contacts.collectAsState()
            SelectedContactsDialog(
                contacts,
                settings.selectedPeople,
                model::setSelected,
                onDismiss = { dialog = null },
            )
        }

        RecordingDialog.Retention -> SettingsDialog(
            stringResource(R.string.settings_recording_delete_after),
            onDismiss = { dialog = null },
        ) {
            val options = Retention.entries.map { it to retentionText(it) }
            RadioOptions(options, settings.retention, model::setRetention)
        }

        null -> Unit
    }
}

/** "Never", "30 days" or "1 year". */
@Composable
internal fun retentionText(retention: Retention): String {
    val age = retention.maxAge ?: return stringResource(R.string.settings_recording_never)
    val days = age.toDays().toInt()
    return if (days % DAYS_IN_YEAR == 0) {
        val years = days / DAYS_IN_YEAR
        pluralStringResource(R.plurals.settings_recording_years, years, years)
    } else {
        pluralStringResource(R.plurals.settings_recording_days, days, days)
    }
}

private const val DAYS_IN_YEAR = 365
