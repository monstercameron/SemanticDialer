package dev.smartdialer.feature.sound

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.Avatar
import dev.smartdialer.ui.components.ConnectedChoice
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.components.SwitchRow
import dev.smartdialer.ui.data.LocalAppState
import dev.smartdialer.ui.data.RingMode
import dev.smartdialer.ui.data.SampleData
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

/** Draws every page whose area is Sound. */
@Composable
fun SoundPage(page: Page, navigator: Navigator, modifier: Modifier = Modifier) {
    when (page) {
        Page.Sounds -> Sounds(navigator, modifier)
        Page.ContactSound -> ContactSound(navigator, modifier)
        Page.Ringtones -> Ringtones(navigator, modifier)
        Page.Vibration -> Vibration(navigator, modifier)
        Page.VibrationEditor -> VibrationEditor(navigator, modifier)
        else -> Unit
    }
}

private val groupSpacing = Modifier.padding(bottom = 16.dp)

@Composable
private fun Chevron() = Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null)

@Composable
private fun Sounds(navigator: Navigator, modifier: Modifier) {
    val state = LocalAppState.current
    val sounds = state.sounds
    val contacts = SampleData.contacts
    val changed = contacts.count { it.name in sounds.people }
    // The everyday choices, not those of any one person.
    val tone = sounds.tones.firstOrNull { it.id == sounds.toneId } ?: sounds.tones.first()
    val pattern = sounds.patterns.firstOrNull { it.id == sounds.patternId } ?: sounds.builtInPatterns.first()
    fun choose(page: Page) {
        state.soundTarget = null
        navigator.open(page)
    }

    SoundScaffold("Sounds and vibration", navigator, modifier) {
        SectionLabel("When someone calls")
        ConnectedChoice(
            choices = listOf(
                RingMode.Both to "Both",
                RingMode.Ring to "Ring",
                RingMode.Vibrate to "Vibrate",
                RingMode.Silent to "Silent",
            ),
            selected = sounds.mode,
            onSelect = { sounds.mode = it },
            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
        )
        SegmentedGroup(groupSpacing, title = "For everyone") {
            ListRow(
                "Ringtone",
                supporting = tone.name,
                icon = Icons.Rounded.MusicNote,
                trailing = { Chevron() },
                onClick = { choose(Page.Ringtones) },
            )
            ListRow(
                "Vibration",
                supporting = pattern.name,
                icon = Icons.Rounded.Vibration,
                trailing = { Chevron() },
                onClick = { choose(Page.Vibration) },
            )
            SwitchRow(
                "Start quiet, get louder",
                checked = sounds.startQuiet,
                onCheckedChange = { sounds.startQuiet = it },
                icon = Icons.AutoMirrored.Rounded.TrendingUp,
            )
        }
        SegmentedGroup(groupSpacing, title = "Per person · $changed changed") {
            contacts.forEach { contact ->
                ListRow(
                    contact.name,
                    supporting = if (contact.name in
                        sounds.people
                    ) {
                        sounds.summaryFor(contact.name)
                    } else {
                        "Same as everyone"
                    },
                    leading = { Avatar(contact.name) },
                    onClick = {
                        state.person = contact.name
                        navigator.open(Page.ContactSound)
                    },
                )
            }
        }
        Footnote("Your phone’s silent and Do Not Disturb settings should always come first.")
    }
}

private fun RingMode.icon() = when (this) {
    RingMode.Both -> Icons.Rounded.NotificationsActive
    RingMode.Ring -> Icons.AutoMirrored.Rounded.VolumeUp
    RingMode.Vibrate -> Icons.Rounded.Vibration
    RingMode.Silent -> Icons.Rounded.NotificationsOff
}

@Composable
private fun ContactSound(navigator: Navigator, modifier: Modifier) {
    val state = LocalAppState.current
    val sounds = state.sounds
    val person = state.person
    val own = sounds.people[person]
    val mode = sounds.modeFor(person)
    val tone = sounds.toneFor(person)
    val pattern = sounds.patternFor(person)
    val vibrates = mode == RingMode.Both || mode == RingMode.Vibrate
    val preview = rememberPreview { key -> pattern.takeIf { key == "person:$person" && vibrates } }
    val playing = preview.key == "person:$person" && mode != RingMode.Silent
    fun choose(page: Page) {
        preview.stop()
        state.soundTarget = person
        navigator.open(page)
    }
    fun setMode(next: RingMode?) {
        preview.stop()
        sounds.change(person) { it.copy(mode = next) }
    }

    SoundScaffold("${firstName(person)}’s sound", navigator, modifier) { short ->
        Column(
            Modifier.fillMaxWidth().padding(top = 8.dp, bottom = if (short) 8.dp else 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Avatar(person, size = if (short) 56.dp else 84.dp, shaped = true)
            Text(
                sounds.summaryFor(person),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        SegmentedGroup(groupSpacing, title = "When they call") {
            PickRow(
                selected = own?.mode == null,
                title = "Same as everyone",
                supporting = sounds.mode.label,
                onPick = { setMode(null) },
            )
            RingMode.entries.forEach { choice ->
                PickRow(
                    selected = own?.mode == choice,
                    title = choice.label,
                    onPick = { setMode(choice) },
                    extra = {
                        Icon(
                            choice.icon(),
                            contentDescription = null,
                            modifier = Modifier.padding(end = 12.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                )
            }
        }
        SegmentedGroup(groupSpacing) {
            ListRow(
                "Ringtone",
                supporting = (if (own?.toneId == null) "Same as everyone · " else "") + tone.name,
                icon = Icons.Rounded.MusicNote,
                trailing = { Chevron() },
                onClick = { choose(Page.Ringtones) },
            )
            ListRow(
                "Vibration",
                supporting = (if (own?.patternId == null) "Same as everyone · " else "") + pattern.name,
                icon = Icons.Rounded.Vibration,
                trailing = { Chevron() },
                onClick = { choose(Page.Vibration) },
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionButton(
                text = when {
                    playing -> "Stop"
                    mode == RingMode.Silent -> "Silent"
                    else -> "Try it"
                },
                onClick = { preview.toggle("person:$person") },
                modifier = Modifier.weight(1f),
                icon = if (playing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                style = ActionStyle.Filled,
                size = ActionSize.Medium,
                enabled = mode != RingMode.Silent,
            )
            if (own != null) {
                ActionButton(
                    text = "Reset",
                    onClick = {
                        preview.stop()
                        sounds.people.remove(person)
                    },
                    modifier = Modifier.weight(1f),
                    icon = Icons.Rounded.RestartAlt,
                    size = ActionSize.Medium,
                )
            }
        }
        if (playing) {
            if (vibrates) Dots(pattern.steps, preview.step, Modifier.padding(top = 16.dp))
            Footnote("Preview only. Sound and vibration playback arrive later.", announce = true)
        }
    }
}
