package dev.smartdialer.feature.sound

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PhoneInTalk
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.sound.model.ContactSoundState
import dev.smartdialer.feature.sound.ring.vibrates
import dev.smartdialer.model.PersonSound
import dev.smartdialer.model.RingMode
import dev.smartdialer.ui.a11y.rememberAnimationsRemoved
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.Avatar
import dev.smartdialer.ui.components.Banner
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.components.SwitchRow
import dev.smartdialer.ui.format.isolate
import dev.smartdialer.ui.format.rememberPhoneNumberFormat

private val groupSpacing = Modifier.padding(bottom = 16.dp)

private val RingMode.icon
    get() = when (this) {
        RingMode.Both -> Icons.Rounded.NotificationsActive
        RingMode.Ring -> Icons.AutoMirrored.Rounded.VolumeUp
        RingMode.Vibrate -> Icons.Rounded.Vibration
        RingMode.Silent -> Icons.Rounded.NotificationsOff
    }

/** What one person's page can ask for. */
internal class ContactSoundActions(
    val mode: (RingMode?) -> Unit = {},
    val ringThroughSilent: (Boolean) -> Unit = {},
    val ringtone: () -> Unit = {},
    val vibration: () -> Unit = {},
    val tryIt: () -> Unit = {},
    val reset: () -> Unit = {},
)

/** The page before anyone is chosen, such as a detail pane beside the list. */
@Composable
internal fun NobodyChosen(onBack: (() -> Unit)?, modifier: Modifier = Modifier) {
    SoundScaffold(stringResource(R.string.sound_contact_title_unknown), onBack, modifier) {
        Footnote(stringResource(R.string.sound_contact_choose))
    }
}

@Composable
internal fun ContactSoundScreen(
    state: ContactSoundState?,
    actions: ContactSoundActions,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    if (state == null) {
        SoundScaffold(stringResource(R.string.sound_contact_title_unknown), onBack, modifier) {}
        return
    }
    if (!state.found) {
        NobodyChosen(onBack, modifier)
        return
    }
    val format = rememberPhoneNumberFormat()
    val name = state.name ?: state.number?.let(format::display).orEmpty()
    val first = state.name?.let(::firstName) ?: name
    val title = stringResource(R.string.sound_contact_title, isolate(first))

    SoundScaffold(title, onBack, modifier) { short ->
        Column(
            Modifier.fillMaxWidth().padding(top = 8.dp, bottom = if (short) 8.dp else 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Avatar(state.name.orEmpty(), size = if (short) 56.dp else 84.dp, shaped = true)
            Text(
                summaryText(state.effective),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        SaveFailure(state.saveFailed)
        ModeChoices(state, actions.mode)
        RingThroughSilent(state, actions.ringThroughSilent)
        SoundRows(state, actions)
        if (state.videoSound) {
            Banner(stringResource(R.string.sound_contact_video_sound), Icons.Rounded.Movie, groupSpacing)
        }
        Buttons(state, actions)
        val removed = rememberAnimationsRemoved()
        if (state.playing && state.effective.mode.vibrates) {
            Dots(state.steps, if (removed) -1 else state.preview.step, Modifier.padding(top = 16.dp))
        }
        state.preview.notice?.let { Footnote(stringResource(it.text), announce = true) }
    }
}

@Composable
private fun ModeChoices(state: ContactSoundState, onMode: (RingMode?) -> Unit) {
    SegmentedGroup(groupSpacing, title = stringResource(R.string.sound_contact_when_they_call)) {
        PickRow(
            selected = state.own.mode == null,
            title = stringResource(R.string.sound_same_as_everyone),
            supporting = stringResource(state.everyoneMode.label),
            onPick = { onMode(null) },
        )
        RingMode.entries.forEach { choice ->
            PickRow(
                selected = state.own.mode == choice,
                title = stringResource(choice.label),
                onPick = { onMode(choice) },
                extra = {
                    Icon(
                        choice.icon,
                        contentDescription = null,
                        modifier = Modifier.padding(end = 12.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
            )
        }
    }
}

@Composable
private fun RingThroughSilent(state: ContactSoundState, onChange: (Boolean) -> Unit) {
    // Someone whose calls are set to Silent stays silent whatever the phone's switch says.
    val silent = state.effective.mode == RingMode.Silent
    SegmentedGroup(groupSpacing) {
        SwitchRow(
            stringResource(R.string.sound_contact_through_silent),
            checked = state.own.ringThroughSilent,
            onCheckedChange = onChange,
            supporting = stringResource(
                if (silent) {
                    R.string.sound_contact_through_silent_mode_silent
                } else {
                    R.string.sound_contact_through_silent_supporting
                },
            ),
            icon = Icons.Rounded.PhoneInTalk,
        )
    }
}

@Composable
private fun SoundRows(state: ContactSoundState, actions: ContactSoundActions) {
    @Composable
    fun value(own: Boolean, name: String) =
        if (own) name else stringResource(R.string.sound_same_as_everyone_value, isolate(name))

    SegmentedGroup(groupSpacing) {
        ListRow(
            stringResource(R.string.sound_ringtone),
            supporting = value(state.own.tone != null, soundName(state.effective.tone)),
            icon = Icons.Rounded.MusicNote,
            trailing = { Chevron() },
            onClick = actions.ringtone,
        )
        ListRow(
            stringResource(R.string.sound_vibration),
            supporting = value(state.own.pattern != null, soundName(state.effective.pattern)),
            icon = Icons.Rounded.Vibration,
            trailing = { Chevron() },
            onClick = actions.vibration,
        )
    }
}

@Composable
private fun Buttons(state: ContactSoundState, actions: ContactSoundActions) {
    val silent = state.effective.mode == RingMode.Silent
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionButton(
            text = stringResource(
                when {
                    state.playing -> R.string.sound_contact_stop
                    silent -> R.string.sound_contact_silent
                    else -> R.string.sound_contact_try
                },
            ),
            onClick = actions.tryIt,
            modifier = Modifier.weight(1f),
            icon = if (state.playing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
            style = ActionStyle.Filled,
            size = ActionSize.Medium,
            enabled = !silent,
        )
        if (state.own != PersonSound()) {
            ActionButton(
                text = stringResource(R.string.sound_contact_reset),
                onClick = actions.reset,
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.RestartAlt,
                size = ActionSize.Medium,
            )
        }
    }
}
