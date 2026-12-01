package dev.smartdialer.feature.settings

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.automirrored.rounded.PhoneMissed
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoDelete
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Quickreply
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.Banner
import dev.smartdialer.ui.components.BannerKind
import dev.smartdialer.ui.components.ConnectedChoice
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.components.SwitchRow
import dev.smartdialer.ui.data.Greeting
import dev.smartdialer.ui.data.Retention
import dev.smartdialer.ui.data.SampleData
import dev.smartdialer.ui.data.SpamCallers
import dev.smartdialer.ui.data.UnknownCallers
import dev.smartdialer.ui.data.assistantVoices
import dev.smartdialer.ui.data.clock
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page
import kotlinx.coroutines.delay

private enum class AssistantDialog { Voice, Script, Replies }

@Composable
internal fun ScreeningSettingsPage(navigator: Navigator, modifier: Modifier) {
    val state = rememberSettingsState()
    var dialog by remember { mutableStateOf<AssistantDialog?>(null) }

    SettingsScaffold("Call screening", navigator, modifier) {
        Labeled("Unknown callers") {
            ConnectedChoice(
                UnknownCallers.entries.map { it to it.label },
                state.unknownCallers,
                { state.unknownCallers = it },
                Modifier.fillMaxWidth(),
            )
        }
        Labeled("Likely spam") {
            ConnectedChoice(
                SpamCallers.entries.map { it to it.label },
                state.spamCallers,
                { state.spamCallers = it },
                Modifier.fillMaxWidth(),
            )
        }
        SegmentedGroup(title = "Assistant") {
            ListRow("Voice", supporting = state.voice, icon = Icons.Rounded.RecordVoiceOver, trailing = {
                Chevron()
            }, onClick = {
                dialog =
                    AssistantDialog.Voice
            })
            ListRow(
                "What it says",
                supporting = "“${shorten(state.script)}”",
                icon = Icons.Rounded.EditNote,
                trailing = { Chevron() },
                onClick = { dialog = AssistantDialog.Script },
            )
            // Report spam is an action beside the replies, so it is not counted as one.
            ListRow(
                "Reply buttons",
                supporting = "${replyButtons.size - 1} replies and Report spam",
                icon = Icons.Rounded.Quickreply,
                trailing = { Chevron() },
                onClick = { dialog = AssistantDialog.Replies },
            )
        }
        SegmentedGroup(title = "Transcripts") {
            SwitchRow("Show live transcript", state.liveTranscript, {
                state.liveTranscript = it
            }, icon = Icons.AutoMirrored.Rounded.Notes)
            SwitchRow("Save screening audio", state.saveScreeningAudio, {
                state.saveScreeningAudio = it
            }, icon = Icons.Rounded.GraphicEq)
        }
        ActionButton(
            "Try a sample call",
            onClick = { navigator.open(Page.Screening) },
            modifier = Modifier.fillMaxWidth(),
            icon = Icons.Rounded.PlayArrow,
            size = ActionSize.Medium,
        )
    }

    when (dialog) {
        AssistantDialog.Voice -> SettingsDialog("Voice", onDismiss = { dialog = null }) {
            RadioOptions(assistantVoices.map { it to it }, state.voice) { state.voice = it }
        }

        AssistantDialog.Script -> {
            var draft by remember { mutableStateOf(state.script) }
            SettingsDialog(
                "What it says",
                onDismiss = { dialog = null },
                confirmLabel = "Save",
                onConfirm = {
                    if (draft.isNotBlank()) state.script = draft.trim()
                    dialog = null
                },
                dismissLabel = "Cancel",
            ) {
                OutlinedTextField(draft, {
                    draft = it
                }, Modifier.fillMaxWidth(), label = { Text("Opening line") }, minLines = 3)
            }
        }

        AssistantDialog.Replies -> SettingsDialog("Reply buttons", onDismiss = { dialog = null }) {
            replyButtons.forEach {
                Text(it, Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyLarge)
            }
        }

        null -> Unit
    }
}

private fun shorten(text: String): String =
    if (text.length <= 34) text else text.take(34).substringBeforeLast(' ').trimEnd(',', '.') + "…"

private enum class GreetingSlot { Everyone, Contacts }

