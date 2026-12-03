package dev.smartdialer.feature.records.notes

import android.content.res.Resources
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import dev.smartdialer.feature.records.LocalSealedAudio
import dev.smartdialer.feature.records.R
import dev.smartdialer.feature.records.common.saveAudioToDownloads
import dev.smartdialer.model.ConsentRecord
import dev.smartdialer.model.Speaker
import dev.smartdialer.ui.format.listText
import dev.smartdialer.ui.nav.LocalTimeSource
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** The buttons of the top bar: search, edit, and copy or share. */
@Composable
internal fun NotesActions(page: NotesPage) {
    val view = page.view
    val searching = view.searchOpen || view.query.isNotEmpty()
    IconButton(
        onClick = {
            if (searching) {
                view.query = ""
                view.searchOpen = false
            } else {
                view.searchOpen = true
            }
        },
    ) {
        Icon(
            if (searching) Icons.Rounded.Close else Icons.Rounded.Search,
            contentDescription = stringResource(R.string.records_notes_search),
        )
    }
    IconButton(
        onClick = {
            if (view.editing) page.editor.finishEditing(page.shown)
            view.editing = !view.editing
        },
    ) {
        Icon(
            if (view.editing) Icons.Rounded.Check else Icons.Rounded.Edit,
            contentDescription = stringResource(
                if (view.editing) {
                    R.string.records_notes_finish_description
                } else {
                    R.string.records_notes_edit_description
                },
            ),
        )
    }
    if (page.shown.recordings.isNotEmpty()) {
        DownloadRecordingButton(page)
    }
    ShareMenu(page)
}

@Composable
private fun DownloadRecordingButton(page: NotesPage) {
    val context = LocalContext.current
    val sealed = LocalSealedAudio.current
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    val savedText = stringResource(R.string.records_saved_to_downloads)
    val failedText = stringResource(R.string.records_save_to_downloads_failed)
    IconButton(
        onClick = {
            if (saving) return@IconButton
            saving = true
            val recordings = page.shown.recordings
            scope.launch {
                try {
                    var okCount = 0
                    recordings.forEachIndexed { index, rec ->
                        val suffix = if (recordings.size > 1) "_part${index + 1}" else ""
                        val saved = saveAudioToDownloads(
                            context = context,
                            audio = rec.audio,
                            sealed = sealed,
                            baseName = "recording_${page.name}$suffix",
                            timestamp = rec.startedAt,
                        )
                        if (saved != null) okCount++
                    }
                    Toast.makeText(
                        context,
                        if (okCount > 0) savedText else failedText,
                        Toast.LENGTH_SHORT,
                    ).show()
                } finally {
                    saving = false
                }
            }
        },
        enabled = !saving,
    ) {
        Icon(
            Icons.Rounded.Download,
            contentDescription = stringResource(R.string.records_save_to_downloads_description),
        )
    }
}

@Composable
private fun ShareMenu(page: NotesPage) {
    var open by remember { mutableStateOf(false) }
    val export = rememberExport(page)
    val label = stringResource(R.string.records_notes_title)
    Box {
        IconButton(onClick = { open = true }) {
            Icon(
                Icons.Rounded.IosShare,
                contentDescription = stringResource(R.string.records_notes_share_menu_description),
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.records_notes_copy)) },
                leadingIcon = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
                onClick = {
                    open = false
                    page.model.copyMade(label, export)
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.records_notes_share)) },
                leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) },
                onClick = {
                    open = false
                    page.model.shareMade(label, export)
                },
            )
        }
    }
}

/** Makes the text to copy or share, only when asked for: a long transcript takes a while. */
@Composable
private fun rememberExport(page: NotesPage): () -> String {
    val resources = LocalResources.current
    val locale = LocalConfiguration.current.locales[0]
    val zone = LocalTimeSource.current.zone()
    val speakers = Speaker.entries.associateWith { speakerName(it, page.shown) }
    return {
        val saved = page.shown.notes.call
        // A full date: "Today" would be wrong by the time the copy is read.
        val date = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
            .withLocale(locale)
            .format(saved.startedAt.atZone(zone))
        val time = page.formats.lengths::clock
        val whenAndLength = resources.getString(R.string.records_meta_pair, date, time(saved.duration))
        exportText(page.shown, exportWords(resources, page.name, whenAndLength, time, speakers::getValue))
    }
}

private fun exportWords(
    resources: Resources,
    name: String,
    whenAndLength: String,
    time: (Duration) -> String,
    speaker: (Speaker) -> String,
) = ExportWords(
    title = resources.getString(R.string.records_export_title, name),
    whenAndLength = whenAndLength,
    summary = resources.getString(R.string.records_export_summary),
    steps = resources.getString(R.string.records_export_steps),
    notes = resources.getString(R.string.records_export_notes),
    timed = resources.getString(R.string.records_export_timed),
    where = resources.getString(R.string.records_export_where),
    transcript = resources.getString(R.string.records_export_transcript),
    place = { resources.getString(R.string.records_export_place, it) },
    tags = { resources.getString(R.string.records_export_tags, listText(it, resources.configuration.locales[0])) },
    consent = { record: ConsentRecord ->
        resources.getString(
            R.string.records_export_consent,
            resources.getString(consentText(record)),
            time(record.at),
        )
    },
    timedNote = { at, text -> resources.getString(R.string.records_export_timed_note, time(at), text) },
    line = { at, who, text -> resources.getString(R.string.records_export_line, time(at), speaker(who), text) },
    recording = { number, from, to ->
        if (to == null) {
            resources.getString(R.string.records_export_recording_open, number, time(from))
        } else {
            resources.getString(R.string.records_export_recording, number, time(from), time(to))
        }
    },
    noAudio = resources.getString(R.string.records_export_no_audio),
    noLines = resources.getString(R.string.records_transcript_recording_empty),
)
