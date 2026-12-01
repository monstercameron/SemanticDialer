// The recordings of one call: which one plays, and deleting one.

package dev.smartdialer.feature.records.notes

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import dev.smartdialer.feature.records.R
import dev.smartdialer.model.Recording
import dev.smartdialer.model.RecordingId
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup

/** A recording still being made cannot be deleted: its length is written when it ends. */
private val Recording.finished: Boolean get() = complete || !duration.isZero

@Composable
internal fun RecordingList(page: NotesPage) {
    val shown = page.shown
    if (shown.recordings.isEmpty()) return
    var asked by rememberSaveable { mutableStateOf<String?>(null) }
    val several = shown.recordings.size > 1
    SegmentedGroup {
        shown.recordings.forEachIndexed { index, audio ->
            val start = page.formats.lengths.clock(shown.startOf(audio))
            val length = page.formats.lengths.clock(audio.duration)
            val delete = stringResource(R.string.records_recording_delete_description, index + 1)
            ListRow(
                title = stringResource(R.string.records_recording_title, index + 1, length),
                supporting = stringResource(R.string.records_recording_from, start),
                icon = if (several && audio.id == shown.recording?.id) {
                    Icons.Rounded.PlayArrow
                } else {
                    Icons.Rounded.GraphicEq
                },
                onClick = if (several) ({ page.model.play(audio.id) }) else null,
                trailing = if (audio.finished) {
                    {
                        IconButton(onClick = { asked = audio.id.value }) {
                            Icon(Icons.Rounded.Delete, contentDescription = delete)
                        }
                    }
                } else {
                    null
                },
            )
        }
    }
    val doomed = asked?.takeIf { id -> shown.recordings.any { it.id.value == id } } ?: return
    ConfirmRecordingDelete(
        last = !several,
        onConfirm = {
            asked = null
            page.model.deleteRecording(RecordingId(doomed))
        },
        onDismiss = { asked = null },
    )
}

@Composable
private fun ConfirmRecordingDelete(last: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.records_recording_delete_title)) },
        text = {
            Text(
                stringResource(
                    if (last) R.string.records_recording_delete_last else R.string.records_recording_delete_one,
                ),
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.records_message_delete_description)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.records_voicemail_delete_keep)) }
        },
    )
}
