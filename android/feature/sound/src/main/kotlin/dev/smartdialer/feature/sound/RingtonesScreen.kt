package dev.smartdialer.feature.sound

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.sound.model.RingtonesState
import dev.smartdialer.feature.sound.model.ToneRow
import dev.smartdialer.feature.sound.model.plain
import dev.smartdialer.model.ToneId
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.format.isolate

private val groupSpacing = Modifier.padding(bottom = 16.dp)

/** What the ringtone picker can ask for. */
internal class RingtonesActions(
    val pick: (ToneId?) -> Unit = {},
    val play: (ToneRow) -> Unit = {},
    val addFile: () -> Unit = {},
    val removeFile: (ToneRow) -> Unit = {},
)

@Composable
internal fun RingtonesScreen(
    state: RingtonesState?,
    actions: RingtonesActions,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    /** The phone has no app that can pick a file. */
    noPicker: Boolean = false,
) {
    val person = state?.personName
    val title = if (person != null) {
        stringResource(R.string.sound_ringtones_title_person, isolate(firstName(person)))
    } else {
        stringResource(R.string.sound_ringtones_title)
    }

    // The file the user is asked about before it is removed.
    var removing by remember { mutableStateOf<ToneRow?>(null) }
    removing?.let { row ->
        RemoveDialog(
            name = soundName(row.name),
            onRemove = {
                removing = null
                actions.removeFile(row)
            },
            onDismiss = { removing = null },
        )
    }

    SoundScaffold(title, onBack, modifier) {
        if (state == null) return@SoundScaffold
        SaveFailure(state.saveFailed)
        if (state.forPerson) {
            SegmentedGroup(groupSpacing) {
                PickRow(
                    selected = state.chosen == null,
                    title = stringResource(R.string.sound_same_as_everyone),
                    onPick = { actions.pick(null) },
                )
            }
        }
        SegmentedGroup(groupSpacing, title = stringResource(R.string.sound_group_yours_files)) {
            if (state.chosenMissing) {
                PickRow(
                    selected = true,
                    title = stringResource(R.string.sound_not_found),
                    supporting = stringResource(R.string.sound_ringtones_missing),
                    onPick = {},
                )
            }
            state.files.forEach { ToneChoice(state, it, actions, onRemove = { removing = it }) }
            ListRow(
                stringResource(R.string.sound_ringtones_add_file),
                supporting = stringResource(R.string.sound_ringtones_add_file_supporting),
                icon = Icons.Rounded.LibraryMusic,
                onClick = actions.addFile,
            )
        }
        if (state.addFailed) Footnote(stringResource(R.string.sound_ringtones_add_failed), announce = true)
        if (state.removeFailed) Footnote(stringResource(R.string.sound_ringtones_remove_failed), announce = true)
        if (noPicker) Footnote(stringResource(R.string.sound_ringtones_no_picker), announce = true)
        if (state.builtIn.isNotEmpty()) {
            SegmentedGroup(groupSpacing, title = stringResource(R.string.sound_group_built_in)) {
                state.builtIn.forEach { ToneChoice(state, it, actions) }
            }
        }
        if (state.phone.isNotEmpty()) {
            SegmentedGroup(groupSpacing, title = stringResource(R.string.sound_group_phone)) {
                state.phone.forEach { ToneChoice(state, it, actions) }
            }
        }
    }
}

@Composable
private fun ToneChoice(
    state: RingtonesState,
    row: ToneRow,
    actions: RingtonesActions,
    onRemove: (() -> Unit)? = null,
) {
    val title = soundName(row.name)
    PickRow(
        selected = state.chosen == row.id.plain(),
        title = title,
        supporting = state.preview.noticeFor(row.id.value)?.let { stringResource(it.text) },
        announce = true,
        onPick = { actions.pick(row.id) },
        playing = state.preview.key == row.id.value,
        onPlay = { actions.play(row) },
        extra = onRemove?.let { remove ->
            {
                IconButton(onClick = remove) {
                    Icon(
                        Icons.Rounded.Delete,
                        contentDescription = stringResource(R.string.sound_ringtones_remove_description, title),
                    )
                }
            }
        },
    )
}

@Composable
private fun RemoveDialog(name: String, onRemove: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sound_ringtones_remove_title, isolate(name))) },
        text = { Text(stringResource(R.string.sound_ringtones_remove_text)) },
        confirmButton = {
            TextButton(onClick = onRemove) { Text(stringResource(R.string.sound_ringtones_remove_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.sound_ringtones_remove_cancel)) }
        },
    )
}
