package dev.smartdialer.feature.sound

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.sound.model.SoundsState
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.RingMode
import dev.smartdialer.ui.components.Avatar
import dev.smartdialer.ui.components.ConnectedChoice
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.components.SwitchRow

private val groupSpacing = Modifier.padding(bottom = 16.dp)

@Composable
internal fun Chevron() = Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null)

/** What the page of everyone's choices can ask for. */
internal class SoundsActions(
    val mode: (RingMode) -> Unit = {},
    val startQuiet: (Boolean) -> Unit = {},
    val ringtone: () -> Unit = {},
    val vibration: () -> Unit = {},
    val person: (PersonId) -> Unit = {},
    val showMore: () -> Unit = {},
)

@Composable
internal fun SoundsScreen(
    state: SoundsState?,
    actions: SoundsActions,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    SoundScaffold(stringResource(R.string.sound_sounds_title), onBack, modifier) {
        if (state == null) return@SoundScaffold
        SectionLabel(stringResource(R.string.sound_sounds_when_calling))
        ConnectedChoice(
            choices = RingMode.entries.map { it to stringResource(it.shortLabel) },
            selected = state.mode,
            onSelect = actions.mode,
            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
        )
        SaveFailure(state.saveFailed)
        SegmentedGroup(groupSpacing, title = stringResource(R.string.sound_sounds_for_everyone)) {
            ListRow(
                stringResource(R.string.sound_ringtone),
                supporting = soundName(state.everyone.tone),
                icon = Icons.Rounded.MusicNote,
                trailing = { Chevron() },
                onClick = actions.ringtone,
            )
            ListRow(
                stringResource(R.string.sound_vibration),
                supporting = soundName(state.everyone.pattern),
                icon = Icons.Rounded.Vibration,
                trailing = { Chevron() },
                onClick = actions.vibration,
            )
            SwitchRow(
                stringResource(R.string.sound_sounds_start_quiet),
                checked = state.startQuiet,
                onCheckedChange = actions.startQuiet,
                icon = Icons.AutoMirrored.Rounded.TrendingUp,
            )
        }
        val title = pluralStringResource(R.plurals.sound_sounds_per_person, state.changed, state.changed)
        SegmentedGroup(groupSpacing, title = title) {
            state.people.forEach { person ->
                ListRow(
                    person.name,
                    supporting = person.own?.let { summaryText(it) }
                        ?: stringResource(R.string.sound_same_as_everyone),
                    leading = { Avatar(person.name) },
                    onClick = { actions.person(person.id) },
                )
            }
            if (state.morePeople) {
                ListRow(
                    stringResource(R.string.sound_sounds_show_more),
                    icon = Icons.Rounded.ExpandMore,
                    onClick = actions.showMore,
                )
            }
        }
        Footnote(stringResource(R.string.sound_sounds_footnote))
        Footnote(stringResource(R.string.sound_sounds_footnote_android_rings))
    }
}
