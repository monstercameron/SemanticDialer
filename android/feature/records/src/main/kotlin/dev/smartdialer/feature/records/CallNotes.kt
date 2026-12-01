package dev.smartdialer.feature.records

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddComment
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.smartdialer.ui.components.AudioPlayer
import dev.smartdialer.ui.components.DialerTopBar
import dev.smartdialer.ui.components.SearchField
import dev.smartdialer.ui.data.CallRecord
import dev.smartdialer.ui.data.LocalAppState
import dev.smartdialer.ui.data.clock
import dev.smartdialer.ui.nav.Navigator
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Items above the first transcript line: the header and the section title. */
private const val ITEMS_BEFORE_LINES = 2

@Composable
internal fun CallNotesPage(navigator: Navigator, modifier: Modifier = Modifier) {
    val state = LocalAppState.current
    val call = state.calls.byId(state.callId)
    val ui = rememberSaveable(call.id, saver = CallNotesState.Saver) { CallNotesState() }
    SimulatedPlayback(ui.playing, ui.speed) { step -> ui.seek(ui.position + step, call.seconds) }
    val context = LocalContext.current

    BoxWithConstraints(modifier.fillMaxSize()) {
        val wide = maxWidth >= 600.dp
        // In short panes the player scrolls away so the text has room. The keyboard also makes the
        // pane shorter; the layout is held while it is up so the field being typed in stays put.
        val tall = maxHeight >= 560.dp
        val keyboardUp = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        val held = remember { booleanArrayOf(tall) }
        if (!keyboardUp) held[0] = tall
        val sticky = held[0]

        Column(Modifier.fillMaxSize()) {
            DialerTopBar("Call notes", onBack = if (navigator.canGoBack) navigator::back else null) {
                IconButton(
                    onClick = {
                        if (ui.editing) {
                            call.summary.removeAll { it.isBlank() }
                            call.steps.removeAll { it.text.isBlank() }
                        }
                        ui.editing = !ui.editing
                    },
                ) {
                    if (ui.editing) {
                        Icon(Icons.Rounded.Check, contentDescription = "Finish editing")
                    } else {
                        Icon(Icons.Rounded.Edit, contentDescription = "Edit")
                    }
                }
                IconButton(
                    onClick = {
                        val copied = runCatching {
                            val clipboard = checkNotNull(context.getSystemService(ClipboardManager::class.java))
                            clipboard.setPrimaryClip(ClipData.newPlainText("Call notes", asText(call, state.places)))
                        }
                        ui.copyStatus = if (copied.isSuccess) CopyStatus.Copied else CopyStatus.Blocked
                    },
                ) { Icon(Icons.Rounded.IosShare, contentDescription = "Copy notes and transcript") }
            }
            // While correcting lines, keep the set of search results still so a line cannot vanish mid-typing.
            val find = ui.find
            val live = {
                call.lines.indices.filter { find.isEmpty() || call.lineText(it).contains(find, ignoreCase = true) }
            }
            val matching = if (ui.editing) remember(call.id, find) { live() } else live()
            val current by remember(call.id, ui) {
                derivedStateOf { call.lines.indexOfLast { it.atSeconds <= ui.position } }
            }
            if (wide) {
                WideNotes(call, ui, navigator, matching, { current }, sticky, Modifier.weight(1f))
            } else {
                NarrowNotes(call, ui, navigator, matching, { current }, sticky, Modifier.weight(1f))
            }
        }
    }
}

/** Phones: notes and transcript are two tabs under the player and search. */
@Composable
private fun NarrowNotes(
    call: CallRecord,
    ui: CallNotesState,
    navigator: Navigator,
    matching: List<Int>,
    current: () -> Int,
    sticky: Boolean,
    modifier: Modifier = Modifier,
) {
    val list = rememberLazyListState()
    var headerHeight by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    JumpToLine(ui, list, enabled = ui.tab == NotesTab.Transcript) { if (sticky) headerHeight else 0 }
    LazyColumn(
        modifier.fillMaxWidth(),
        state = list,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 20.dp),
    ) {
        header(sticky) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .onSizeChanged { headerHeight = it.height }
                    .padding(top = 4.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PlayerBlock(call, ui)
                SearchBlock(call, ui)
                PrimaryTabRow(selectedTabIndex = ui.tab.ordinal) {
                    NotesTab.entries.forEach { tab ->
                        Tab(
                            selected = ui.tab == tab,
                            onClick = {
                                if (ui.tab != tab) {
                                    ui.tab = tab
                                    if (sticky) scope.launch { list.scrollToItem(0) }
                                }
                            },
                            text = {
                                Text(
                                    if (tab == NotesTab.Transcript &&
                                        call.edited
                                    ) {
                                        "Transcript · edited"
                                    } else {
                                        tab.label
                                    },
                                )
                            },
                        )
                    }
                }
            }
        }
        if (ui.tab == NotesTab.Notes) {
            notesItems(call, ui, navigator)
        } else {
            transcriptItems(call, ui, matching, current)
        }
    }
}

