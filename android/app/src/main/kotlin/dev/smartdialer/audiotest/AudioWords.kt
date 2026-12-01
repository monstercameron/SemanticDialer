// The words for what call audio reports.

package dev.smartdialer.audiotest

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.smartdialer.R
import dev.smartdialer.platform.audio.AudioFailure
import dev.smartdialer.platform.audio.CallOutput
import dev.smartdialer.platform.audio.probe.AudioAbility
import dev.smartdialer.platform.audio.probe.SetupReport
import dev.smartdialer.platform.audio.shizuku.ShizukuState

internal fun shizukuText(state: ShizukuState): Int = when (state) {
    ShizukuState.NotInstalled -> R.string.shizuku_not_installed
    ShizukuState.NotRunning -> R.string.shizuku_not_running
    ShizukuState.Outdated -> R.string.shizuku_outdated
    ShizukuState.NoPermission -> R.string.shizuku_not_allowed
    ShizukuState.Ready -> R.string.shizuku_ready
}

internal fun outputText(output: CallOutput): Int = when (output) {
    CallOutput.Earpiece -> R.string.output_earpiece
    CallOutput.Speaker -> R.string.output_speaker
    CallOutput.WiredHeadset -> R.string.output_wired
    CallOutput.Bluetooth -> R.string.output_bluetooth
    CallOutput.Other -> R.string.output_other
}

internal fun abilityText(ability: AudioAbility): Int = when (ability) {
    AudioAbility.HearCaller -> R.string.ability_hear_caller
    AudioAbility.CaptureOwn -> R.string.ability_capture_own
    AudioAbility.SpeakToCaller -> R.string.ability_speak
}

internal fun failureText(failure: AudioFailure): Int = when (failure) {
    AudioFailure.ShizukuUnavailable, AudioFailure.ServiceLost, AudioFailure.NotShell ->
        R.string.audio_failure_shizuku

    AudioFailure.PermissionMissing -> R.string.audio_failure_permission

    AudioFailure.CallNotConnected, AudioFailure.CallEnded -> R.string.audio_failure_no_call

    AudioFailure.SeveralCalls -> R.string.audio_failure_several

    AudioFailure.EmergencyCall -> R.string.audio_failure_emergency

    AudioFailure.RouteChanged, AudioFailure.FocusLost, AudioFailure.Busy -> R.string.audio_failure_disturbed

    AudioFailure.NoSound, AudioFailure.OnlySilence, AudioFailure.Silenced, AudioFailure.Stalled ->
        R.string.audio_failure_silence

    AudioFailure.SidesNotSeparate -> R.string.audio_failure_sides

    AudioFailure.NotHeard -> R.string.audio_failure_not_heard

    AudioFailure.PlayedAloud -> R.string.audio_failure_aloud

    AudioFailure.BadAudio -> R.string.audio_failure_voice

    AudioFailure.StorageFailed -> R.string.audio_failure_storage

    AudioFailure.GrantInactive,
    AudioFailure.GrantForOtherCall,
    AudioFailure.NotProven,
    AudioFailure.WrongAudioMode,
    AudioFailure.NoTelephonyDevice,
    AudioFailure.Unsupported,
    AudioFailure.OpenFailed,
    AudioFailure.RouteNotTelephony,
    AudioFailure.SideMissing,
    AudioFailure.Failed,
    -> R.string.audio_failure_phone
}

/** What the check without a call found. */
@Composable
internal fun setupText(report: SetupReport): String {
    val problem = report.failure
    if (problem != null) return stringResource(failureText(problem))
    val missing = report.permissions.filterValues { !it }.keys.map { it.substringAfterLast('.') }
    val permissions = if (missing.isEmpty()) {
        stringResource(R.string.audio_setup_permissions_ok)
    } else {
        stringResource(R.string.audio_setup_permissions_missing, missing.joinToString())
    }
    val devices = stringResource(
        if (report.telephonyInput == true && report.telephonyOutput == true) {
            R.string.audio_setup_devices_ok
        } else {
            R.string.audio_setup_devices_missing
        },
    )
    return "$permissions\n$devices"
}
