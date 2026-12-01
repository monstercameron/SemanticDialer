package dev.smartdialer.feature.sound.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.sound.Footnote
import dev.smartdialer.feature.sound.R
import dev.smartdialer.feature.sound.SaveFailure
import dev.smartdialer.feature.sound.SectionLabel
import dev.smartdialer.feature.sound.SoundScaffold
import dev.smartdialer.feature.sound.soundName
import dev.smartdialer.ui.a11y.Announcement
import dev.smartdialer.ui.a11y.rememberAnimationsRemoved
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.ConnectedChoice
import dev.smartdialer.ui.format.isolate

private val speeds = listOf(
    180 to R.string.sound_editor_speed_slow,
    DEFAULT_STEP_MILLIS to R.string.sound_editor_speed_medium,
    85 to R.string.sound_editor_speed_fast,
)
private val lengths = listOf(
    DEFAULT_LENGTH to R.string.sound_editor_length_short,
    32 to R.string.sound_editor_length_long,
)
private val brushes = listOf(
    1 to R.string.sound_editor_strength_soft,
    2 to R.string.sound_editor_strength_medium,
    DEFAULT_BRUSH to R.string.sound_editor_strength_strong,
)

@Composable
private fun suggestedName(suggested: SuggestedName): String = when (suggested) {
    is SuggestedName.New -> stringResource(R.string.sound_editor_new_name, suggested.number)
    is SuggestedName.CopyOf -> stringResource(R.string.sound_editor_copy_name, soundName(suggested.source))
    is SuggestedName.Kept -> suggested.name
}

@Composable
private fun choices(values: List<Pair<Int, Int>>) = values.map { (value, label) -> value to stringResource(label) }

/** The editor. [largeTargets] makes every step at least 48 dp wide, for a screen reader. */
@Composable
internal fun VibrationEditorScreen(
    state: EditorState?,
    actions: EditorActions,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    largeTargets: Boolean = rememberTouchExploration(),
) {
    SoundScaffold(stringResource(R.string.sound_editor_title), onBack, modifier) { short ->
        if (state == null) return@SoundScaffold
        val removed = rememberAnimationsRemoved()
        val playing = state.preview.key == DRAFT_KEY
        // Held here so that typing never waits for the view model, which would move the cursor.
        var typed by remember(state.suggested) { mutableStateOf(state.name) }
        val name = typed ?: suggestedName(state.suggested)
        OutlinedTextField(
            value = name,
            onValueChange = {
                typed = it
                actions.setName(it)
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.sound_editor_name)) },
            singleLine = true,
        )
        StepGrid(
            steps = state.steps,
            brush = state.brush,
            current = if (playing && !removed) state.preview.step else -1,
            cellHeight = if (short) 48.dp else 72.dp,
            largeTargets = largeTargets,
            actions = actions,
            modifier = Modifier.padding(top = 8.dp),
        )
        SectionLabel(stringResource(R.string.sound_editor_brush))
        ConnectedChoice(
            choices = choices(brushes),
            selected = state.brush,
            onSelect = actions::setBrush,
            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
        )
        TapPad(state.recording, if (short) 80.dp else 112.dp, actions::press, actions::lift)
        RecordingAnnouncement(state.recording)
        SectionLabel(stringResource(R.string.sound_editor_speed))
        ConnectedChoice(
            choices = choices(speeds),
            selected = state.stepMillis,
            onSelect = actions::setSpeed,
            modifier = Modifier.fillMaxWidth(),
        )
        SectionLabel(stringResource(R.string.sound_editor_length))
        ConnectedChoice(
            choices = choices(lengths),
            selected = state.steps.size,
            onSelect = actions::setLength,
            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
        )
        EditorButtons(state, name, actions)
    }
}

/** What following the ringtone is doing or came to, if anything. */
@Composable
private fun followText(state: EditorState): String? = when (val result = state.followed) {
    null -> if (state.following) stringResource(R.string.sound_editor_following) else null
    is Followed.Made -> stringResource(R.string.sound_editor_followed, isolate(soundName(result.tone)))
    Followed.Silent -> stringResource(R.string.sound_editor_follow_silent)
    Followed.Unreadable -> stringResource(R.string.sound_editor_follow_failed)
}

/** Tells a screen reader when a rhythm starts and stops being recorded. */
@Composable
private fun RecordingAnnouncement(recording: Boolean) {
    var recorded by remember { mutableStateOf(false) }
    if (recording) recorded = true
    Announcement(
        when {
            recording -> stringResource(R.string.sound_editor_recording_started)
            recorded -> stringResource(R.string.sound_editor_recording_ended)
            else -> ""
        },
    )
}

@Composable
private fun ColumnScope.EditorButtons(state: EditorState, name: String, actions: EditorActions) {
    val playing = state.preview.key == DRAFT_KEY
    val unnamed = stringResource(R.string.sound_editor_unnamed)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionButton(
            text = stringResource(R.string.sound_editor_follow),
            onClick = actions::follow,
            modifier = Modifier.weight(1f),
            icon = Icons.Rounded.GraphicEq,
            size = ActionSize.Medium,
            enabled = !state.following,
        )
        ActionButton(
            text = stringResource(R.string.sound_editor_clear),
            onClick = actions::clear,
            modifier = Modifier.weight(1f),
            icon = Icons.AutoMirrored.Rounded.Backspace,
            size = ActionSize.Medium,
        )
    }
    followText(state)?.let { Footnote(it, announce = true) }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionButton(
            text = stringResource(if (playing) R.string.sound_editor_stop else R.string.sound_editor_play),
            onClick = actions::togglePlay,
            modifier = Modifier.weight(1f),
            icon = if (playing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
            size = ActionSize.Medium,
        )
        ActionButton(
            text = stringResource(R.string.sound_editor_save),
            onClick = { actions.save(name.trim().ifEmpty { unnamed }) },
            modifier = Modifier.weight(1f),
            icon = Icons.Rounded.Check,
            style = ActionStyle.Filled,
            size = ActionSize.Medium,
        )
    }
    state.preview.notice?.let { Footnote(stringResource(it.text), announce = true) }
    SaveFailure(state.saveFailed)
    if (state.mine) {
        Spacer(Modifier.height(16.dp))
        ActionButton(
            text = stringResource(R.string.sound_editor_delete),
            onClick = actions::delete,
            modifier = Modifier.fillMaxWidth(),
            icon = Icons.Rounded.Delete,
            size = ActionSize.Medium,
        )
    }
}
