package dev.smartdialer.feature.records.notes

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.feature.records.R
import dev.smartdialer.feature.records.common.FeatureNotice
import dev.smartdialer.feature.records.common.Footnote
import dev.smartdialer.feature.records.common.SectionTitle
import dev.smartdialer.model.LineId
import dev.smartdialer.ui.nav.Page
import java.time.Duration

/**
 * The transcript: only the lines in [matching], each drawn when it scrolls into view, under a
 * heading for each recording when the call's sound is divided among several. [current] is the line
 * being played.
 */
internal fun LazyListScope.transcriptItems(page: NotesPage, matching: List<LineId>, current: State<LineId?>) {
    val shown = page.shown
    item(key = "transcript-title") {
        SectionTitle(
            stringResource(
                if (shown.edited) R.string.records_transcript_title_edited else R.string.records_transcript_title,
            ),
        )
    }
    val rows = transcriptRows(shown, matching, searching = page.view.find.isNotEmpty())
    items(rows, key = { it.key }) { row ->
        when (row) {
            is TranscriptItem.Heading -> RecordingHeading(page, row.section)

            is TranscriptItem.Silent -> Footnote(stringResource(R.string.records_transcript_recording_empty))

            is TranscriptItem.Line -> {
                // Only the two lines that change need to redraw as playback moves on.
                val now by remember(row.line.id, current) { derivedStateOf { current.value == row.line.id } }
                TranscriptRow(page, row.line, now, row.index, row.count)
            }
        }
    }
    if (shown.lines.isEmpty()) {
        item(key = "no-transcript") {
            val state = page.capability.transcripts
            if (state != CapabilityState.Available) {
                FeatureNotice(FeatureId.Transcripts, state, Page.CallNotes, page.navigator, page.options)
            }
            // A feature that is switched off has no transcript to call missing.
            if (state != CapabilityState.NotEnabled) Footnote(stringResource(R.string.records_transcript_none))
        }
    } else if (page.view.find.isNotEmpty() && rows.isEmpty()) {
        item(key = "no-match") { Footnote(stringResource(R.string.records_transcript_no_match)) }
    }
    if (page.view.editing && shown.edited) item(key = "restore-transcript") { RestoreButton(page) }
}

/** Where the lines under it were recorded, or that no sound of them is saved. */
@Composable
private fun RecordingHeading(page: NotesPage, section: TranscriptSection) {
    @Composable
    fun words(time: (Duration) -> String): String {
        val number = section.number
        val from = section.from
        val to = section.to
        return when {
            number == null || from == null -> stringResource(R.string.records_transcript_no_audio)
            to == null -> stringResource(R.string.records_recording_span_open, number, time(from))
            else -> stringResource(R.string.records_recording_span, number, time(from), time(to))
        }
    }
    val spoken = words(page.formats.lengths::spoken)
    SectionTitle(words(page.formats.lengths::clock), Modifier.semantics { contentDescription = spoken })
}
