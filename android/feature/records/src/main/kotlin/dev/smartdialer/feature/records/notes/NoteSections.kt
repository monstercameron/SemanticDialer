package dev.smartdialer.feature.records.notes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.records.R
import dev.smartdialer.feature.records.common.Footnote
import dev.smartdialer.feature.records.common.Found
import dev.smartdialer.feature.records.common.SectionTitle
import dev.smartdialer.feature.records.common.rememberNow
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.Avatar
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.format.listText
import dev.smartdialer.ui.nav.Destination

internal fun LazyListScope.notesItems(page: NotesPage) {
    item(key = "person") { PersonSection(page) }
    item(key = "summary") { SummarySection(page) }
    item(key = "steps") { NextStepsSection(page) }
    item(key = "note") { YourNotesSection(page) }
    if (page.shown.recordings.isNotEmpty()) {
        item(key = "recordings") {
            Column(sectionSpacing) {
                RecordingList(page)
            }
        }
    }
    item(key = "where") { WhereAndConsentSection(page) }
    if (page.view.editing && page.shown.edited) item(key = "restore-notes") { RestoreButton(page) }
    item(key = "discard") { DiscardSection(page) }
}

internal val sectionSpacing = Modifier.fillMaxWidth().padding(bottom = 16.dp)

@Composable
private fun PersonSection(page: NotesPage) {
    val shown = page.shown
    val saved = shown.notes.call
    val time = page.formats.times.dayAndTime(saved.startedAt, rememberNow())
    val length = page.formats.lengths.clock(saved.duration)
    val person = shown.who.person
    SegmentedGroup {
        ListRow(
            page.name,
            supporting = stringResource(
                if (shown.recorded) {
                    R.string.records_notes_call_meta_both_sides
                } else {
                    R.string.records_meta_pair
                },
                time,
                length,
            ),
            leading = { Avatar(shown.who.avatarName) },
            // There is no page to open for a hidden number.
            onClick = person?.let { { page.navigator.open(Destination.Contact(it)) } },
        )
    }
}

@Composable
private fun SummarySection(page: NotesPage) {
    val colors = MaterialTheme.colorScheme
    val summary = page.shown.notes.summary
    val editing = page.view.editing
    Column(sectionSpacing) {
        SectionTitle(stringResource(R.string.records_summary_title))
        if (summary.isNotEmpty()) {
            Surface(
                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                shape = MaterialTheme.shapes.large,
                color = colors.surfaceBright,
            ) {
                Column(
                    Modifier.padding(horizontal = if (editing) 8.dp else 18.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    summary.forEachIndexed { index, point ->
                        if (editing) {
                            PointField(page, index, point)
                        } else {
                            PointText(page.editor.text(Field.Point(page.call, index), point), page.view.find)
                        }
                    }
                }
            }
        }
        if (editing) {
            AssistChip(
                onClick = { page.editor.addPoint(page.call) },
                label = { Text(stringResource(R.string.records_summary_add)) },
                leadingIcon = {
                    Icon(Icons.Rounded.Add, contentDescription = null, Modifier.size(AssistChipDefaults.IconSize))
                },
            )
        }
        SummarySource(page)
        SummaryGaps(page)
    }
}

/** Says which recordings a made summary cannot cover, for want of their words. */
@Composable
private fun SummaryGaps(page: NotesPage) {
    val unwritten = page.shown.unwritten
    if (unwritten.isEmpty() || page.shown.notes.originalSummary.isEmpty()) return
    val list = listText(unwritten.map(Int::toString), LocalConfiguration.current.locales[0])
    Footnote(pluralStringResource(R.plurals.records_summary_uncovered, unwritten.size, list))
}

@Composable
private fun PointField(page: NotesPage, index: Int, saved: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        NotesField(
            page.editor.text(Field.Point(page.call, index), saved),
            { page.editor.setPoint(page.call, index, it) },
            placeholder = stringResource(R.string.records_summary_point, index + 1),
            modifier = Modifier.weight(1f),
            singleLine = false,
            container = MaterialTheme.colorScheme.surfaceContainerHigh,
        )
        IconButton(onClick = { page.editor.removePoint(page.call, index, saved) }) {
            Icon(
                Icons.Rounded.Close,
                contentDescription = stringResource(R.string.records_summary_remove_description, index + 1),
            )
        }
    }
}

@Composable
private fun PointText(point: String, find: String) {
    Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "•",
            // A bullet is not read out.
            Modifier.clearAndSetSemantics {},
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.bodyLarge,
        )
        Found(point, find, Modifier.weight(1f))
    }
}

/** Where the summary came from, so that it is checked rather than trusted. */
@Composable
private fun SummarySource(page: NotesPage) {
    val sample = page.options.sample
    if (!sample && page.shown.notes.originalSummary.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            Icons.Rounded.AutoAwesome,
            contentDescription = null,
            Modifier.size(16.dp),
            tint = colors.onSurfaceVariant,
        )
        Text(
            stringResource(if (sample) R.string.records_summary_sample else R.string.records_summary_generated),
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
    }
}

@Composable
internal fun RestoreButton(page: NotesPage) {
    ActionButton(
        stringResource(R.string.records_transcript_restore),
        onClick = { page.editor.restore(page.call) },
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp),
        icon = Icons.AutoMirrored.Rounded.Undo,
        size = ActionSize.Medium,
    )
}
