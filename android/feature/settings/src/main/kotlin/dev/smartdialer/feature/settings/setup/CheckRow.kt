package dev.smartdialer.feature.settings.setup

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import dev.smartdialer.designsystem.LocalCallColors
import dev.smartdialer.domain.capability.Fix
import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.feature.settings.R
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.R as UiR

/**
 * One line of the checklist. Its state is in words, with [ready] as the word for a good one; the
 * icon repeats it. A line that can be put right from here is pressable and says what that does.
 */
@Composable
internal fun CheckRow(title: String, icon: ImageVector, status: SetupStatus, ready: String, onFix: (Fix) -> Unit) {
    val needed = status as? SetupStatus.Needed
    // Starting Shizuku is explained further down this page, so there is nowhere to send the user.
    val fix = needed?.fix?.takeIf { it != Fix.StartShizuku }
    val action = fix?.let { stringResource(fixText(it)) }
    val supporting = when (status) {
        SetupStatus.Ready -> ready

        SetupStatus.Checking -> stringResource(R.string.settings_setup_checking)

        SetupStatus.NotEnabled -> stringResource(R.string.settings_setup_not_enabled)

        is SetupStatus.Needed -> {
            val reason = stringResource(reasonText(status.reason))
            if (action == null) reason else stringResource(R.string.settings_setup_reason_and_fix, reason, action)
        }
    }
    ListRow(
        title,
        modifier = if (action == null) Modifier else Modifier.semantics { onClick(label = action, action = null) },
        supporting = supporting,
        icon = icon,
        trailing = when (status) {
            SetupStatus.Ready -> {
                {
                    Icon(
                        Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = LocalCallColors.current.call,
                    )
                }
            }

            is SetupStatus.Needed -> {
                { Icon(Icons.Rounded.Error, contentDescription = null, tint = MaterialTheme.colorScheme.error) }
            }

            else -> null
        },
        onClick = fix?.let { { onFix(it) } },
    )
}

private fun reasonText(reason: PauseReason): Int = when (reason) {
    PauseReason.NotDefaultDialer -> R.string.settings_setup_not_phone_app
    PauseReason.PermissionMissing -> R.string.settings_setup_not_allowed
    PauseReason.ShizukuNotRunning -> R.string.settings_setup_not_running
    PauseReason.NoCallAudio -> R.string.settings_setup_no_call_audio
    PauseReason.NoSpeechIntoCalls -> R.string.settings_setup_no_speech
    PauseReason.ModelMissing -> R.string.settings_data_not_imported
    is PauseReason.DependencyPaused -> R.string.settings_setup_waiting
    PauseReason.Unknown -> R.string.settings_setup_checking
}

private fun fixText(fix: Fix): Int = when (fix) {
    Fix.BecomeDefaultDialer -> UiR.string.ui_capability_fix_default_dialer
    is Fix.GrantPermissions -> UiR.string.ui_capability_fix_permissions
    Fix.StartShizuku -> UiR.string.ui_capability_fix_shizuku
    Fix.RunAudioTest -> UiR.string.ui_capability_fix_audio_test
    is Fix.ImportModel -> R.string.settings_setup_import_model
}
