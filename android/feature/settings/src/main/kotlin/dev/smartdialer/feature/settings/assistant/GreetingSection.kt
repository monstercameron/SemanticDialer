package dev.smartdialer.feature.settings.assistant

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.smartdialer.feature.settings.R
import dev.smartdialer.feature.settings.common.BlockGap
import dev.smartdialer.feature.settings.common.RadioRow
import dev.smartdialer.model.Greeting
import dev.smartdialer.model.GreetingKind
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.format.rememberDurationFormat

/** The words that differ between the greeting for everyone and the one for contacts. */
private class SlotText(val title: Int, val play: Int, val pause: Int, val record: Int, val field: Int)

private fun textOf(slot: GreetingSlot): SlotText = when (slot) {
    GreetingSlot.Everyone -> SlotText(
        R.string.settings_message_greeting,
        R.string.settings_message_play_description,
        R.string.settings_message_pause_description,
        R.string.settings_message_record_action,
        R.string.settings_message_greeting_field,
    )

    GreetingSlot.Contacts -> SlotText(
        R.string.settings_message_contacts_greeting,
        R.string.settings_message_contacts_play_description,
        R.string.settings_message_contacts_pause_description,
        R.string.settings_message_contacts_record_action,
        R.string.settings_message_contacts_greeting_field,
    )
}

/** One greeting: whose voice, the typed words, and the record button. */
@Composable
internal fun GreetingSection(
    slot: GreetingSlot,
    state: TakeMessageState,
    model: TakeMessageViewModel,
    onRecord: (GreetingSlot) -> Unit,
) {
    val greeting = state.settings.greeting(slot)
    val words = textOf(slot)
    // The group holds only the two choices, so it is the radio group.
    SegmentedGroup(Modifier.selectableGroup(), title = stringResource(words.title)) {
        RecordedRow(
            greeting,
            playing = state.audio.playing == slot,
            words = words,
            canPlay = model.canRecord,
            onSelect = { model.setKind(slot, GreetingKind.Recorded) },
            onPlay = { model.togglePlaying(slot) },
        )
        RadioRow(
            stringResource(R.string.settings_message_spoken),
            supporting = stringResource(R.string.settings_message_spoken_supporting),
            selected = greeting.kind == GreetingKind.Spoken,
            onClick = { model.setKind(slot, GreetingKind.Spoken) },
        )
    }
    if (greeting.kind == GreetingKind.Spoken) {
        // The field keeps its own text, so that typing never waits for the save to come back.
        var text by rememberSaveable(slot) { mutableStateOf(greeting.text) }
        OutlinedTextField(
            text,
            {
                text = it
                model.setText(slot, it)
            },
            Modifier.fillMaxWidth().padding(bottom = BlockGap),
            label = { Text(stringResource(words.field)) },
            minLines = 2,
        )
    }
    val active = state.audio.recording == slot
    val timer = rememberDurationFormat().clock(state.audio.recorded)
    ActionButton(
        if (active) stringResource(R.string.settings_message_stop_action, timer) else stringResource(words.record),
        onClick = { onRecord(slot) },
        modifier = Modifier.fillMaxWidth().padding(bottom = BlockGap),
        icon = if (active) Icons.Rounded.Stop else Icons.Rounded.Mic,
        style = ActionStyle.Filled,
        size = ActionSize.Medium,
        enabled = model.canRecord && (state.audio.recording == null || active),
    )
}

@Composable
private fun RecordedRow(
    greeting: Greeting,
    playing: Boolean,
    words: SlotText,
    canPlay: Boolean,
    onSelect: () -> Unit,
    onPlay: () -> Unit,
) {
    val title = stringResource(R.string.settings_message_recorded)
    val format = rememberDurationFormat()
    val length = greeting.recordingLength
    RadioRow(
        title,
        supporting = length?.let(format::clock) ?: stringResource(R.string.settings_message_not_recorded),
        selected = greeting.kind == GreetingKind.Recorded,
        onClick = onSelect,
        // A timer such as "0:09" does not read well, so the length is said in words.
        description = length?.let {
            stringResource(R.string.settings_message_recorded_description, title, format.spoken(it))
        },
        trailing = length?.takeIf { canPlay }?.let {
            {
                IconButton(onClick = onPlay) {
                    Icon(
                        if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(if (playing) words.pause else words.play),
                    )
                }
            }
        },
    )
}
