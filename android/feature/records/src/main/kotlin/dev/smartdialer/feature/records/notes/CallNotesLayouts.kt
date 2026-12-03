package dev.smartdialer.feature.records.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.smartdialer.feature.records.LocalCallWork
import dev.smartdialer.feature.records.R
import dev.smartdialer.feature.records.common.SampleLabel
import dev.smartdialer.model.LineId
import kotlinx.coroutines.launch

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

/**
 * Phones: slim tab bar at top, full-height scrollable Notes/Transcript in the middle, and a
 * compact docked audio player at the bottom so ~80% of the screen scrolls freely.
 */
@Composable
internal fun NarrowNotes(page: NotesPage, sticky: Boolean, modifier: Modifier = Modifier) {
    val view = page.view
    val matching = rememberMatching(page)
    val current = rememberCurrentLine(page)
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val work = LocalCallWork.current
    val showSearch = view.searchOpen || view.query.isNotEmpty()
    val itemsBefore = 1 + (if (work != null) 1 else 0) + (if (page.options.sample) 1 else 0)
    JumpToLine(page, list, enabled = view.tab == NotesTab.Transcript, itemsBefore = itemsBefore)
    Column(modifier.fillMaxWidth()) {
        PrimaryTabRow(
            selectedTabIndex = view.tab.ordinal,
            modifier = Modifier.zIndex(1f),
        ) {
            NotesTab.entries.forEach { tab ->
                Tab(
                    selected = view.tab == tab,
                    onClick = {
                        if (view.tab != tab) {
                            view.tab = tab
                            scope.launch { list.scrollToItem(0) }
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
        if (showSearch) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .zIndex(1f)
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SearchBlock(page, matching.size)
            }
        }
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f),
            state = list,
            contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 20.dp),
        ) {
            if (page.options.sample) item(key = "sample") { SampleLabel(page.options) }
            if (work != null) item(key = "call-work") { work(page.call) }
            if (view.tab == NotesTab.Notes) {
                notesItems(page)
            } else {
                transcriptItems(page, matching, current)
            }
        }
        DockedPlayerBar(page)
    }
}

/** Wide panes: notes on the left, transcript on the right, divided in the middle (at a fold). */
@Composable
internal fun WideNotes(page: NotesPage, sticky: Boolean, modifier: Modifier = Modifier) {
    val matching = rememberMatching(page)
    val current = rememberCurrentLine(page)
    val transcript = rememberLazyListState()
    JumpToLine(page, transcript, enabled = true, itemsBefore = itemsBeforeLines(sticky))
    Row(
        modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Column(Modifier.weight(1f).fillMaxHeight()) {
            val head: @Composable () -> Unit = {
                HeaderColumn {
                    SampleLabel(page.options)
                    PlayerBlock(page)
                }
            }
            if (sticky) head()
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 20.dp)) {
                if (!sticky) item(key = "header") { head() }
                notesItems(page)
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
            val head: @Composable () -> Unit = { HeaderColumn { SearchBlock(page, matching.size) } }
            if (sticky) head()
            LazyColumn(Modifier.weight(1f), state = transcript, contentPadding = PaddingValues(bottom = 20.dp)) {
                if (!sticky) item(key = "header") { head() }
                transcriptItems(page, matching, current)
            }
        }
    }
}

/**
 * The header of a pane that is kept in view sits above its list rather than over it. Drawn over
 * the list, it would hide lines that are still in the list; accessibility checks then see those
 * lines as slivers of a few dp, and a screen reader could land on a line nobody can see.
 */
@Composable
private fun HeaderColumn(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            // Above the list, so that a line scrolled up behind it is not taken to cover its buttons.
            .zIndex(1f)
            .background(MaterialTheme.colorScheme.surface)
            .padding(top = 4.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) { content() }
}

/** Items above the first transcript line: the header (unless it is kept above the list) and the title. */
private fun itemsBeforeLines(sticky: Boolean) = if (sticky) 1 else 2

/** Scrolls to the line asked for, once the full transcript is showing again. */
@Composable
private fun JumpToLine(page: NotesPage, list: LazyListState, enabled: Boolean, itemsBefore: Int) {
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
                    val item = itemsBefore + index
                    if (page.still) {
                        list.scrollToItem(item)
                    } else {
                        list.animateScrollToItem(item)
                    }
                }
            } finally {
                // Also forget the request if a touch interrupts the scroll.
                if (view.jump == target) view.jump = null
            }
        }
    }
}
