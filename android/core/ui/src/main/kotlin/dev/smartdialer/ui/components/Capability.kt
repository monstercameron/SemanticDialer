package dev.smartdialer.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.smartdialer.designsystem.LocalCallColors
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.capability.Fix
import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.model.ModelKind
import dev.smartdialer.ui.R
import dev.smartdialer.ui.a11y.announceChanges

/**
 * The ordinary thing offered instead of a feature that cannot be used, such as writing a note by
 * hand, or the labeled sample preview ([R.string.ui_action_see_sample]). [label] is a resource.
 */
@Immutable
class OrdinaryAction(@param:StringRes val label: Int, val onClick: () -> Unit)

/**
 * What a [CapabilityNotice] says, as resource ids. [title] takes the name [feature] as `%1$s`;
 * [reason] takes the name [reasonFeature] when that is not null.
 */
data class CapabilityNoticeText(
    @param:StringRes val title: Int,
    @param:StringRes val feature: Int,
    @param:StringRes val reason: Int,
    @param:StringRes val reasonFeature: Int? = null,
    @param:StringRes val fixLabel: Int? = null,
    val fix: Fix? = null,
)

/** The words for feature [id] in state [state], or null when it works and there is nothing to say. */
fun capabilityNoticeText(id: FeatureId, state: CapabilityState): CapabilityNoticeText? = when (state) {
    CapabilityState.Available -> null

    CapabilityState.NotEnabled -> CapabilityNoticeText(
        title = R.string.ui_capability_not_enabled_title,
        feature = featureNameRes(id),
        reason = R.string.ui_capability_not_enabled_reason,
    )

    is CapabilityState.Paused -> CapabilityNoticeText(
        title = R.string.ui_capability_paused_title,
        feature = featureNameRes(id),
        reason = pauseReasonRes(state.reason),
        reasonFeature = (state.reason as? PauseReason.DependencyPaused)?.let { featureNameRes(it.feature) },
        fixLabel = state.fix?.let(::fixLabelRes),
        fix = state.fix,
    )
}

/** The name of a feature as the user reads it. */
@StringRes
fun featureNameRes(id: FeatureId): Int = when (id) {
    FeatureId.Calls -> R.string.ui_feature_calls
    FeatureId.CallAudio -> R.string.ui_feature_call_audio
    FeatureId.Recents -> R.string.ui_feature_recents
    FeatureId.Gestures -> R.string.ui_feature_gestures
    FeatureId.Portraits -> R.string.ui_feature_portraits
    FeatureId.Ringtones -> R.string.ui_feature_ringtones
    FeatureId.Vibration -> R.string.ui_feature_vibration
    FeatureId.Blocking -> R.string.ui_feature_blocking
    FeatureId.SpamLists -> R.string.ui_feature_spam_lists
    FeatureId.Places -> R.string.ui_feature_places
    FeatureId.Backup -> R.string.ui_feature_backup
    FeatureId.Recording -> R.string.ui_feature_recording
    FeatureId.Transcripts -> R.string.ui_feature_transcripts
    FeatureId.Summaries -> R.string.ui_feature_summaries
    FeatureId.TakeMessage -> R.string.ui_feature_take_message
    FeatureId.ManualScreening -> R.string.ui_feature_manual_screening
    FeatureId.AutoScreening -> R.string.ui_feature_auto_screening
    FeatureId.TypeToSpeak -> R.string.ui_feature_type_to_speak
    FeatureId.RecordingBackup -> R.string.ui_feature_recording_backup
    FeatureId.WatchAndCar -> R.string.ui_feature_watch_and_car
    FeatureId.CallerNames -> R.string.ui_feature_caller_names
    FeatureId.VisualVoicemail -> R.string.ui_feature_visual_voicemail
    FeatureId.Translation -> R.string.ui_feature_translation
}

