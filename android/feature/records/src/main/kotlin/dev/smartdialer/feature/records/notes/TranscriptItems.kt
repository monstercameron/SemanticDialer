package dev.smartdialer.feature.records.notes

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.feature.records.R
import dev.smartdialer.feature.records.common.FeatureNotice
import dev.smartdialer.feature.records.common.Footnote
import dev.smartdialer.feature.records.common.SectionTitle
import dev.smartdialer.model.LineId
import dev.smartdialer.ui.nav.Page

/**
 * The transcript: only the lines in [matching], each drawn when it scrolls into view. [current] is
 * the line being played.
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
    // Looked up by id, so that a held set of search results shows each line as it is now.
    val lines = if (page.view.find.isEmpty() && matching.size == shown.lines.size) {
        shown.lines
    } else {
        val byId = shown.lines.associateBy { it.id }
        matching.mapNotNull(byId::get)
    }
    itemsIndexed(lines, key = { _, line -> "line-" + line.id.value }) { index, line ->
        // Only the two lines that change need to redraw as playback moves on.
        val now by remember(line.id, current) { derivedStateOf { current.value == line.id } }
        TranscriptRow(page, line, now, index, lines.size)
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
    } else if (page.view.find.isNotEmpty() && lines.isEmpty()) {
        item(key = "no-match") { Footnote(stringResource(R.string.records_transcript_no_match)) }
    }
    if (page.view.editing && shown.edited) item(key = "restore-transcript") { RestoreButton(page) }
}
