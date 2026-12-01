package dev.smartdialer.feature.sound

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.data.LocalAppState
import dev.smartdialer.ui.data.VibrationPattern
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

private val groupSpacing = Modifier.padding(bottom = 16.dp)

@Composable
internal fun Ringtones(navigator: Navigator, modifier: Modifier) {
    val state = LocalAppState.current
    val sounds = state.sounds
    val target = state.soundTarget
    val own = if (target != null) sounds.people[target]?.toneId else sounds.toneId
    val preview = rememberPreview()
    val title = if (target != null) "Ringtone for ${firstName(target)}" else "Ringtone"

    SoundScaffold(title, navigator, modifier) {
        if (target != null) {
            SegmentedGroup(groupSpacing) {
                PickRow(selected = own == null, title = "Same as everyone", onPick = { state.pickTone(null) })
            }
        }
        SegmentedGroup(groupSpacing, title = "Your sounds") {
            ListRow(
                "Add a sound file",
                modifier = Modifier.semantics(mergeDescendants = true) { disabled() },
                supporting = "Not available yet. Songs and recordings from your device arrive later.",
                icon = Icons.Rounded.LibraryMusic,
            )
        }
        SegmentedGroup(groupSpacing, title = "Built in") {
            sounds.tones.forEach { tone ->
                val playing = preview.key == tone.id
                PickRow(
                    selected = own == tone.id,
                    title = tone.name,
                    supporting = if (playing) "Preview only · playback arrives later" else null,
                    onPick = { state.pickTone(tone.id) },
                    playing = playing,
                    onPlay = { preview.toggle(tone.id) },
                )
            }
        }
    }
}

@Composable
internal fun Vibration(navigator: Navigator, modifier: Modifier) {
    val state = LocalAppState.current
    val sounds = state.sounds
    val target = state.soundTarget
    val own = if (target != null) sounds.people[target]?.patternId else sounds.patternId
    val preview = rememberPreview { key -> sounds.patterns.firstOrNull { it.id == key } }
    val title = if (target != null) "Vibration for ${firstName(target)}" else "Vibration"
    fun edit(id: String?) {
        preview.stop()
        state.patternId = id
        navigator.open(Page.VibrationEditor)
    }

    @Composable
    fun PatternRow(pattern: VibrationPattern) {
        val playing = preview.key == pattern.id
        PickRow(
            selected = own == pattern.id,
            title = pattern.name,
            supporting = if (playing) "Preview only · playback arrives later" else null,
            below = { Dots(pattern.steps, if (playing) preview.step else -1) },
            onPick = { state.pickPattern(pattern.id) },
            playing = playing,
            onPlay = { preview.toggle(pattern.id) },
            extra = {
                IconButton(onClick = { edit(pattern.id) }) {
                    Icon(
                        if (pattern.builtIn) Icons.Rounded.ContentCopy else Icons.Rounded.Edit,
                        contentDescription = if (pattern.builtIn) "Copy ${pattern.name}" else "Edit ${pattern.name}",
                    )
                }
            },
        )
    }

    SoundScaffold(title, navigator, modifier) {
        if (target != null) {
            SegmentedGroup(groupSpacing) {
                PickRow(selected = own == null, title = "Same as everyone", onPick = { state.pickPattern(null) })
            }
        }
        ActionButton(
            text = "Make a vibration melody",
            onClick = { edit(null) },
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 16.dp),
            icon = Icons.Rounded.Add,
            style = ActionStyle.Filled,
            size = ActionSize.Medium,
        )
        if (sounds.customPatterns.isNotEmpty()) {
            SegmentedGroup(groupSpacing, title = "Yours") {
                sounds.customPatterns.forEach { PatternRow(it) }
            }
        }
        SegmentedGroup(groupSpacing, title = "Built in") {
            sounds.builtInPatterns.forEach { PatternRow(it) }
        }
        Footnote("Playing shows the moving step. Vibration playback arrives later.")
    }
}
