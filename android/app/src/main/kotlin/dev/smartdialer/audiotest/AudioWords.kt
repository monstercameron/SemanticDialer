// The words for what call audio reports.

package dev.smartdialer.audiotest

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.smartdialer.R
import dev.smartdialer.model.CallBearer
import dev.smartdialer.platform.audio.AudioFailure
import dev.smartdialer.platform.audio.CallOutput
import dev.smartdialer.platform.audio.capability.AbilityStatus
import dev.smartdialer.platform.audio.capability.CallSetup
import dev.smartdialer.platform.audio.capability.SetupPart
import dev.smartdialer.platform.audio.probe.AudioAbility
import dev.smartdialer.platform.audio.probe.SetupReport
import dev.smartdialer.platform.audio.shizuku.ShizukuState
import dev.smartdialer.ui.format.listText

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

    AudioFailure.UnknownSetup -> R.string.audio_failure_unknown_setup

    AudioFailure.SetupChanged -> R.string.audio_failure_setup_changed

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

internal fun bearerText(bearer: CallBearer): Int = when (bearer) {
    CallBearer.Unknown -> R.string.network_unknown
    CallBearer.WifiCalling -> R.string.network_wifi
    CallBearer.Lte -> R.string.network_lte
    CallBearer.Nr -> R.string.network_nr
    CallBearer.ThirdGeneration -> R.string.network_3g
    CallBearer.SecondGeneration -> R.string.network_2g
}

internal fun setupPartText(part: SetupPart): Int = when (part) {
    SetupPart.System -> R.string.setup_part_system
    SetupPart.Shizuku -> R.string.setup_part_shizuku
    SetupPart.Sim -> R.string.setup_part_sim
    SetupPart.Network -> R.string.setup_part_network
    SetupPart.Output -> R.string.setup_part_output
    SetupPart.BluetoothDevice -> R.string.setup_part_bluetooth
}

internal fun statusText(status: AbilityStatus): Int = when (status) {
    AbilityStatus.Works -> R.string.audio_status_proven
    AbilityStatus.DoesNotWork -> R.string.audio_status_failed
    AbilityStatus.NotTested -> R.string.audio_status_needs_test
    AbilityStatus.ChangedSinceTest -> R.string.audio_status_changed
}

/** The kinds of call in [setups], such as "Earpiece on VoLTE (4G)", each once. */
@Composable
internal fun kindsOfCall(setups: List<CallSetup>): String {
    val kinds = setups.map {
        stringResource(R.string.audio_kind_of_call, stringResource(outputText(it.output)), bearerName(it.bearer))
    }
    return listText(kinds.distinct()).ifEmpty { stringResource(R.string.setup_audio_none) }
}

@Composable
private fun bearerName(bearer: CallBearer): String = stringResource(bearerText(bearer))

/** What the check without a call found. */
@Composable
internal fun setupText(report: SetupReport): String {
    val problem = report.failure
    if (problem != null) return stringResource(failureText(problem))
    val missing = report.permissions.filterValues { !it }.keys.map { it.substringAfterLast('.') }
    val permissions = if (missing.isEmpty()) {
        stringResource(R.string.audio_setup_permissions_ok)
    } else {
        stringResource(R.string.audio_setup_permissions_missing, listText(missing))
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
