package dev.smartdialer.feature.records.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.smartdialer.feature.records.R
import dev.smartdialer.feature.records.common.SampleLabel
import dev.smartdialer.model.LineId
import kotlinx.coroutines.launch

/** Items above the first transcript line: the header and the section title. */
private const val ITEMS_BEFORE_LINES = 2

/** The lines the search shows. */
@Composable
private fun rememberMatching(page: NotesPage): List<LineId> {
    val find = page.view.find
    val shown = page.shown
    return if (page.view.editing) {
        // While correcting lines, the set stays still so that a line cannot vanish mid-typing.
        remember(shown.id, find, shown.lines.size) {
            matchingLines(shown.lines, find) { page.editor.text(Field.Line(shown.id, it.id), it.shownText) }
        }
    } else {
        remember(shown.lines, find) { matchingLines(shown.lines, find) }
    }
}

/**
 * The line being played. Reading it changes only when playing reaches another line, so a long
 * transcript is not redrawn with every step.
 */
@Composable
private fun rememberCurrentLine(page: NotesPage): State<LineId?> {
    val playback = page.model.playback.collectAsStateWithLifecycle()
    val shown = page.shown
    return remember(shown) {
        derivedStateOf {
            if (shown.playable) shown.lineHeard(playback.value.position)?.id else null
        }
    }
}

/** Phones: notes and transcript are two tabs under the player and search. */
@Composable
internal fun NarrowNotes(page: NotesPage, sticky: Boolean, modifier: Modifier = Modifier) {
    val view = page.view
    val matching = rememberMatching(page)
    val current = rememberCurrentLine(page)
    val list = rememberLazyListState()
    var headerHeight by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    JumpToLine(page, list, enabled = view.tab == NotesTab.Transcript) { if (sticky) headerHeight else 0 }
    LazyColumn(
        modifier.fillMaxWidth(),
        state = list,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 20.dp),
    ) {
        header(sticky) {
            HeaderColumn(Modifier.onSizeChanged { headerHeight = it.height }) {
                SampleLabel(page.options)
                PlayerBlock(page)
                SearchBlock(page, matching.size)
                PrimaryTabRow(selectedTabIndex = view.tab.ordinal) {
                    NotesTab.entries.forEach { tab ->
                        Tab(
                            selected = view.tab == tab,
                            onClick = {
                                if (view.tab != tab) {
                                    view.tab = tab
                                    if (sticky) scope.launch { list.scrollToItem(0) }
                                }
                            },
                            text = {
                                val edited = tab == NotesTab.Transcript && page.shown.edited
                                Text(
                                    stringResource(
                                        if (edited) R.string.records_notes_tab_transcript_edited else tab.label,
                                    ),
                                )
                            },
                        )
                    }
                }
            }
        }
        if (view.tab == NotesTab.Notes) {
            notesItems(page)
        } else {
            transcriptItems(page, matching, current)
        }
    }
}

/** Wide panes: notes on the left, transcript on the right, divided in the middle (at a fold). */
@Composable
internal fun WideNotes(page: NotesPage, sticky: Boolean, modifier: Modifier = Modifier) {
    val matching = rememberMatching(page)
    val current = rememberCurrentLine(page)
    val transcript = rememberLazyListState()
    var headerHeight by remember { mutableIntStateOf(0) }
    JumpToLine(page, transcript, enabled = true) { if (sticky) headerHeight else 0 }
    Row(
        modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        LazyColumn(Modifier.weight(1f).fillMaxHeight(), contentPadding = PaddingValues(bottom = 20.dp)) {
            header(sticky) {
                HeaderColumn {
                    SampleLabel(page.options)
                    PlayerBlock(page)
                }
            }
            notesItems(page)
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxHeight(),
            state = transcript,
            contentPadding = PaddingValues(bottom = 20.dp),
        ) {
            header(sticky) {
                HeaderColumn(Modifier.onSizeChanged { headerHeight = it.height }) {
                    SearchBlock(page, matching.size)
                }
            }
            transcriptItems(page, matching, current)
        }
    }
}

@Composable
private fun HeaderColumn(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .then(modifier)
            .padding(top = 4.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) { content() }
}

private fun LazyListScope.header(sticky: Boolean, content: @Composable () -> Unit) {
    if (sticky) {
        stickyHeader(key = "header") { content() }
    } else {
        item(key = "header") { content() }
    }
}

/** Scrolls to the line asked for, once the full transcript is showing again. */
@Composable
private fun JumpToLine(page: NotesPage, list: LazyListState, enabled: Boolean, covered: () -> Int) {
    val view = page.view
    val target = view.jump
    LaunchedEffect(target, view.query, enabled) {
        if (target != null && enabled && view.query.isBlank()) {
            // Let the unfiltered list and the shorter header be laid out first.
            try {
                withFrameNanos { }
                val rows = transcriptRows(page.shown, page.shown.lines.map { it.id }, searching = false)
                val index = rows.indexOfFirst { it is TranscriptItem.Line && it.line.id == target }
                if (index >= 0) {
                    val item = ITEMS_BEFORE_LINES + index
                    if (page.still) {
                        list.scrollToItem(item, -covered())
                    } else {
                        list.animateScrollToItem(item, -covered())
                    }
                }
            } finally {
                // Also forget the request if a touch interrupts the scroll.
                if (view.jump == target) view.jump = null
            }
        }
    }
}
