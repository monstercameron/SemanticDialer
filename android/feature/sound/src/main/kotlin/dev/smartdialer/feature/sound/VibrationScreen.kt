package dev.smartdialer.feature.sound

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.sound.model.VibrationState
import dev.smartdialer.feature.sound.model.soundName
import dev.smartdialer.model.PatternId
import dev.smartdialer.model.VibrationPattern
import dev.smartdialer.ui.a11y.rememberAnimationsRemoved
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.format.isolate

private val groupSpacing = Modifier.padding(bottom = 16.dp)

/** What the melody list can ask for. [edit] takes null for a new melody. */
internal class VibrationActions(
    val pick: (PatternId?) -> Unit = {},
    val play: (VibrationPattern) -> Unit = {},
    val edit: (PatternId?) -> Unit = {},
)

@Composable
internal fun VibrationScreen(
    state: VibrationState?,
    actions: VibrationActions,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val person = state?.personName
    val title = if (person != null) {
        stringResource(R.string.sound_vibration_title_person, isolate(firstName(person)))
    } else {
        stringResource(R.string.sound_vibration_title)
    }
    val removed = rememberAnimationsRemoved()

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
        ActionButton(
            text = stringResource(R.string.sound_vibration_make),
            onClick = { actions.edit(null) },
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 16.dp),
            icon = Icons.Rounded.Add,
            style = ActionStyle.Filled,
            size = ActionSize.Medium,
        )
        if (state.yours.isNotEmpty()) {
            SegmentedGroup(groupSpacing, title = stringResource(R.string.sound_group_yours_melodies)) {
                state.yours.forEach { PatternRow(state, it, actions, removed) }
            }
        }
        if (state.builtIn.isNotEmpty()) {
            SegmentedGroup(groupSpacing, title = stringResource(R.string.sound_group_built_in)) {
                state.builtIn.forEach { PatternRow(state, it, actions, removed) }
            }
        }
        Footnote(
            stringResource(
                when {
                    !state.canVibrate -> R.string.sound_vibration_footnote_no_vibrator
                    !state.strengthControl -> R.string.sound_vibration_footnote_on_off
                    else -> R.string.sound_vibration_footnote
                },
            ),
        )
    }
}

@Composable
private fun PatternRow(state: VibrationState, pattern: VibrationPattern, actions: VibrationActions, still: Boolean) {
    val key = pattern.id.value
    val playing = state.preview.key == key
    val name = soundName(pattern.soundName)
    PickRow(
        selected = state.chosen == pattern.id,
        title = name,
        supporting = state.preview.noticeFor(key)?.let { stringResource(it.text) },
        announce = true,
        below = { Dots(pattern.steps, if (playing && !still) state.preview.step else -1) },
        onPick = { actions.pick(pattern.id) },
        playing = playing,
        onPlay = { actions.play(pattern) },
        extra = {
            IconButton(onClick = { actions.edit(pattern.id) }) {
                Icon(
                    if (pattern.builtIn) Icons.Rounded.ContentCopy else Icons.Rounded.Edit,
                    contentDescription = stringResource(
                        if (pattern.builtIn) {
                            R.string.sound_vibration_copy_description
                        } else {
                            R.string.sound_vibration_edit_description
                        },
                        name,
                    ),
                )
            }
        },
    )
}
