package dev.smartdialer.feature.everyday

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Voicemail
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.data.AppState
import dev.smartdialer.ui.data.CallRecord
import dev.smartdialer.ui.data.CallType
import dev.smartdialer.ui.data.LocalAppState
import dev.smartdialer.ui.data.RecentCall
import dev.smartdialer.ui.data.SampleData
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

/** A call, recording or message in one person's history. */
private data class HistoryEntry(
    val group: String,
    val icon: ImageVector,
    val iconLabel: String,
    val title: String,
    val detail: String,
    val placeId: String? = null,
    /** Opens Call notes for this recording. */
    val callId: String? = null,
    val opensMessage: Boolean = false,
)

private val Groups = listOf("Today", "Yesterday", "Older", "Earlier")

private fun length(seconds: Int): String = "%d min %02d s".format(seconds / 60, seconds % 60)

private fun entriesFor(app: AppState, name: String): List<HistoryEntry> = buildList {
    val recording = app.calls.forName(name)
    val calls = SampleData.recents.filter { it.name == name }
    calls.forEach { call -> add(call.toEntry(recording.takeIf { call.note == "Recorded" })) }
    // A recording of a call that is not in the recent list gets its own row.
    if (recording != null && calls.none { it.note == "Recorded" }) {
        add(
            HistoryEntry(
                group = "Older",
                icon = Icons.Rounded.GraphicEq,
                iconLabel = "Recording",
                title = "Recording · ${recording.whenText}",
                detail = "${length(recording.seconds)} · recording and summary",
                placeId = recording.placeId,
                callId = recording.id,
            ),
        )
    }
    SampleData.messages.filter { it.name == name }.forEach { message ->
        add(
            HistoryEntry(
                group = if (message.time in Groups) message.time else "Earlier",
                icon = Icons.Rounded.Voicemail,
                iconLabel = "Message",
                title = if (message.time in Groups) "Message · ${message.length}" else "Message · ${message.time}",
                detail = "“${message.text}”",
                opensMessage = true,
            ),
        )
    }
    // Older sample calls, so that every contact has some history.
    if (contactNamed(name) != null) {
        add(
            HistoryEntry(
                "Earlier",
                CallType.Outgoing.icon,
                "Outgoing",
                "Outgoing · Nov 27",
                length(63),
                placeId = "home",
            ),
        )
        add(
            HistoryEntry(
                "Earlier",
                CallType.Missed.icon,
                "Missed",
                "Missed · Nov 24",
                "Left a message",
                placeId = "office",
                opensMessage = true,
            ),
        )
    }
}

private fun RecentCall.toEntry(recording: CallRecord?): HistoryEntry = HistoryEntry(
    group = day,
    icon = type.icon,
    iconLabel = type.name,
    title = "${type.name} · $time" + if (count > 1) " · $count calls" else "",
    detail = recording?.let { "${length(it.seconds)} · recording and summary" } ?: note ?: "No recording",
    placeId = placeId,
    callId = recording?.id,
    opensMessage = note == "Left a message",
)

@Composable
internal fun HistoryPage(navigator: Navigator, modifier: Modifier = Modifier) {
    val app = LocalAppState.current
    val store = rememberEverydayStore()
    val person = app.person
    val number = numberFor(person)
    val entries = if (store.hasHistory(person)) entriesFor(app, person) else emptyList()
    var confirmDelete by rememberSaveable(person) { mutableStateOf(false) }
    val notYet = rememberNotYet()

    TopBarPage(
        title = "Call history",
        navigator = navigator,
        modifier = modifier,
        actions = {
            // The design does not define what this menu holds yet.
            IconButton(onClick = notYet) { Icon(Icons.Rounded.MoreVert, contentDescription = "More") }
        },
    ) {
        item(key = "hero") { Hero(person, 92.dp, detail = number.takeIf { it != person }) }
        item(key = "actions") {
            Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(
                    "Call",
                    { navigator.open(Page.InCall) },
                    Modifier.weight(1f),
                    icon = Icons.Rounded.Call,
                    style = ActionStyle.Filled,
                    size = ActionSize.Medium,
                )
                ActionButton(
                    "Message",
                    notYet,
                    Modifier.weight(1f),
                    icon = Icons.AutoMirrored.Rounded.Chat,
                    size = ActionSize.Medium,
                )
                ActionButton(
                    "Contact",
                    { navigator.open(Page.Contact) },
                    Modifier.weight(1f),
                    icon = Icons.Rounded.Person,
                    size = ActionSize.Medium,
                )
            }
        }
        Groups.forEach { group ->
            val inGroup = entries.filter { it.group == group }
            if (inGroup.isNotEmpty()) {
                item(key = group) {
                    SegmentedGroup(title = group) {
                        inGroup.forEach { entry ->
                            val onClick: (() -> Unit)? = when {
                                entry.callId != null -> (
                                    {
                                        app.callId = entry.callId
                                        navigator.open(Page.CallNotes)
                                    }
                                    )

                                entry.opensMessage -> ({ navigator.open(Page.Message) })

                                else -> null
                            }
                            CallRow(
                                title = entry.title,
                                detail = entry.detail,
                                icon = entry.icon,
                                iconLabel = entry.iconLabel,
                                place = if (app.places.tagging) app.places.byId(entry.placeId)?.name else null,
                                onClick = onClick,
                                trailing = if (onClick != null) {
                                    { Icon(Icons.Rounded.ChevronRight, contentDescription = null) }
                                } else {
                                    null
                                },
                            )
                        }
                    }
                }
            }
        }
        item(key = "delete") {
            SegmentedGroup {
                if (entries.isEmpty()) {
                    ListRow("No calls")
                } else {
                    ListRow("Delete history", icon = Icons.Rounded.Delete, danger = true, onClick = {
                        confirmDelete =
                            true
                    })
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete history?") },
            text = { Text("This removes the calls with $person from this list.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        store.deleteHistory(person)
                        confirmDelete = false
                    },
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}
