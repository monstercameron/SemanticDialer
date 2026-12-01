package dev.smartdialer.feature.settings.setup

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.feature.settings.R
import dev.smartdialer.feature.settings.common.BlockGap
import dev.smartdialer.feature.settings.common.Chevron
import dev.smartdialer.feature.settings.common.SettingsScaffold
import dev.smartdialer.feature.settings.common.pageViewModel
import dev.smartdialer.feature.settings.ports.LocalSettingsPorts
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.Banner
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.LocalFeatures
import dev.smartdialer.ui.nav.LocalFix
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

/** What the app adds under the assistant's checklist, such as how to set up call audio. */
val LocalSetupExtras = staticCompositionLocalOf<(@Composable () -> Unit)?> { null }

@Composable
internal fun SetupPage(navigator: Navigator, modifier: Modifier) {
    val features = LocalFeatures.current
    // The checklist is about this phone, so it asks for the real models whatever page led here.
    val models = LocalSettingsPorts.current.models(DataOrigin.Real)
    val app = LocalContext.current.applicationContext
    val model = pageViewModel {
        SetupViewModel(
            features,
            notificationsAllowed = {
                app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            },
            notificationPermission = Manifest.permission.POST_NOTIFICATIONS,
            models = models,
        )
    }
    // Permissions can change while the user is in Android's settings.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, model) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) model.refresh() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val state by model.state.collectAsState()
    SetupContent(state, navigator, modifier)
}

@Composable
internal fun SetupContent(state: SetupState, navigator: Navigator, modifier: Modifier = Modifier) {
    val fix = LocalFix.current
    SettingsScaffold(stringResource(R.string.settings_setup_title), navigator, modifier) {
        Banner(
            stringResource(R.string.settings_setup_privacy),
            Icons.Rounded.Shield,
            Modifier.padding(bottom = BlockGap),
        )
        SegmentedGroup(title = stringResource(R.string.settings_setup_for_calls)) {
            CheckRow(
                stringResource(R.string.settings_setup_phone_app),
                Icons.Rounded.Call,
                state.phoneApp,
                stringResource(R.string.settings_setup_done),
                fix,
            )
            CheckRow(
                stringResource(R.string.settings_setup_contacts),
                Icons.Rounded.Contacts,
                state.contacts,
                stringResource(R.string.settings_setup_allowed),
                fix,
            )
            CheckRow(
                stringResource(R.string.settings_setup_notifications),
                Icons.Rounded.Notifications,
                state.notifications,
                stringResource(R.string.settings_setup_allowed),
                fix,
            )
        }
        SegmentedGroup(title = stringResource(R.string.settings_setup_for_assistant)) {
            CheckRow(
                stringResource(R.string.settings_setup_shizuku),
                Icons.Rounded.Terminal,
                state.shizuku,
                stringResource(R.string.settings_setup_running),
                fix,
            )
            CheckRow(
                stringResource(R.string.settings_setup_audio_test),
                Icons.Rounded.GraphicEq,
                state.audioTest,
                stringResource(R.string.settings_setup_passed),
                fix,
            )
            ListRow(
                stringResource(R.string.settings_setup_models),
                supporting = modelsText(state.models),
                icon = Icons.Rounded.Download,
                trailing = { Chevron() },
                onClick = { navigator.open(Destination.Plain(Page.OfflineData)) },
            )
        }
        LocalSetupExtras.current?.invoke()
        ActionButton(
            stringResource(R.string.settings_setup_skip_action),
            onClick = { navigator.switchTab(Destination.Plain(Page.Home)) },
            modifier = Modifier.fillMaxWidth().padding(bottom = BlockGap),
            size = ActionSize.Medium,
        )
    }
}

@Composable
private fun modelsText(models: ModelCount?): String = when {
    models == null -> stringResource(R.string.settings_setup_not_enabled)
    models.imported == 0 -> stringResource(R.string.settings_data_not_imported)
    else -> stringResource(R.string.settings_setup_models_count, models.imported, models.total)
}
