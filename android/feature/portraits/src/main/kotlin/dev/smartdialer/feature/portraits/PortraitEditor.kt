package dev.smartdialer.feature.portraits

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.smartdialer.model.Person
import dev.smartdialer.model.Portrait
import dev.smartdialer.ui.a11y.Announcement
import dev.smartdialer.ui.components.DialerTopBar
import dev.smartdialer.ui.components.LoadingShape
import dev.smartdialer.ui.format.isolate

private val PreviewHeight = 340.dp

/** The name a portrait draws: the person's name, or their number when no name is known. */
internal val Person.portraitName: String
    get() = name ?: numbers.firstOrNull()?.number?.raw.orEmpty()

internal fun firstName(name: String): String = name.substringBefore(' ')

/** Changes one person's portrait. Without [onChoose], files cannot be chosen yet. */
@Composable
internal fun PortraitEditor(
    state: EditorState,
    pictures: PortraitPictures?,
    actions: EditorActions,
    onChoose: (() -> Unit)?,
    onBack: () -> Unit,
    onPreviewCall: () -> Unit,
    onContact: () -> Unit,
    modifier: Modifier = Modifier,
    /** Changes the choice. For real contacts, enabling has already been confirmed. */
    onContactPicture: (Boolean) -> Unit = {},
    sample: Boolean = false,
    contactPermissionPending: Boolean = false,
) {
    val person = state.person
    val portrait = state.portrait
    if (person == null || portrait == null) {
        if (state.loading) {
            Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingShape() }
        } else {
            EditorMessage(stringResource(R.string.portraits_editor_unknown), onBack, modifier)
        }
        return
    }
    val name = person.portraitName
    val contact = state.contactPicture
    val announced = when {
        state.importing -> stringResource(R.string.portraits_copying)
        state.problem != null -> stringResource(state.problem.message)
        contact is ContactPictureStatus.Failed -> stringResource(contact.problem.message)
        contact is ContactPictureStatus.Saved -> stringResource(contact.message)
        state.picture == PictureStatus.Missing -> stringResource(R.string.portraits_file_missing)
        else -> ""
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        // On a short page the preview gives up height so the controls are close below it.
        val previewHeight = if (maxHeight < ShortPage) {
            (maxHeight - 120.dp).coerceIn(160.dp, PreviewHeight)
        } else {
            PreviewHeight
        }
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            DialerTopBar(
                title = stringResource(R.string.portraits_editor_title, isolate(firstName(name))),
                modifier = Modifier.widthIn(max = PageWidth).fillMaxWidth(),
                onBack = onBack,
            )
            // Another person starts at the top again.
            key(portrait.person) {
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    EditorContent(
                        state,
                        portrait,
                        name,
                        previewHeight,
                        pictures,
                        actions,
                        onChoose,
                        onPreviewCall,
                        onContact,
                        onContactPicture,
                        sample,
                        contactPermissionPending,
                    )
                }
            }
        }
        Announcement(announced)
    }
}

/**
 * Which change waits for a yes: one that deletes the app's copy of a picture, or one that changes
 * the phone's contact.
 */
private enum class Confirm { Remove, Reset, ContactPicture }

@Composable
private fun EditorContent(
    state: EditorState,
    portrait: Portrait,
    name: String,
    previewHeight: Dp,
    pictures: PortraitPictures?,
    actions: EditorActions,
    onChoose: (() -> Unit)?,
    onPreviewCall: () -> Unit,
    onContact: () -> Unit,
    onContactPicture: (Boolean) -> Unit,
    sample: Boolean,
    contactPermissionPending: Boolean,
) {
    var confirming by rememberSaveable { mutableStateOf<Confirm?>(null) }
    Column(
        Modifier
            .widthIn(max = PageWidth)
            .fillMaxWidth()
            .padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 20.dp),
    ) {
        EditorPreview(
            state,
            portrait,
            name,
            pictures,
            actions,
            previewHeight,
            Modifier.align(Alignment.CenterHorizontally),
        )
        SectionLabel(stringResource(R.string.portraits_editor_crops))
        CropShapes(portrait, name, pictures)
        PictureSection(state, portrait, actions, onChoose, onRemove = { confirming = Confirm.Remove })
        StyleSection(portrait, name, actions)
        CallSwitches(portrait, state.picture, actions)
        EditorButtons(
            canReset = state.custom,
            onPreviewCall = onPreviewCall,
            onContact = onContact,
            // Only a reset that deletes a picture needs a yes.
            onReset = { if (portrait.media == null) actions.reset() else confirming = Confirm.Reset },
        )
        ContactPicture(name, state, contactPermissionPending) { enabled ->
            if (enabled && !sample) confirming = Confirm.ContactPicture else onContactPicture(enabled)
        }
    }
    when (confirming) {
        Confirm.Remove -> ConfirmDialog(
            title = R.string.portraits_remove_title,
            confirm = R.string.portraits_remove_confirm,
            onConfirm = actions::removePicture,
            onDismiss = { confirming = null },
        )

        Confirm.Reset -> ConfirmDialog(
            title = R.string.portraits_reset_title,
            confirm = R.string.portraits_reset_confirm,
            onConfirm = actions::reset,
            onDismiss = { confirming = null },
        )

        Confirm.ContactPicture -> ConfirmDialog(
            title = R.string.portraits_contact_title,
            confirm = R.string.portraits_contact_confirm,
            onConfirm = { onContactPicture(true) },
            onDismiss = { confirming = null },
            note = R.string.portraits_contact_note,
        )

        null -> Unit
    }
}

/** The editor when there is nothing to edit. */
@Composable
internal fun EditorMessage(message: String, onBack: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        DialerTopBar(
            title = stringResource(R.string.portraits_editor_title_plain),
            modifier = Modifier.widthIn(max = PageWidth).fillMaxWidth(),
            onBack = onBack,
        )
        Text(
            message,
            modifier = Modifier.widthIn(max = PageWidth).padding(24.dp),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