/** Wide panes: notes on the left, transcript on the right, divided in the middle (at a fold). */
@Composable
private fun WideNotes(
    call: CallRecord,
    ui: CallNotesState,
    navigator: Navigator,
    matching: List<Int>,
    current: () -> Int,
    sticky: Boolean,
    modifier: Modifier = Modifier,
) {
    val transcript = rememberLazyListState()
    var headerHeight by remember { mutableIntStateOf(0) }
    JumpToLine(ui, transcript, enabled = true) { if (sticky) headerHeight else 0 }
    Row(
        modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        LazyColumn(Modifier.weight(1f).fillMaxHeight(), contentPadding = PaddingValues(bottom = 20.dp)) {
            header(sticky) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(top = 4.dp, bottom = 8.dp),
                ) { PlayerBlock(call, ui) }
            }
            notesItems(call, ui, navigator)
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxHeight(),
            state = transcript,
            contentPadding = PaddingValues(bottom = 20.dp),
        ) {
            header(sticky) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .onSizeChanged { headerHeight = it.height }
                        .padding(top = 4.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) { SearchBlock(call, ui) }
            }
            transcriptItems(call, ui, matching, current)
        }
    }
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
private fun JumpToLine(ui: CallNotesState, list: LazyListState, enabled: Boolean, covered: () -> Int) {
    val target = ui.jump
    LaunchedEffect(target, ui.query, enabled) {
        if (target != null && enabled && ui.query.isBlank()) {
            // Let the unfiltered list and the shorter header be laid out first.
            try {
                withFrameNanos { }
                list.animateScrollToItem(ITEMS_BEFORE_LINES + target, -covered())
            } finally {
                // Also forget the request if a touch interrupts the scroll.
                if (ui.jump == target) ui.jump = null
            }
        }
    }
}

/** The pretend player, its tools and the form for a note at the current time. */
@Composable
private fun PlayerBlock(call: CallRecord, ui: CallNotesState) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        AudioPlayer(
            playing = ui.playing,
            onPlayPause = { ui.togglePlay(call.seconds) },
            positionSeconds = ui.position,
            durationSeconds = call.seconds,
            onSeek = { ui.seek(it, call.seconds) },
            markers = call.timedNotes.map { it.atSeconds },
        )
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(onClick = { ui.seek(ui.position - 10, call.seconds) }) {
                Icon(Icons.Rounded.Replay10, contentDescription = "Back 10 seconds")
            }
            IconButton(onClick = { ui.seek(ui.position + 10, call.seconds) }) {
                Icon(Icons.Rounded.Forward10, contentDescription = "Forward 10 seconds")
            }
            val speed = ui.speedLabel
            AssistChip(
                onClick = ui::nextSpeed,
                label = { Text(speed) },
                modifier = Modifier.semantics { contentDescription = "Playback speed $speed" },
            )
            Spacer(Modifier.weight(1f))
            val now = ui.position.roundToInt()
            AssistChip(
                onClick = {
                    ui.noteAt = now
                    ui.noteDraft = ""
                },
                label = { Text("Note at ${clock(now)}") },
                leadingIcon = {
                    Icon(
                        Icons.Rounded.AddComment,
                        contentDescription = null,
                        Modifier.size(AssistChipDefaults.IconSize),
                    )
                },
            )
        }
        ui.noteAt?.let { at -> NoteForm(call, ui, at) }
    }
}

@Composable
private fun NoteForm(call: CallRecord, ui: CallNotesState, at: Int) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(at) { focus.requestFocus() }
    val save = {
        if (ui.noteDraft.isNotBlank()) call.addTimedNote(at, ui.noteDraft.trim())
        ui.noteAt = null
        ui.noteDraft = ""
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        NotesField(
            ui.noteDraft,
            { ui.noteDraft = it },
            placeholder = "Note at ${clock(at)}",
            modifier = Modifier.weight(1f).focusRequester(focus),
            onDone = save,
        )
        Spacer(Modifier.width(6.dp))
        FilledIconButton(onClick = save, Modifier.size(48.dp)) {
            Icon(Icons.Rounded.Check, contentDescription = "Save note")
        }
    }
}

/** Search in this call, how many places match, and what happened after copying. */
@Composable
private fun SearchBlock(call: CallRecord, ui: CallNotesState) {
    val places = LocalAppState.current.places
    SearchField(ui.query, { ui.query = it }, "Search this call", Modifier.fillMaxWidth())
    val find = ui.find
    if (find.isNotEmpty()) {
        val inTranscript = call.lines.indices.count { call.lineText(it).contains(find, ignoreCase = true) }
        StatusLine("$inTranscript in the transcript · ${call.matchesInNotes(find)} in notes")
    }
    when (ui.copyStatus) {
        CopyStatus.None -> Unit

        CopyStatus.Copied -> StatusLine("Copied the notes and transcript.")

        CopyStatus.Blocked -> {
            StatusLine("Copy was blocked. Select the text below.")
            NotesField(
                asText(call, places),
                {},
                placeholder = "Notes and transcript",
                modifier = Modifier.fillMaxWidth().heightIn(max = 160.dp),
                singleLine = false,
                readOnly = true,
            )
        }
    }
}

@Composable
private fun StatusLine(text: String) {
    Text(
        text,
        Modifier.padding(horizontal = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