@Composable
internal fun TakeMessagePage(navigator: Navigator, modifier: Modifier) {
    val state = rememberSettingsState()
    // Recording and playback are simulated: only a timer runs.
    var recording by remember { mutableStateOf<GreetingSlot?>(null) }
    var recorded by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf<GreetingSlot?>(null) }

    LaunchedEffect(recording) {
        recorded = 0
        while (recording != null) {
            delay(1_000)
            recorded++
        }
    }
    LaunchedEffect(playing) {
        val seconds = when (playing) {
            GreetingSlot.Everyone -> state.greetingSeconds
            GreetingSlot.Contacts -> state.contactsGreetingSeconds
            null -> null
        }
        if (seconds != null) {
            delay(seconds * 1_000L)
            playing = null
        }
    }

    fun toggleRecording(slot: GreetingSlot) {
        playing = null
        if (recording == slot) {
            val seconds = recorded.coerceAtLeast(1)
            if (slot == GreetingSlot.Everyone) {
                state.greetingSeconds = seconds
                state.greeting = Greeting.Recording
            } else {
                state.contactsGreetingSeconds = seconds
                state.contactsGreeting = Greeting.Recording
            }
            recording = null
        } else {
            recording = slot
        }
    }

    SettingsScaffold("Take a message", navigator, modifier) {
        SegmentedGroup {
            SwitchRow(
                "Missed calls",
                state.messageOnMissed,
                { state.messageOnMissed = it },
                supporting = "Answer after 25 seconds",
                icon = Icons.AutoMirrored.Rounded.PhoneMissed,
            )
            SwitchRow("Declined calls", state.messageOnDeclined, {
                state.messageOnDeclined = it
            }, icon = Icons.Rounded.CallEnd)
        }
        GreetingChoices(
            title = "Greeting",
            selected = state.greeting,
            onSelect = { state.greeting = it },
            seconds = state.greetingSeconds,
            playing = playing == GreetingSlot.Everyone,
            onPlay = { playing = if (playing == GreetingSlot.Everyone) null else GreetingSlot.Everyone },
            text = state.greetingText,
            onText = { state.greetingText = it },
        )
        RecordButton(
            "Record a greeting",
            active = recording == GreetingSlot.Everyone,
            seconds = recorded,
            enabled = recording != GreetingSlot.Contacts,
            onClick = { toggleRecording(GreetingSlot.Everyone) },
        )
        SegmentedGroup(title = "Contacts") {
            SwitchRow(
                "Different greeting for contacts",
                state.contactsGreetingOn,
                {
                    state.contactsGreetingOn = it
                    if (!it) {
                        if (recording == GreetingSlot.Contacts) recording = null
                        if (playing == GreetingSlot.Contacts) playing = null
                    }
                },
                supporting = "Optional",
                icon = Icons.Rounded.Contacts,
            )
        }
        if (state.contactsGreetingOn) {
            GreetingChoices(
                title = "Greeting for contacts",
                selected = state.contactsGreeting,
                onSelect = { state.contactsGreeting = it },
                seconds = state.contactsGreetingSeconds,
                playing = playing == GreetingSlot.Contacts,
                onPlay = { playing = if (playing == GreetingSlot.Contacts) null else GreetingSlot.Contacts },
                text = state.contactsGreetingText,
                onText = { state.contactsGreetingText = it },
            )
            RecordButton(
                "Record a greeting for contacts",
                active = recording == GreetingSlot.Contacts,
                seconds = recorded,
                enabled = recording != GreetingSlot.Everyone,
                onClick = { toggleRecording(GreetingSlot.Contacts) },
            )
        }
        Footnote("Simulated here: no sound is recorded or played.")
    }
}

@Composable
private fun GreetingChoices(
    title: String,
    selected: Greeting,
    onSelect: (Greeting) -> Unit,
    seconds: Int?,
    playing: Boolean,
    onPlay: () -> Unit,
    text: String,
    onText: (String) -> Unit,
) {
    SegmentedGroup(title = title) {
        RadioRow(
            "My recording",
            supporting = seconds?.let { clock(it) } ?: "Not recorded yet",
            selected = selected == Greeting.Recording,
            onClick = { onSelect(Greeting.Recording) },
            trailing = seconds?.let {
                {
                    IconButton(onClick = onPlay) {
                        Icon(
                            if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (playing) "Pause $title" else "Play $title",
                        )
                    }
                }
            },
        )
        RadioRow(
            "Spoken by the phone",
            supporting = "From text you type",
            selected = selected == Greeting.Spoken,
            onClick = { onSelect(Greeting.Spoken) },
        )
    }
    if (selected == Greeting.Spoken) {
        OutlinedTextField(text, onText, Modifier.fillMaxWidth().padding(bottom = BlockGap), label = {
            Text("$title text")
        }, minLines = 2)
    }
}

