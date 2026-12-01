package dev.smartdialer.feature.records

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Voicemail
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.AudioPlayer
import dev.smartdialer.ui.components.Avatar
import dev.smartdialer.ui.components.DialerTopBar
import dev.smartdialer.ui.components.FilterChipRow
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.data.AppState
import dev.smartdialer.ui.data.LocalAppState
import dev.smartdialer.ui.data.SampleData
import dev.smartdialer.ui.data.VoiceMessage
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page
import java.util.WeakHashMap

private val filters = listOf("All", "Taken here", "Screened", "Voicemail")

/** Which filter each sample message belongs to (an index into [filters]). */
private fun kindOf(message: VoiceMessage): Int = when (message.name) {
    "Clinic Front Desk" -> 1
    "(707) 555-0190" -> 2
    else -> 3
}

private fun originOf(message: VoiceMessage): String {
    val time = if (message.name == "Clinic Front Desk") "${message.time}, 3:05 PM" else message.time
    val origin = when (kindOf(message)) {
        1 -> "taken on this phone"
        2 -> "screened on this phone"
        else -> "voicemail"
    }
    return "$time · $origin"
}

// The shared state has no message store, so deletions are remembered here, in memory only.
private val deletedByState = WeakHashMap<AppState, SnapshotStateList<String>>()

private val AppState.deletedMessages: SnapshotStateList<String>
    get() = deletedByState.getOrPut(this) { mutableStateListOf() }

private val AppState.messages: List<VoiceMessage>
    get() {
        val deleted = deletedMessages
        return SampleData.messages.filter { it.name !in deleted }
    }

@Composable
internal fun MessagesPage(navigator: Navigator, modifier: Modifier = Modifier) {
    val state = LocalAppState.current
    var filter by rememberSaveable { mutableStateOf(0) }
    Column(modifier.fillMaxSize()) {
        DialerTopBar("Messages", large = true) {
            IconButton(onClick = { navigator.open(Page.TakeMessage) }) {
                Icon(Icons.Rounded.Settings, contentDescription = "Greetings")
            }
        }
        ReadableList(Modifier.weight(1f)) {
            item { RecordsTabs(Page.Messages, navigator) }
            item { FilterChipRow(filters, filter, { filter = it }, Modifier.padding(bottom = 12.dp)) }
            item {
                val shown = state.messages.filter { filter == 0 || kindOf(it) == filter }
                SegmentedGroup {
                    if (shown.isEmpty()) ListRow("No messages", icon = Icons.Rounded.Inbox)
                    shown.forEach { message ->
                        MessageRow(message) {
                            state.person = message.name
                            navigator.open(Page.Message)
                        }
                    }
                }
            }
            item {
                SegmentedGroup(title = "Carrier voicemail") {
                    ListRow(
                        "Call voicemail",
                        supporting = "Visual voicemail not yet confirmed",
                        icon = Icons.Rounded.Voicemail,
                    )
                }
            }
        }
    }
}

@Composable
private fun MessageRow(message: VoiceMessage, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(4.dp),
        color = colors.surfaceBright,
    ) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Avatar(message.name)
                Column(Modifier.weight(1f)) {
                    Text(
                        message.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (message.unread) FontWeight.ExtraBold else null,
                    )
                    Text(
                        "${message.time} · ${message.length}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                }
                if (message.unread) {
                    Box(
                        Modifier
                            .size(8.dp)
                            .background(colors.primary, CircleShape)
                            .semantics { contentDescription = "Unread" },
                    )
                }
            }
            Text(
                message.text,
                Modifier.padding(start = 56.dp, top = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = if (message.unread) colors.onSurface else colors.onSurfaceVariant,
            )
        }
    }
}

/** "0:38" as seconds. */
private fun secondsOf(length: String): Int =
    length.split(':').fold(0) { total, part -> total * 60 + (part.toIntOrNull() ?: 0) }

@Composable
internal fun MessagePage(navigator: Navigator, modifier: Modifier = Modifier) {
    val state = LocalAppState.current
    val messages = state.messages
    val message = messages.firstOrNull { it.name == state.person } ?: messages.firstOrNull()
    Column(modifier.fillMaxSize()) {
        DialerTopBar("Message", onBack = if (navigator.canGoBack) navigator::back else null) {
            if (message != null) {
                IconButton(
                    onClick = {
                        state.deletedMessages.add(message.name)
                        navigator.back()
                    },
                ) { Icon(Icons.Rounded.Delete, contentDescription = "Delete") }
            }
        }
        ReadableList(Modifier.weight(1f)) {
            if (message == null) {
                item { SegmentedGroup { ListRow("No messages", icon = Icons.Rounded.Inbox) } }
            } else {
                item(key = message.name) { MessageDetail(message, navigator) }
            }
        }
    }
}

@Composable
private fun MessageDetail(message: VoiceMessage, navigator: Navigator) {
    val state = LocalAppState.current
    val duration = secondsOf(message.length)
    var position by rememberSaveable(message.name) { mutableFloatStateOf(0f) }
    var playing by rememberSaveable(message.name) { mutableStateOf(false) }
    var texting by rememberSaveable(message.name) { mutableStateOf(false) }
    SimulatedPlayback(playing, 1f) { step ->
        position = (position + step).coerceAtMost(duration.toFloat())
        if (position >= duration) playing = false
    }

    Column(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Avatar(message.name, size = 84.dp, shaped = true)
            Spacer(Modifier.height(12.dp))
            Text(message.name, style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center)
            Text(
                originOf(message),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        AudioPlayer(
            playing = playing,
            onPlayPause = {
                if (!playing && position >= duration) position = 0f
                playing = !playing
            },
            positionSeconds = position,
            durationSeconds = duration,
            onSeek = { position = it },
            modifier = Modifier.padding(bottom = 16.dp),
        )
        SectionTitle("Transcript")
        Surface(
            Modifier.fillMaxWidth().padding(bottom = 16.dp),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceBright,
        ) {
            Text(message.text, Modifier.padding(20.dp), style = MaterialTheme.typography.bodyLarge)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionButton(
                "Call back",
                onClick = {
                    playing = false
                    state.person = message.name
                    navigator.open(Page.InCall)
                },
                modifier = Modifier.weight(1.3f),
                icon = Icons.Rounded.Call,
                style = ActionStyle.Filled,
                size = ActionSize.Medium,
            )
            ActionButton(
                "Text",
                onClick = { texting = true },
                modifier = Modifier.weight(1f),
                icon = Icons.AutoMirrored.Rounded.Chat,
                size = ActionSize.Medium,
            )
            ActionButton(
                "Block",
                onClick = { navigator.open(Page.Blocking) },
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.Block,
                size = ActionSize.Medium,
            )
        }
        if (texting) Footnote("On the phone, this would open your messaging app.")
    }
}
