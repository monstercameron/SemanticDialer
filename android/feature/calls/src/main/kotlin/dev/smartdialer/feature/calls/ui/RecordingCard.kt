package dev.smartdialer.feature.calls.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.smartdialer.designsystem.LocalCallColors
import dev.smartdialer.domain.recording.ConsentReason
import dev.smartdialer.domain.recording.RECORDING_NOTICE
import dev.smartdialer.feature.calls.R
import dev.smartdialer.feature.calls.recording.RecordingPause
import dev.smartdialer.feature.calls.recording.RecordingUi
import dev.smartdialer.model.RegionCode
import dev.smartdialer.ui.a11y.announceChanges
import dev.smartdialer.ui.format.isolate
import dev.smartdialer.ui.format.regionNameOrNull

/** What recording is doing on this call. There is nothing to confirm: the app gives the notice itself. */
@Composable
internal fun RecordingCard(
    recording: RecordingUi,
    size: CallSize,
    onRules: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val warn = LocalCallColors.current
    val off = stringResource(R.string.calls_recording_off_title)

    @Composable
    fun card(
        title: String,
        detail: String,
        icon: ImageVector? = Icons.Rounded.MicOff,
        color: Color = colors.surfaceBright,
        content: Color = colors.onSurface,
        // Changes are said by CallAnnouncements, which stays when this card moves or goes.
        announce: Boolean = false,
    ) = StatusCard(title, detail, size, modifier, icon, color, content, announce) { onRules?.let { RulesButton(it) } }
    when (recording) {
        RecordingUi.Unavailable -> card(
            stringResource(R.string.calls_recording_unavailable_title),
            stringResource(R.string.calls_recording_unavailable_detail),
        )

        RecordingUi.Off -> card(off, stringResource(R.string.calls_recording_off_detail))

        RecordingUi.Waiting -> card(off, stringResource(R.string.calls_recording_waiting_detail))

        RecordingUi.Telling -> card(
            stringResource(R.string.calls_recording_telling_title),
            if (size.tight) {
                stringResource(R.string.calls_recording_telling_short)
            } else {
                stringResource(R.string.calls_recording_telling_detail, RECORDING_NOTICE)
            },
            icon = Icons.Rounded.Campaign,
            color = warn.warnContainer,
            content = warn.onWarnContainer,
        )

        is RecordingUi.On -> card(
            stringResource(R.string.calls_recording_on_title),
            stringResource(
                if (recording.noticeGiven) {
                    R.string.calls_recording_on_notice
                } else {
                    R.string.calls_recording_on_no_notice
                },
            ),
            icon = null,
            color = colors.errorContainer,
            content = colors.onErrorContainer,
        )

        is RecordingUi.Blocked -> card(off, reasonText(recording.reason))

        is RecordingUi.Paused -> card(
            stringResource(R.string.calls_recording_unavailable_title),
            pauseText(recording.why),
        )

        is RecordingUi.CutShort -> card(
            stringResource(R.string.calls_recording_stopped_title),
            pauseText(recording.why),
        )

        RecordingUi.NoticeFailed -> card(off, stringResource(R.string.calls_recording_failed_detail))

        is RecordingUi.Stopped -> if (recording.hadRecorded) {
            card(
                stringResource(R.string.calls_recording_stopped_title),
                stringResource(R.string.calls_recording_off_detail),
                icon = Icons.Rounded.PauseCircle,
            )
        } else {
            card(off, stringResource(R.string.calls_recording_stopped_early))
        }
    }
}

/** Why recording cannot be used on this phone now, or stopped by itself. */
@Composable
internal fun pauseText(why: RecordingPause): String = stringResource(
    when (why) {
        RecordingPause.SavedData -> R.string.calls_recording_pause_saved_data
        RecordingPause.ShizukuNotRunning -> R.string.calls_recording_pause_shizuku
        RecordingPause.ShizukuNotAllowed -> R.string.calls_recording_pause_shizuku_allow
        RecordingPause.NotTested -> R.string.calls_recording_pause_not_tested
        RecordingPause.OutputNotTested -> R.string.calls_recording_pause_output
        RecordingPause.Testing -> R.string.calls_recording_pause_testing
        RecordingPause.CaptureFailed -> R.string.calls_recording_pause_capture
        RecordingPause.StorageFailed -> R.string.calls_recording_pause_storage
    },
)

/** Why the rules do not allow recording. */
@Composable
internal fun reasonText(reason: ConsentReason): String = when (reason) {
    ConsentReason.EveryoneOneParty -> stringResource(R.string.calls_recording_why_one_party)

    ConsentReason.SomeoneUnknown -> stringResource(R.string.calls_recording_why_unknown)

    ConsentReason.SomeoneNeedsEveryone -> stringResource(R.string.calls_recording_why_everyone)

    ConsentReason.SomeoneOneParty -> stringResource(R.string.calls_recording_why_some_one_party)

    ConsentReason.EmergencyCall -> stringResource(R.string.calls_recording_why_emergency)

    ConsentReason.Unreadable -> stringResource(R.string.calls_recording_why_unreadable)

    ConsentReason.CannotSpeakNotice -> stringResource(R.string.calls_recording_why_cannot_speak)

    is ConsentReason.NeverRecordPlace ->
        stringResource(R.string.calls_recording_why_place, isolate(reason.place.name))

    is ConsentReason.RecordingOffRegion ->
        stringResource(R.string.calls_recording_why_region, isolate(regionName(reason.region)))
}

/** The region's name in the app's language, or its code when the rules table has no such region. */
@Composable
internal fun regionName(code: RegionCode): String = regionNameOrNull(code) ?: code.value

/**
 * One card about recording: a dot while recording, otherwise [icon]. With [announce] a screen reader
 * hears it again when it changes.
 */
@Composable
internal fun StatusCard(
    title: String,
    detail: String,
    size: CallSize,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    color: Color = MaterialTheme.colorScheme.surfaceBright,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    announce: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = color, contentColor = contentColor) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = if (size.tight) 0.dp else 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null)
            } else {
                Box(Modifier.size(10.dp).background(contentColor, CircleShape))
            }
            val words = Modifier.weight(1f).padding(vertical = 6.dp)
            Column((if (announce) words.announceChanges() else words).semantics(true) {}) {
                Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Text(detail, style = MaterialTheme.typography.bodySmall)
            }
            trailing?.invoke()
        }
    }
}

@Composable
private fun RulesButton(onClick: () -> Unit) {
    val description = stringResource(R.string.calls_recording_rules_description)
    IconButton(onClick) { Icon(Icons.Rounded.Info, contentDescription = description) }
}
