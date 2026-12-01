package dev.smartdialer.feature.everyday

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.StickyNote2
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.ArtTrack
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Mail
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.data.LocalAppState
import dev.smartdialer.ui.data.Regions
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

private enum class ContactDialog { Sim, Region, Note }

@Composable
internal fun ContactPage(navigator: Navigator, modifier: Modifier = Modifier) {
    val app = LocalAppState.current
    val store = rememberEverydayStore()
    val person = app.person
    val contact = contactNamed(person)
    val number = numberFor(person)
    var dialog by rememberSaveable(person) { mutableStateOf<ContactDialog?>(null) }

    val setRegion = app.places.contactRegion[person]
    val guess = Regions.guessFromNumber(number)
    val guessText = "Guess: " + (Regions.byCode(guess)?.name ?: "unknown")
    val note = store.noteFor(person)
    val chevron: @Composable () -> Unit = { Icon(Icons.Rounded.ChevronRight, contentDescription = null) }
    val notYet = rememberNotYet()

    TopBarPage(
        title = "",
        navigator = navigator,
        modifier = modifier,
        actions = {
            if (contact != null) {
                val favorite = store.isFavorite(contact)
                IconToggleButton(checked = favorite, onCheckedChange = { store.setFavorite(person, it) }) {
                    Icon(
                        if (favorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = "Favorite",
                    )
                }
            }
            // The design has no page for editing a contact yet.
            IconButton(onClick = notYet) { Icon(Icons.Rounded.Edit, contentDescription = "Edit") }
        },
    ) {
        item(key = "hero") { Hero(person, 128.dp) }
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
                // Messaging and video are outside this app's UI stage.
                ActionButton(
                    "Message",
                    notYet,
                    Modifier.weight(1f),
                    icon = Icons.AutoMirrored.Rounded.Chat,
                    size = ActionSize.Medium,
                )
                ActionButton(
                    "Video",
                    notYet,
                    Modifier.weight(1f),
                    icon = Icons.Rounded.Videocam,
                    size = ActionSize.Medium,
                )
            }
        }
        item(key = "details") {
            SegmentedGroup {
                ListRow(number, supporting = "Mobile · uses SIM ${store.simFor(person)}", icon = Icons.Rounded.Call)
                if (contact != null) {
                    ListRow(
                        "${firstName(person).lowercase()}@example.com",
                        supporting = "Email",
                        icon = Icons.Rounded.Mail,
                    )
                }
            }
        }
        item(key = "settings") {
            SegmentedGroup(title = "For this contact") {
                ListRow(
                    "Portrait",
                    supporting = if (app.portraits.isCustom(
                            person,
                        )
                    ) {
                        "Shown when they call"
                    } else {
                        "Add a photo, GIF or video"
                    },
                    icon = Icons.Rounded.ArtTrack,
                    trailing = chevron,
                    onClick = { navigator.open(Page.PortraitEditor) },
                )
                ListRow(
                    "Sound and vibration",
                    supporting = app.sounds.summaryFor(person),
                    icon = Icons.Rounded.MusicNote,
                    trailing = chevron,
                    onClick = { navigator.open(Page.ContactSound) },
                )
                ListRow(
                    "SIM for calls",
                    supporting = "SIM ${store.simFor(person)}",
                    icon = Icons.Rounded.SimCard,
                    trailing = { Icon(Icons.Rounded.ArrowDropDown, contentDescription = null) },
                    onClick = { dialog = ContactDialog.Sim },
                )
                ListRow(
                    "Where they are",
                    supporting = (Regions.byCode(setRegion)?.name ?: guessText) +
                        "\nUsed for recording rules. Numbers can move.",
                    icon = Icons.Rounded.Public,
                    trailing = { Icon(Icons.Rounded.ArrowDropDown, contentDescription = null) },
                    onClick = { dialog = ContactDialog.Region },
                )
                ListRow(
                    "Always record",
                    supporting = "Off",
                    icon = Icons.Rounded.RadioButtonChecked,
                    onClick = { navigator.open(Page.RecordingSettings) },
                )
                ListRow(
                    "Screening",
                    supporting = "Never screen contacts",
                    icon = Icons.Rounded.SupportAgent,
                    onClick = { navigator.open(Page.ScreeningSettings) },
                )
            }
        }
        item(key = "notes") {
            SegmentedGroup(title = "Notes") {
                ListRow(
                    note.ifEmpty { "Add a note" },
                    supporting = when {
                        note.isEmpty() -> null
                        store.isNoteEdited(person) -> "Edited by you"
                        else -> "Added after the call on Friday"
                    },
                    icon = Icons.AutoMirrored.Rounded.StickyNote2,
                    trailing = { Icon(Icons.Rounded.Edit, contentDescription = "Edit note") },
                    onClick = { dialog = ContactDialog.Note },
                )
            }
        }
        item(key = "block") {
            SegmentedGroup {
                ListRow(
                    "Block number",
                    icon = Icons.Rounded.Block,
                    danger = true,
                    onClick = { navigator.open(Page.Blocking) },
                )
            }
        }
    }

    val dismiss = { dialog = null }
    when (dialog) {
        ContactDialog.Sim -> ChoiceDialog(
            title = "SIM for calls",
            options = listOf(Option(1, "SIM 1"), Option(2, "SIM 2")),
            selected = store.simFor(person),
            onSelect = { store.sims[person] = it },
            onDismiss = dismiss,
        )

        ContactDialog.Region -> {
            val (states, countries) = Regions.all.partition { it.code.startsWith("US-") }
            fun group(title: String, regions: List<dev.smartdialer.ui.data.Region>) = regions.mapIndexed { i, region ->
                Option<String?>(region.code, region.name, heading = title.takeIf { i == 0 })
            }
            ChoiceDialog(
                title = "Where $person is",
                options = listOf(Option<String?>(null, guessText)) +
                    group("United States", states) + group("Other countries", countries),
                selected = setRegion,
                onSelect = { code ->
                    if (code ==
                        null
                    ) {
                        app.places.contactRegion.remove(person)
                    } else {
                        app.places.contactRegion[person] = code
                    }
                },
                onDismiss = dismiss,
            )
        }

        ContactDialog.Note -> NoteDialog(note, onSave = { store.setNote(person, it) }, onDismiss = dismiss)

        null -> Unit
    }
}

@Composable
private fun NoteDialog(note: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var draft by rememberSaveable { mutableStateOf(note) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Note") },
        text = { OutlinedTextField(draft, { draft = it }, Modifier.fillMaxWidth(), label = { Text("Note") }) },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(draft.trim())
                    onDismiss()
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
