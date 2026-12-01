@file:OptIn(ExperimentalLayoutApi::class)

package dev.smartdialer.feature.portraits

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import dev.smartdialer.model.Framing
import dev.smartdialer.model.LetterStyle
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.PortraitType
import dev.smartdialer.model.ScreenShape
import dev.smartdialer.ui.a11y.rememberAnimationsRemoved
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.format.isolate

/**
 * The portrait in the shape of this window, as large as [maxHeight] and the page width allow. A
 * picture is framed here by dragging and pinching, and moving artwork can be paused.
 */
@Composable
internal fun EditorPreview(
    state: EditorState,
    portrait: Portrait,
    name: String,
    pictures: PortraitPictures?,
    actions: EditorActions,
    maxHeight: Dp,
    modifier: Modifier = Modifier,
) {
    val window = LocalWindowInfo.current.containerSize
    val ratio = if (window.width > 0 && window.height > 0) window.width.toFloat() / window.height else 0.46f
    val shape = screenShapeFor(window.width, window.height)
    var artwork by remember(portrait.media?.file) { mutableStateOf(CallArtwork.Name) }
    // A preview scrolled out of sight stops moving.
    var onScreen by remember { mutableStateOf(true) }
    val picture = (state.picture as? PictureStatus.Ready)?.details
    val pictureShown = portrait.type.usesFile && picture != null && artwork == CallArtwork.Picture
    val framing by rememberUpdatedState(portrait.media?.framingFor(shape) ?: Framing())
    val description = stringResource(R.string.portraits_editor_preview_description, isolate(firstName(name)))
    val showAll = portrait.media?.showAll == true
    val framingActions = if (pictureShown) framingAccessibilityActions(framing, actions, showAll) else emptyList()

    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(
            Modifier
                .widthIn(max = maxHeight * ratio)
                .fillMaxWidth()
                .aspectRatio(ratio)
                .onGloballyPositioned { onScreen = it.boundsInWindow().height > 0f }
                .clip(RoundedCornerShape(28.dp))
                .then(
                    if (pictureShown) {
                        Modifier.framingGestures(picture, { framing }, actions, showAll)
                    } else {
                        Modifier
                    },
                )
                .clearAndSetSemantics {
                    contentDescription = description
                    if (framingActions.isNotEmpty()) customActions = framingActions
                },
        ) {
            PortraitArtwork(
                portrait,
                name,
                pictures,
                Modifier.fillMaxSize(),
                playing = !state.paused && onScreen,
                shape = shape,
                onArtwork = { artwork = it },
            )
            // Typography artwork, also as a stand-in, already is the name.
            if (portrait.type == PortraitType.Preset || pictureShown) {
                PreviewName(
                    portrait,
                    name,
                    width = this.maxWidth,
                    modifier = Modifier
                        .align(if (portrait.nameAtBottom) Alignment.BottomCenter else Alignment.TopCenter)
                        .padding(start = 8.dp, top = 20.dp, end = 8.dp, bottom = 24.dp),
                )
            }
        }
        if (portrait.moves(pictureShown) && !rememberAnimationsRemoved()) {
            ActionButton(
                text = stringResource(
                    if (state.paused) R.string.portraits_play_action else R.string.portraits_pause_action,
                ),
                onClick = actions::togglePause,
                modifier = Modifier.padding(top = 8.dp),
                icon = if (state.paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
            )
        }
    }
}

@Composable
private fun PreviewName(portrait: Portrait, name: String, width: Dp, modifier: Modifier = Modifier) {
    val size = with(LocalDensity.current) { min(40.dp, width * 0.15f).toSp() }
    val weight = when (portrait.letterStyle) {
        LetterStyle.Wide -> FontWeight.ExtraBold
        LetterStyle.Bold -> FontWeight.Black
        LetterStyle.Light -> FontWeight.ExtraLight
    }
    // Wide letters are stretched and bold ones narrowed.
    val stretch = when (portrait.letterStyle) {
        LetterStyle.Wide -> 1.2f
        LetterStyle.Bold -> 0.75f
        LetterStyle.Light -> 1f
    }
    val first = firstName(name)
    // White with a shadow, whatever the theme: the name lies on a picture.
    Text(
        if (portrait.letterStyle == LetterStyle.Wide) first.uppercase() else first,
        modifier = modifier.fillMaxWidth(),
        color = Color.White,
        textAlign = TextAlign.Center,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.displaySmall.copy(
            fontSize = size,
            lineHeight = size * 1.05f,
            fontWeight = weight,
            textGeometricTransform = TextGeometricTransform(scaleX = stretch),
            shadow = Shadow(Color.Black.copy(alpha = 0.55f), Offset(0f, 4f), blurRadius = 28f),
        ),
    )
}

/** How the portrait is cut on the phone and on both screens of the fold. */
@Composable
internal fun CropShapes(portrait: Portrait, name: String, pictures: PortraitPictures?) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.Bottom,
    ) {
        ScreenShape.entries.forEach { shape ->
            Column(
                Modifier.semantics(mergeDescendants = true) {},
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    Modifier
                        .size(width = 96.dp * shape.ratio, height = 96.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clearAndSetSemantics {},
                ) {
                    PortraitArtwork(portrait, name, pictures, Modifier.fillMaxSize(), shape = shape)
                }
                Text(
                    stringResource(shape.label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
