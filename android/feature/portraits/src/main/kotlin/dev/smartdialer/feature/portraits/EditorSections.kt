@file:OptIn(ExperimentalLayoutApi::class)

package dev.smartdialer.feature.portraits

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.smartdialer.domain.data.defaultPortrait
import dev.smartdialer.model.LetterStyle
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.PortraitType
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.Avatar
import dev.smartdialer.ui.components.AvatarSubject
import dev.smartdialer.ui.components.Banner
import dev.smartdialer.ui.components.BannerKind
import dev.smartdialer.ui.components.ConnectedChoice
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.components.SwitchRow

/** Typography, built-in backgrounds and how the name is written. */
@Composable
internal fun StyleSection(portrait: Portrait, name: String, actions: EditorActions) {
    val typography = portrait.type == PortraitType.Typography
    SectionLabel(
        stringResource(if (typography) R.string.portraits_typography else R.string.portraits_typography_or),
    )
    // A background or picture replaced the person's own color, so typography starts from it again.
    val typeSeed = if (typography) portrait.seedColor else defaultPortrait(portrait.person).seedColor
    LayoutChoices(portrait, name, typeSeed) { actions.useTypography(it, typeSeed) }
    if (typography) {
        SeedChoices(portrait.seedColor) { actions.useTypography(portrait.layout, it) }
    }

    SectionLabel(stringResource(R.string.portraits_backgrounds))
    PresetChoices(portrait.preset.takeIf { portrait.type == PortraitType.Preset }, actions::usePreset)

    SectionLabel(stringResource(if (typography) R.string.portraits_letter_style else R.string.portraits_name))
    val letters = LetterStyle.entries.map { it to stringResource(it.label) }
    ConnectedChoice(
        choices = letters,
        selected = portrait.letterStyle,
        onSelect = { style -> actions.change { it.copy(letterStyle = style) } },
        modifier = Modifier.fillMaxWidth(),
    )
    if (!typography) {
        ConnectedChoice(
            choices = listOf(
                false to stringResource(R.string.portraits_name_top),
                true to stringResource(R.string.portraits_name_bottom),
            ),
            selected = portrait.nameAtBottom,
            onSelect = { bottom -> actions.change { it.copy(nameAtBottom = bottom) } },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
    }
}

/**
 * How the portrait behaves when the person calls. A video with sound can be heard in place of the
 * ringtone; the choice also stays in sight while it is on, so that it can always be turned off.
 */
@Composable
internal fun CallSwitches(portrait: Portrait, picture: PictureStatus, actions: EditorActions) {
    val video = portrait.media?.takeIf { portrait.type == PortraitType.Video }
    val hasSound = (picture as? PictureStatus.Ready)?.details?.hasSound
    SegmentedGroup(
        Modifier.fillMaxWidth().padding(top = 20.dp),
        title = stringResource(R.string.portraits_when_they_call),
    ) {
        if (video != null && (video.useVideoSound || hasSound == true)) {
            SwitchRow(
                title = stringResource(R.string.portraits_video_sound),
                checked = video.useVideoSound,
                onCheckedChange = { on ->
                    actions.change { it.copy(media = it.media?.copy(useVideoSound = on)) }
                },
                supporting = stringResource(R.string.portraits_video_sound_note),
                icon = Icons.AutoMirrored.Rounded.VolumeUp,
            )
        }
        SwitchRow(
            title = stringResource(R.string.portraits_full_screen),
            checked = portrait.fullScreen,
            onCheckedChange = { on -> actions.change { it.copy(fullScreen = on) } },
            supporting = stringResource(R.string.portraits_full_screen_note),
            icon = Icons.Rounded.Fullscreen,
        )
        SwitchRow(
            title = stringResource(R.string.portraits_match_colors),
            checked = portrait.matchColors,
            onCheckedChange = { on -> actions.change { it.copy(matchColors = on) } },
            icon = Icons.Rounded.Palette,
        )
        SwitchRow(
            title = stringResource(R.string.portraits_keep_behind),
            checked = portrait.keepDuringCall,
            onCheckedChange = { on -> actions.change { it.copy(keepDuringCall = on) } },
            icon = Icons.Rounded.Call,
        )
    }
    if (video != null && hasSound == false) Footnote(stringResource(R.string.portraits_video_silent))
}

@Composable
internal fun EditorButtons(canReset: Boolean, onPreviewCall: () -> Unit, onContact: () -> Unit, onReset: () -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth().padding(top = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ActionButton(
            text = stringResource(R.string.portraits_preview_call_action),
            onClick = onPreviewCall,
            modifier = Modifier.weight(1f),
            icon = Icons.Rounded.Visibility,
            size = ActionSize.Medium,
        )
        ActionButton(
            text = stringResource(R.string.portraits_contact_action),
            onClick = onContact,
            modifier = Modifier.weight(1f),
            icon = Icons.Rounded.Person,
            size = ActionSize.Medium,
        )
        if (canReset) {
            ActionButton(
                text = stringResource(R.string.portraits_reset_action),
                onClick = onReset,
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.RestartAlt,
                size = ActionSize.Medium,
            )
        }
    }
}

/**
 * The contact picture and the saved choice to use the portrait for it.
 */
@Composable
internal fun ContactPicture(
    name: String,
    state: EditorState,
    permissionPending: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(top = 16.dp).semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(name, size = 56.dp, subject = state.person?.let { AvatarSubject(it.id) })
        Text(
            stringResource(R.string.portraits_contact_picture),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (state.offersContactPicture) {
        SwitchRow(
            title = stringResource(R.string.portraits_contact_use_action),
            checked = state.portrait?.useAsContactPicture == true,
            onCheckedChange = onChange,
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            icon = Icons.Rounded.AccountCircle,
            enabled = !permissionPending && !state.importing && state.contactPicture != ContactPictureStatus.Saving,
        )
    }
    when (val status = state.contactPicture) {
        ContactPictureStatus.Idle -> Unit

        ContactPictureStatus.Saving -> Footnote(stringResource(R.string.portraits_contact_saving))

        is ContactPictureStatus.Saved -> Banner(
            stringResource(status.message),
            Icons.Rounded.CheckCircle,
            Modifier.padding(top = 12.dp),
        )

        is ContactPictureStatus.Failed -> Banner(
            stringResource(status.problem.message),
            Icons.Rounded.ErrorOutline,
            Modifier.padding(top = 12.dp),
            kind = BannerKind.Warning,
        )
    }
}

/** Asks before something that cannot be undone here: [note] says what it does. */
@Composable
internal fun ConfirmDialog(
    @StringRes title: Int,
    @StringRes confirm: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    @StringRes note: Int = R.string.portraits_delete_note,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = { Text(stringResource(note)) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onConfirm()
            }) { Text(stringResource(confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.portraits_cancel_action)) }
        },
    )
}

@Composable
internal fun SectionLabel(text: String) {
    Text(
        text,
        modifier = Modifier
            .padding(start = 8.dp, top = 20.dp, end = 8.dp, bottom = 8.dp)
            .semantics { heading() },
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
internal fun Footnote(text: String) {
    Text(
        text,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(top = 8.dp),
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
