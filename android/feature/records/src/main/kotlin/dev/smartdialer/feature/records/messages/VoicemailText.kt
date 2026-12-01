package dev.smartdialer.feature.records.messages

import androidx.annotation.StringRes
import dev.smartdialer.domain.voicemail.VoicemailBlock
import dev.smartdialer.domain.voicemail.VoicemailProblem
import dev.smartdialer.domain.voicemail.VoicemailSetup
import dev.smartdialer.domain.voicemail.VoicemailState
import dev.smartdialer.feature.records.R

/**
 * The line under "Call voicemail". It says voicemail works only when a source says so itself. Null
 * is a page that knows nothing of the phone's voicemail, such as a sample.
 */
@StringRes
internal fun voicemailLine(state: VoicemailState?): Int = when (state) {
    null -> R.string.records_voicemail_unconfirmed

    is VoicemailState.Blocked -> when (state.block) {
        VoicemailBlock.NotDefaultPhoneApp -> R.string.records_voicemail_not_default
        is VoicemailBlock.PermissionMissing -> R.string.records_voicemail_no_permission
        VoicemailBlock.SystemError -> R.string.records_voicemail_unavailable
    }

    VoicemailState.NoSource -> R.string.records_voicemail_no_source

    is VoicemailState.NotWorking -> when (state.setup) {
        VoicemailSetup.SettingUp -> R.string.records_voicemail_setting_up

        VoicemailSetup.CanBeSetUp, VoicemailSetup.NotSetUp -> R.string.records_voicemail_not_set_up

        VoicemailSetup.Failed -> R.string.records_voicemail_setup_failed

        VoicemailSetup.TurnedOff -> R.string.records_voicemail_off

        // A working source makes the state Ready; here it is not known what the source means.
        VoicemailSetup.Ready, VoicemailSetup.Unknown -> R.string.records_voicemail_unclear
    }

    // The first problem in this order is the one worth saying.
    is VoicemailState.Ready -> state.problems.minOrNull()?.let(::problemLine) ?: R.string.records_voicemail_ready

    VoicemailState.Unconfirmed -> R.string.records_voicemail_may_miss
}

@StringRes
private fun problemLine(problem: VoicemailProblem): Int = when (problem) {
    VoicemailProblem.NoConnection -> R.string.records_voicemail_no_connection
    VoicemailProblem.MobileDataNeeded -> R.string.records_voicemail_mobile_data
    VoicemailProblem.ServerError -> R.string.records_voicemail_server_error
    VoicemailProblem.BadSettings -> R.string.records_voicemail_bad_settings
    VoicemailProblem.NotificationsDown -> R.string.records_voicemail_unannounced
    VoicemailProblem.MessagesWaiting -> R.string.records_voicemail_waiting
    VoicemailProblem.MailboxFull -> R.string.records_voicemail_full
}