@StringRes
private fun pauseReasonRes(reason: PauseReason): Int = when (reason) {
    PauseReason.Unknown -> R.string.ui_capability_reason_unknown
    PauseReason.NotDefaultDialer -> R.string.ui_capability_reason_not_default_dialer
    PauseReason.PermissionMissing -> R.string.ui_capability_reason_permission
    PauseReason.ShizukuNotRunning -> R.string.ui_capability_reason_shizuku
    PauseReason.NoCallAudio -> R.string.ui_capability_reason_no_call_audio
    PauseReason.NoSpeechIntoCalls -> R.string.ui_capability_reason_no_speech
    PauseReason.ModelMissing -> R.string.ui_capability_reason_model_missing
    is PauseReason.DependencyPaused -> R.string.ui_capability_reason_dependency
}

@StringRes
private fun fixLabelRes(fix: Fix): Int = when (fix) {
    Fix.BecomeDefaultDialer -> R.string.ui_capability_fix_default_dialer

    is Fix.GrantPermissions -> R.string.ui_capability_fix_permissions

    Fix.StartShizuku -> R.string.ui_capability_fix_shizuku

    Fix.RunAudioTest -> R.string.ui_capability_fix_audio_test

    is Fix.ImportModel -> when (fix.kind) {
        ModelKind.LiveTranscription -> R.string.ui_capability_fix_model_live_transcription
        ModelKind.Transcription -> R.string.ui_capability_fix_model_transcription
        ModelKind.Voice -> R.string.ui_capability_fix_model_voice
        ModelKind.Summary -> R.string.ui_capability_fix_model_summary
        ModelKind.Decision -> R.string.ui_capability_fix_model_decision
    }
}

/** Process-scoped dismissal for the default-phone-app prompt outside Settings. */
object DefaultDialerNoticeState {
    var dismissed by mutableStateOf(false)
}

/**
 * Says why [feature] is paused or not enabled, offers the fix when there is one, and offers the
 * [ordinaryAction] that still works. Draws nothing when [state] is available.
 *
 * Use it for a whole page that is not enabled, and for a section inside a real page; never show
 * sample rows there instead. [onFix] receives the fix as data, and `app` opens the Android screen.
 */
@Composable
fun CapabilityNotice(
    feature: FeatureId,
    state: CapabilityState,
    onFix: (Fix) -> Unit,
    modifier: Modifier = Modifier,
    ordinaryAction: OrdinaryAction? = null,
    allowDismissDefaultDialer: Boolean = true,
) {
    val text = capabilityNoticeText(feature, state) ?: return
    val canDismiss = allowDismissDefaultDialer && text.fix == Fix.BecomeDefaultDialer
    if (canDismiss && DefaultDialerNoticeState.dismissed) return
    val paused = state is CapabilityState.Paused
    val scheme = MaterialTheme.colorScheme
    val call = LocalCallColors.current
    val container = if (paused) call.warnContainer else scheme.secondaryContainer
    val content = if (paused) call.onWarnContainer else scheme.onSecondaryContainer
    val featureName = stringResource(text.feature)
    val reasonFeature = text.reasonFeature?.let { stringResource(it) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(container)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
        ) {
            // Read as one item, and read again when the reason changes while it is on screen.
            Row(
                modifier = Modifier
                    .weight(1f)
                    .announceChanges()
                    .semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    if (paused) Icons.Rounded.PauseCircle else Icons.Rounded.Info,
                    contentDescription = null,
                    tint = content,
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        stringResource(text.title, featureName),
                        color = content,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    )
                    Text(
                        if (reasonFeature == null) {
                            stringResource(text.reason)
                        } else {
                            stringResource(text.reason, reasonFeature)
                        },
                        color = content,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            if (canDismiss) {
                IconButton(onClick = { DefaultDialerNoticeState.dismissed = true }) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.ui_capability_dismiss),
                        tint = content,
                    )
                }
            }
        }
        if (text.fix != null || ordinaryAction != null) {
            // The buttons wrap onto a second line when the words or the font are large.
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val fix = text.fix
                val fixLabel = text.fixLabel
                if (fix != null && fixLabel != null) {
                    Button(onClick = { onFix(fix) }) { Text(stringResource(fixLabel)) }
                }
                if (ordinaryAction != null) {
                    TextButton(
                        onClick = ordinaryAction.onClick,
                        colors = ButtonDefaults.textButtonColors(contentColor = content),
                    ) { Text(stringResource(ordinaryAction.label)) }
                }
            }
        }
    }
}
