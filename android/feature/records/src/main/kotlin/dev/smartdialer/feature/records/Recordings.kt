package dev.smartdialer.feature.records

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.smartdialer.ui.components.Avatar
import dev.smartdialer.ui.components.DialerTopBar
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SearchField
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.data.CallRecord
import dev.smartdialer.ui.data.LocalAppState
import dev.smartdialer.ui.data.PlaceStore
import dev.smartdialer.ui.data.clock
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

private class SearchResult(val call: CallRecord, val hit: String?)

/** Everything the search looks through, in the order a match is shown. */
private fun searchableTexts(call: CallRecord, places: PlaceStore): List<String> = buildList {
    add(call.name)
    addAll(call.summary)
    call.steps.forEach { add(it.text) }
    add(call.note)
    call.timedNotes.forEach { add(it.text) }
    call.lines.indices.forEach { add(call.lineText(it)) }
    if (places.tagging) {
        addAll(call.tags)
        places.byId(call.placeId)?.let { add(it.name) }
    }
}

/** The part of a long text around the first match, so the match stays in view. */
private fun snippet(text: String, query: String): String {
    val flat = text.replace('\n', ' ')
    val at = flat.indexOf(query, ignoreCase = true)
    return if (at > 40) "…" + flat.substring(at - 30) else flat
}

@Composable
internal fun RecordingsPage(navigator: Navigator, modifier: Modifier = Modifier) {
    val state = LocalAppState.current
    var query by rememberSaveable { mutableStateOf("") }
    Column(modifier.fillMaxSize()) {
        DialerTopBar("Recordings", large = true) {
            IconButton(onClick = { navigator.open(Page.RecordingSettings) }) {
                Icon(Icons.Rounded.Settings, contentDescription = "Recording settings")
            }
        }
        ReadableList(Modifier.weight(1f)) {
            item(key = "tabs") { RecordsTabs(Page.Recordings, navigator) }
            item(key = "search") {
                SearchField(
                    query,
                    { query = it },
                    "Search notes and transcripts",
                    Modifier.fillMaxWidth().padding(bottom = 12.dp),
                )
            }
            item(key = "results") {
                val find = query.trim()
                val results = state.calls.calls.mapNotNull { call ->
                    if (find.isEmpty()) {
                        SearchResult(call, null)
                    } else {
                        searchableTexts(call, state.places)
                            .firstOrNull { it.contains(find, ignoreCase = true) }
                            ?.let { SearchResult(call, it) }
                    }
                }
                SegmentedGroup {
                    if (results.isEmpty()) ListRow("No calls match", icon = Icons.Rounded.SearchOff)
                    results.forEach { result ->
                        val call = result.call
                        val place = state.places.byId(call.placeId)?.name.takeIf { state.places.tagging }
                        RecordingRow(
                            result = result,
                            meta = listOfNotNull(call.whenText, clock(call.seconds), place).joinToString(" · "),
                            query = find,
                        ) {
                            state.callId = call.id
                            navigator.open(Page.CallNotes)
                        }
                    }
                }
            }
            item(key = "footnote") { Footnote("Stored only on this phone") }
        }
    }
}

@Composable
private fun RecordingRow(
    result: SearchResult,
    meta: String,
    query: String,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(4.dp),
        color = colors.surfaceBright,
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Avatar(result.call.name)
            Column(Modifier.weight(1f)) {
                Text(result.call.name, style = MaterialTheme.typography.titleMedium)
                Text(meta, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                val line = result.hit?.let { snippet(it, query) } ?: result.call.summary.firstOrNull().orEmpty()
                if (line.isNotEmpty()) {
                    Found(
                        line,
                        if (result.hit != null) query else "",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        maxLines = 2,
                    )
                }
            }
        }
    }
}
