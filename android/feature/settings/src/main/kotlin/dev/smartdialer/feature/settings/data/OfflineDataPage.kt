package dev.smartdialer.feature.settings.data

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import dev.smartdialer.designsystem.LocalCallColors
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.feature.settings.R
import dev.smartdialer.feature.settings.common.BlockGap
import dev.smartdialer.feature.settings.common.Footnote
import dev.smartdialer.feature.settings.common.SettingsScaffold
import dev.smartdialer.feature.settings.common.pageViewModel
import dev.smartdialer.feature.settings.ports.LocalSettingsPorts
import dev.smartdialer.ui.components.Banner
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.nav.LocalRepositories
import dev.smartdialer.ui.nav.LocalRoute
import dev.smartdialer.ui.nav.LocalTimeSource
import dev.smartdialer.ui.nav.Navigator

/** Everything the app takes in from files, and the file it writes. Nothing is downloaded. */
@Composable
internal fun OfflineDataPage(navigator: Navigator, modifier: Modifier) {
    val repositories = LocalRepositories.current
    val ports = LocalSettingsPorts.current
    val origin = LocalRoute.current.origin
    val time = LocalTimeSource.current
    val models = pageViewModel { ModelsViewModel(ports.models(origin)) }
    val lists = pageViewModel { NumberListsViewModel(repositories.rules, time) }
    val backup = pageViewModel { BackupViewModel(ports.backups(origin), repositories.settings.backup) }
    val backupSaveFailed by backup.saveFailed.collectAsState()

    SettingsScaffold(
        stringResource(R.string.settings_data_title),
        navigator,
        modifier,
        saveFailed = backupSaveFailed,
    ) {
        Banner(
            stringResource(R.string.settings_data_offline),
            Icons.Rounded.WifiOff,
            Modifier.padding(bottom = BlockGap),
        )
        ModelsSection(models)
        NumberListsSection(lists, navigator)
        BackupSection(backup, navigator)
        if (origin == DataOrigin.Sample) Footnote(stringResource(R.string.settings_data_sample))
    }
}

/** A row that takes in a file, said as such to a screen reader. */
@Composable
internal fun ImportRow(
    title: String,
    supporting: String,
    icon: ImageVector,
    imported: Boolean = false,
    onImport: () -> Unit,
) {
    val action = stringResource(R.string.settings_data_import_action)
    ListRow(
        title,
        modifier = Modifier.semantics { onClick(label = action, action = null) },
        supporting = supporting,
        icon = icon,
        trailing = {
            if (imported) {
                Icon(
                    Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = LocalCallColors.current.call,
                )
            } else {
                Icon(
                    Icons.Rounded.UploadFile,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        onClick = onImport,
    )
}
