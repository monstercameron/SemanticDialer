// The Discard action of a call's notes: the button, what it asks before deleting, and what it says
// afterwards.

package dev.smartdialer.feature.records.notes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.smartdialer.feature.records.R
import dev.smartdialer.feature.records.common.Footnote
import dev.smartdialer.feature.records.common.StatusLine
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize

/** The button that discards the call's records, after asking. */
@Composable
internal fun DiscardSection(page: NotesPage) {
    var asking by rememberSaveable { mutableStateOf(false) }
    val status by page.model.discardStatus.collectAsStateWithLifecycle()
    val recording = page.shown.recordingInProgress
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        ActionButton(
            stringResource(R.string.records_discard),
            onClick = { asking = true },
            modifier = Modifier.fillMaxWidth(),
            icon = Icons.Rounded.Delete,
            size = ActionSize.Medium,
            enabled = !recording && status != DiscardStatus.Working,
        )
        if (recording) Footnote(stringResource(R.string.records_discard_while_recording))
    }
    if (asking && !recording) {
        ConfirmDiscard(
            page.shown,
            onConfirm = {
                asking = false
                page.model.discard(page.call)
            },
            onDismiss = { asking = false },
        )
    }
}

/** What discarding the records of [shown] deletes, one entry each. */
@Composable
private fun deletedByDiscarding(shown: NotesShown.Call): List<String> = buildList {
    val notes = shown.notes
    val recordings = shown.recordings.size
    if (recordings > 0) add(pluralStringResource(R.plurals.records_discard_recordings, recordings, recordings))
    if (shown.lines.isNotEmpty()) add(stringResource(R.string.records_discard_transcript))
    if (notes.summary.isNotEmpty() || notes.nextSteps.isNotEmpty()) {
        add(stringResource(R.string.records_discard_summary))
    }
    val own = notes.note.isNotEmpty() || notes.timedNotes.isNotEmpty() ||
        notes.highlights.isNotEmpty() || notes.tags.isNotEmpty()
    if (own) add(stringResource(R.string.records_discard_own))
    if (notes.consent.isNotEmpty()) add(stringResource(R.string.records_discard_consent))
    add(stringResource(R.string.records_discard_page))
}

@Composable
private fun ConfirmDiscard(shown: NotesShown.Call, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.records_discard_title)) },
        text = {
            val items = deletedByDiscarding(shown).map { stringResource(R.string.records_discard_item, it) }
            DialogLines(
                listOf(stringResource(R.string.records_discard_deletes)) + items +
                    stringResource(R.string.records_discard_keeps),
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.records_discard_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.records_voicemail_delete_keep)) }
        },
    )
}

/** What became of a discard: a line when everything went, and otherwise what is still there. */
@Composable
internal fun DiscardResult(model: CallNotesViewModel) {
    val status by model.discardStatus.collectAsStateWithLifecycle()
    val report = (status as? DiscardStatus.Done)?.report ?: return
    if (report.complete) {
        StatusLine(
            stringResource(R.string.records_discard_done),
            Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        return
    }
    val deleted = report.deleted.map { stringResource(R.string.records_discard_item, partName(it)) }
    val left = report.left.map { stringResource(R.string.records_discard_item, partName(it)) }
    val deletedTitle = stringResource(R.string.records_discard_partly_deleted)
    val lines = buildList {
        if (deleted.isNotEmpty()) {
            add(deletedTitle)
            addAll(deleted)
        }
        add(stringResource(R.string.records_discard_partly_left))
        addAll(left)
        add(stringResource(R.string.records_discard_partly_history))
    }
    AlertDialog(
        onDismissRequest = model::dismissDiscard,
        title = { Text(stringResource(R.string.records_discard_partly_title)) },
        text = { DialogLines(lines) },
        confirmButton = {
            TextButton(onClick = { model.discard(report.call) }) {
                Text(stringResource(R.string.records_discard_retry))
            }
        },
        dismissButton = {
            TextButton(onClick = model::dismissDiscard) { Text(stringResource(R.string.records_discard_close)) }
        },
    )
}

@Composable
private fun partName(part: DiscardPart): String = when (part) {
    is DiscardPart.Recordings ->
        part.count
            ?.let { pluralStringResource(R.plurals.records_discard_recordings, it, it) }
            ?: stringResource(R.string.records_discard_recordings_unchecked)

    DiscardPart.Transcript -> stringResource(R.string.records_discard_transcript)

    DiscardPart.Notes -> stringResource(R.string.records_discard_notes)
}

/** A dialog's lines, which scroll when large text makes them taller than the dialog. */
@Composable
private fun DialogLines(lines: List<String>) {
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        lines.forEach { Text(it) }
    }
}
