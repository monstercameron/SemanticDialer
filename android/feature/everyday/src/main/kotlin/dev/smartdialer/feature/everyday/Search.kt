package dev.smartdialer.feature.everyday

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.smartdialer.ui.components.Avatar
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SearchField
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.data.CallRecord
import dev.smartdialer.ui.data.LocalAppState
import dev.smartdialer.ui.data.SampleData
import dev.smartdialer.ui.data.clock
import dev.smartdialer.ui.nav.LocalPaneInfo
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page
import dev.smartdialer.ui.nav.PaneRole

/** One place where the search text appears in notes or transcripts. */
private data class TextMatch(val name: String, val where: String, val text: String, val callId: String?)

/** The first match in a call: your own notes come before the summary and the transcript. */
private fun CallRecord.firstMatch(query: String): TextMatch? {
    fun found(where: String, text: String) =
        if (text.contains(query, ignoreCase = true)) TextMatch(name, "$where · $whenText", text, id) else null

    return found("Note", note)
        ?: timedNotes.firstNotNullOfOrNull { found("Note at ${clock(it.atSeconds)}", it.text) }
        ?: summary.firstNotNullOfOrNull { found("Summary", it) }
        ?: lines.indices.firstNotNullOfOrNull { found("Transcript at ${clock(lines[it].atSeconds)}", lineText(it)) }
}

/** A short piece of [text] around the first place [query] appears. */
private fun excerpt(text: String, query: String): String {
    val oneLine = text.replace('\n', ' ')
    val at = oneLine.indexOf(query, ignoreCase = true).coerceAtLeast(0)
    val start = (at - 30).coerceAtLeast(0)
    val end = (at + query.length + 50).coerceAtMost(oneLine.length)
    return (if (start > 0) "…" else "") + oneLine.substring(start, end).trim() + if (end < oneLine.length) "…" else ""
}

@Composable
internal fun SearchPage(navigator: Navigator, modifier: Modifier = Modifier) {
    val app = LocalAppState.current
    val store = rememberEverydayStore()
    val query = store.query
    val wanted = query.trim()
    val found = SampleData.contacts.filter { it.name.contains(wanted, ignoreCase = true) }
    val inText = if (wanted.isEmpty()) {
        emptyList()
    } else {
        val contactNotes = SampleData.contacts.mapNotNull { contact ->
            val note = store.noteFor(contact.name)
            if (note.contains(wanted, ignoreCase = true)) TextMatch(contact.name, "Contact note", note, null) else null
        }
        contactNotes + app.calls.calls.mapNotNull { it.firstMatch(wanted) }
    }
    val showBack = navigator.canGoBack && LocalPaneInfo.current.role != PaneRole.Detail

    PageColumn(modifier) {
        item(key = "field") {
            Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (showBack) {
                    IconButton(onClick = { navigator.back() }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
                SearchField(query, { store.query = it }, "Search contacts", Modifier.weight(1f))
            }
        }
        item(key = "contacts") {
            SegmentedGroup(title = if (found.size == 1) "1 contact" else "${found.size} contacts") {
                found.forEach { contact ->
                    ListRow(
                        title = contact.name,
                        supporting = contact.number,
                        leading = { Avatar(contact.name) },
                        onClick = {
                            app.person = contact.name
                            navigator.open(Page.Contact)
                        },
                    )
                }
                if (found.isEmpty()) ListRow(title = "No contacts found", icon = Icons.Rounded.SearchOff)
            }
        }
        if (inText.isNotEmpty()) {
            item(key = "text") {
                SegmentedGroup(title = "In notes and transcripts") {
                    inText.forEach { match ->
                        ListRow(
                            title = match.name,
                            supporting = "${match.where}\n${excerpt(match.text, wanted)}",
                            leading = { Avatar(match.name) },
                            trailing = { Icon(Icons.Rounded.ChevronRight, contentDescription = null) },
                            onClick = {
                                app.person = match.name
                                if (match.callId != null) {
                                    app.callId = match.callId
                                    navigator.open(Page.CallNotes)
                                } else {
                                    navigator.open(Page.Contact)
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}
