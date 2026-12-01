package dev.smartdialer.feature.records.notes

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.records.R
import dev.smartdialer.feature.records.common.Found
import dev.smartdialer.feature.records.common.SectionTitle
import dev.smartdialer.feature.records.common.segmentShape
import java.time.Duration

/** Typed notes, then notes pinned to a time and highlighted lines. */
@Composable
internal fun YourNotesSection(page: NotesPage) {
    val notes = page.shown.notes
    val highlighted = page.shown.lines.filter { it.id in notes.highlights }
    val count = notes.timedNotes.size + highlighted.size
    Column(sectionSpacing) {
        SectionTitle(stringResource(R.string.records_yours_title))
        NotesField(
            page.editor.text(Field.Note(page.call), notes.note),
            { page.editor.setNote(page.call, it) },
            placeholder = stringResource(R.string.records_yours_placeholder),
            modifier = Modifier.fillMaxWidth(),
            singleLine = false,
            minLines = 3,
        )
        if (count == 0) return@Column
        Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            notes.timedNotes.forEachIndexed { index, note ->
                Moment(
                    page,
                    at = note.at,
                    index = index,
                    count = count,
                    onClick = if (page.shown.canPlay(note.at)) ({ page.model.playFrom(note.at) }) else null,
                    text = { Found(note.text, page.view.find) },
                ) {
                    IconButton(onClick = { page.editor.removeTimedNote(page.call, note) }) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.records_yours_delete_description, note.text),
                        )
                    }
                }
            }
            highlighted.forEachIndexed { index, line ->
                Moment(
                    page,
                    at = line.at,
                    index = notes.timedNotes.size + index,
                    count = count,
                    onClick = {
                        page.model.playFrom(line.at)
                        page.view.showLine(line.id)
                    },
                    // A highlighted line is still found in the transcript when its sound is gone.
                    action = if (page.shown.canPlay(line.at)) {
                        R.string.records_yours_play_action
                    } else {
                        R.string.records_yours_show_action
                    },
                    text = {
                        Text(
                            stringResource(R.string.records_yours_quote, line.shownText),
                            style = MaterialTheme.typography.bodyLarge,
                            fontStyle = FontStyle.Italic,
                        )
                    },
                ) {
                    IconButton(onClick = { page.editor.setHighlight(page.call, line.id, false) }) {
                        Icon(
                            Icons.Rounded.Star,
                            contentDescription = stringResource(R.string.records_transcript_unhighlight_description),
                            tint = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                }
            }
        }
    }
}

/** One moment of the call: its time, what is kept about it, and a button to remove it. */
@Composable
private fun Moment(
    page: NotesPage,
    at: Duration,
    index: Int,
    count: Int,
    onClick: (() -> Unit)?,
    text: @Composable () -> Unit,
    @StringRes action: Int = R.string.records_yours_play_action,
    remove: @Composable () -> Unit,
) {
    val time = page.formats.lengths.clock(at)
    val spoken = page.formats.lengths.spoken(at)
    val label = stringResource(action, spoken)
    Surface(
        Modifier.fillMaxWidth(),
        shape = segmentShape(index, count),
        color = MaterialTheme.colorScheme.surfaceBright,
    ) {
        Row(Modifier.padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val press = if (onClick == null) {
                Modifier.semantics(mergeDescendants = true) {}
            } else {
                Modifier.clickable(onClickLabel = label, role = Role.Button, onClick = onClick)
            }
            Row(
                Modifier
                    .weight(1f)
                    .then(press)
                    .heightIn(min = 52.dp)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    time,
                    Modifier.padding(top = 4.dp).semantics { contentDescription = spoken },
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Box(Modifier.weight(1f)) { text() }
            }
            remove()
        }
    }
}
