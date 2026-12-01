package dev.smartdialer.feature.settings.rule

import android.text.format.DateFormat
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import dev.smartdialer.feature.settings.R
import dev.smartdialer.feature.settings.blocking.clockText
import dev.smartdialer.feature.settings.common.Chevron
import dev.smartdialer.feature.settings.common.Footnote
import dev.smartdialer.feature.settings.common.SettingsDialog
import dev.smartdialer.ui.a11y.announceChanges
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import java.time.LocalTime

private enum class Edge { From, To }

/** The two times of a rule with its own hours. */
@Composable
internal fun CustomHours(draft: RuleDraft, sameTimes: Boolean, onChange: ((RuleDraft) -> RuleDraft) -> Unit) {
    var editing by rememberSaveable { mutableStateOf<Edge?>(null) }
    SegmentedGroup {
        ListRow(
            stringResource(R.string.settings_rule_from),
            supporting = clockText(draft.from),
            icon = Icons.Rounded.Schedule,
            trailing = { Chevron() },
            onClick = { editing = Edge.From },
        )
        ListRow(
            stringResource(R.string.settings_rule_to),
            supporting = clockText(draft.to),
            icon = Icons.Rounded.Schedule,
            trailing = { Chevron() },
            onClick = { editing = Edge.To },
        )
    }
    if (sameTimes) Footnote(stringResource(R.string.settings_rule_same_times), Modifier.announceChanges())

    when (editing) {
        Edge.From -> TimeDialog(stringResource(R.string.settings_rule_from), draft.from, { editing = null }) { time ->
            onChange { it.copy(from = time) }
        }

        Edge.To -> TimeDialog(stringResource(R.string.settings_rule_to), draft.to, { editing = null }) { time ->
            onChange { it.copy(to = time) }
        }

        null -> Unit
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(title: String, time: LocalTime, onDismiss: () -> Unit, onPick: (LocalTime) -> Unit) {
    val use24Hour = DateFormat.is24HourFormat(LocalContext.current)
    val picker = rememberTimePickerState(time.hour, time.minute, use24Hour)
    SettingsDialog(
        title,
        onDismiss = onDismiss,
        onConfirm = {
            onPick(LocalTime.of(picker.hour, picker.minute))
            onDismiss()
        },
        dismissLabel = stringResource(R.string.settings_cancel_action),
    ) {
        TimeInput(picker)
    }
}
