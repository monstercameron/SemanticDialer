package dev.smartdialer.feature.everyday

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Voicemail
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.smartdialer.ui.format.CountOf
import dev.smartdialer.ui.format.DurationFormat
import dev.smartdialer.ui.format.countText
import dev.smartdialer.ui.format.isolate
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.PaneRole

/** One row of a person's history. A row with notes or a message opens them. */
@Composable
internal fun HistoryRowView(row: HistoryRow, navigator: Navigator, times: Times, lengths: DurationFormat) {
    val chevron: @Composable () -> Unit = {
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null)
    }
    when (row) {
        is HistoryRow.Calls -> {
            val kind = stringResource(row.kind.title)
            val whenText = times.inList(row.at)
            val target = row.notes?.let { Destination.CallNotes(it) }
                ?: row.message?.let { Destination.Message(it.id) }
            CallRow(
                title = if (row.count > 1) {
                    stringResource(
                        R.string.everyday_history_calls,
                        kind,
                        whenText,
                        countText(CountOf.Calls, row.count),
                    )
                } else {
                    stringResource(R.string.everyday_history_call, kind, whenText)
                },
                detail = when {
                    row.recording != null -> recordingDetail(row.recording, lengths)
                    row.message != null -> stringResource(R.string.everyday_history_left_message)
                    else -> stringResource(R.string.everyday_history_no_recording)
                },
                icon = row.kind.icon,
                iconLabel = kind,
                iconTint = row.kind.iconColor(),
                alert = row.kind == dev.smartdialer.model.CallKind.Missed ||
                    row.kind == dev.smartdialer.model.CallKind.Blocked,
                place = row.place,
                onClick = target?.let { { navigator.open(it) } },
                trailing = if (target == null) null else chevron,
            )
        }

        is HistoryRow.OnlyRecording -> CallRow(
            title = stringResource(R.string.everyday_history_recording, times.dayAndTime(row.at)),
            detail = recordingDetail(row.recording, lengths),
            icon = Icons.Rounded.GraphicEq,
            iconLabel = stringResource(R.string.everyday_history_recording_description),
            place = row.place,
            onClick = { navigator.open(Destination.CallNotes(row.recording.call)) },
            trailing = chevron,
        )

        is HistoryRow.Message -> {
            val length = lengths.clock(row.message.duration)
            CallRow(
                // The heading names a recent day, so the title tells the length; else it dates the row.
                title = stringResource(
                    R.string.everyday_history_message,
                    if (times.isOlder(row.at)) times.inList(row.at) else length,
                ),
                detail = row.message.transcript
                    ?.let { stringResource(R.string.everyday_history_quote, isolate(it)) }
                    ?: length,
                icon = Icons.Rounded.Voicemail,
                iconLabel = stringResource(R.string.everyday_history_message_description),
                onClick = { navigator.open(Destination.Message(row.message.id)) },
                trailing = chevron,
            )
        }
    }
}

@Composable
private fun recordingDetail(recording: RecordingNote, lengths: DurationFormat): String {
    val length = lengths.short(recording.length)
    val words = if (recording.summary) {
        R.string.everyday_history_with_summary
    } else {
        R.string.everyday_history_with_recording
    }
    return stringResource(words, length)
}