@Composable
private fun RadioRow(
    title: String,
    supporting: String,
    selected: Boolean,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    ListRow(
        title,
        modifier = Modifier.semantics {
            role = Role.RadioButton
            this.selected = selected
        },
        supporting = supporting,
        icon = if (selected) Icons.Rounded.RadioButtonChecked else Icons.Rounded.RadioButtonUnchecked,
        trailing = trailing,
        onClick = onClick,
    )
}

@Composable
private fun RecordButton(label: String, active: Boolean, seconds: Int, enabled: Boolean, onClick: () -> Unit) {
    ActionButton(
        if (active) "Stop · ${clock(seconds)}" else label,
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(bottom = BlockGap),
        icon = if (active) Icons.Rounded.Stop else Icons.Rounded.Mic,
        style = ActionStyle.Filled,
        size = ActionSize.Medium,
        enabled = enabled,
    )
}

private enum class RecordingDialog { Selected, Retention }

@Composable
internal fun RecordingSettingsPage(navigator: Navigator, modifier: Modifier) {
    val state = rememberSettingsState()
    var dialog by remember { mutableStateOf<RecordingDialog?>(null) }

    SettingsScaffold("Call recording", navigator, modifier) {
        Banner(
            "Some places require everyone’s consent. Check your local law.",
            Icons.Rounded.Gavel,
            Modifier.padding(bottom = BlockGap),
            kind = BannerKind.Warning,
        )
        SegmentedGroup(title = "Record automatically") {
            SwitchRow("Numbers not in contacts", state.recordUnknown, {
                state.recordUnknown = it
            }, icon = Icons.Rounded.PersonSearch)
            SwitchRow("All contacts", state.recordContacts, {
                state.recordContacts = it
            }, icon = Icons.Rounded.Contacts)
            ListRow(
                "Selected contacts",
                supporting = "${state.recordSelected.size} chosen",
                icon = Icons.Rounded.Group,
                trailing = { Chevron() },
                onClick = { dialog = RecordingDialog.Selected },
            )
        }
        SegmentedGroup(title = "Notice and consent") {
            ListRow(
                "Recording rules by location",
                supporting = "These come before the choices above",
                icon = Icons.Rounded.LocationOn,
                trailing = { Chevron() },
                onClick = { navigator.open(Page.RecordingRules) },
            )
        }
        SegmentedGroup(title = "After the call") {
            SwitchRow("Make a transcript", state.transcribe, {
                state.transcribe = it
            }, icon = Icons.AutoMirrored.Rounded.Notes)
            SwitchRow("Summarize", state.summarize, { state.summarize = it }, icon = Icons.Rounded.AutoAwesome)
            ListRow(
                "Delete recordings after",
                supporting = if (state.retention == Retention.Never) {
                    "Never. Kept until you delete them."
                } else {
                    state.retention.label
                },
                icon = Icons.Rounded.AutoDelete,
                trailing = { Chevron() },
                onClick = { dialog = RecordingDialog.Retention },
            )
        }
    }

    when (dialog) {
        RecordingDialog.Selected -> SettingsDialog("Selected contacts", onDismiss = { dialog = null }) {
            SampleData.contacts.forEach { contact ->
                val chosen = contact.name in state.recordSelected
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .toggleable(value = chosen, role = Role.Checkbox) { on ->
                            if (on) {
                                state.recordSelected.add(
                                    contact.name,
                                )
                            } else {
                                state.recordSelected.remove(contact.name)
                            }
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = chosen, onCheckedChange = null)
                    Text(contact.name, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }

        RecordingDialog.Retention -> SettingsDialog("Delete recordings after", onDismiss = { dialog = null }) {
            RadioOptions(Retention.entries.map { it to it.label }, state.retention) { state.retention = it }
        }

        null -> Unit
    }
}
