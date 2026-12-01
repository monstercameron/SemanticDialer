package dev.smartdialer.feature.portraits

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.smartdialer.model.Framing
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.PortraitType
import dev.smartdialer.model.ScreenShape
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.Banner
import dev.smartdialer.ui.components.BannerKind
import dev.smartdialer.ui.components.ConnectedChoice
import dev.smartdialer.ui.components.LoadingShape
import dev.smartdialer.ui.format.isolate
import dev.smartdialer.ui.format.rememberDurationFormat
import java.time.Duration
import kotlin.math.roundToInt

/** Choosing, framing and removing a photo, GIF or video. */
@Composable
internal fun PictureSection(
    state: EditorState,
    portrait: Portrait,
    actions: EditorActions,
    onChoose: (() -> Unit)?,
    onRemove: () -> Unit,
) {
    val media = portrait.media
    ActionButton(
        text = stringResource(
            if (media == null) R.string.portraits_choose_action else R.string.portraits_replace_action,
        ),
        onClick = { onChoose?.invoke() },
        modifier = Modifier.fillMaxWidth().padding(top = 20.dp),
        icon = Icons.Rounded.AddPhotoAlternate,
        style = ActionStyle.Filled,
        size = ActionSize.Medium,
        enabled = onChoose != null && !state.importing,
    )
    if (state.importing) {
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp).semantics(mergeDescendants = true) {},
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LoadingShape(size = 40.dp)
            Text(stringResource(R.string.portraits_copying), style = MaterialTheme.typography.bodyMedium)
        }
    }
    state.problem?.let { Warning(stringResource(it.message)) }
    if (media != null && portrait.type.usesFile) FileLine(portrait.type, media.fileName)
    Footnote(
        stringResource(
            if (onChoose == null) R.string.portraits_choose_unavailable else R.string.portraits_choose_note,
        ),
    )
    if (media == null) return

    if (state.picture == PictureStatus.Missing) Warning(stringResource(R.string.portraits_file_missing))
    val details = (state.picture as? PictureStatus.Ready)?.details
    if (details != null) {
        if (!portrait.type.usesFile) {
            ActionButton(
                text = stringResource(details.type.useAction),
                onClick = actions::usePicture,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                icon = Icons.Rounded.PhotoLibrary,
                size = ActionSize.Medium,
            )
        } else {
            // One framing serves every screen, so any of them tells what it is.
            FramingControls(media.framingFor(ScreenShape.Phone), media.showAll, actions)
            if (portrait.type == PortraitType.Video) {
                VideoStartControls(media.videoStart, details.duration, actions)
            }
        }
    }
    if (onChoose != null) {
        ActionButton(
            text = stringResource(R.string.portraits_remove_action),
            onClick = onRemove,
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            icon = Icons.Rounded.Delete,
            size = ActionSize.Medium,
        )
    }
}

@Composable
private fun Warning(text: String) {
    Banner(text, Icons.Rounded.ErrorOutline, Modifier.padding(top = 12.dp), kind = BannerKind.Warning)
}

/** What the shown file is: its kind, its name where known, and that it stays here. */
@Composable
private fun FileLine(type: PortraitType, fileName: String?) {
    val kind = stringResource(type.label)
    Footnote(
        if (fileName == null) {
            stringResource(R.string.portraits_file_line_unnamed, kind)
        } else {
            stringResource(R.string.portraits_file_line, kind, isolate(fileName))
        },
    )
}

/**
 * Whether the screen is filled or the whole picture shown, and where it lies. The sliders do
 * everything that dragging and pinching the preview do.
 */
@Composable
private fun FramingControls(framing: Framing, showAll: Boolean, actions: EditorActions) {
    fun show(zoom: Float = framing.zoom, x: Float = framing.offsetX, y: Float = framing.offsetY) =
        actions.previewFraming(framingOf(zoom, x, y))

    fun percent(offset: Float) = ((offset + 1f) * 50f).roundToInt()

    SectionLabel(stringResource(R.string.portraits_frame_title))
    ConnectedChoice(
        choices = listOf(
            false to stringResource(R.string.portraits_frame_fill),
            true to stringResource(R.string.portraits_frame_show_all),
        ),
        selected = showAll,
        onSelect = { all -> actions.change { it.copy(media = it.media?.copy(showAll = all)) } },
        modifier = Modifier.fillMaxWidth(),
    )
    Footnote(stringResource(R.string.portraits_frame_note))
    LabeledSlider(
        label = stringResource(R.string.portraits_frame_zoom),
        shown = stringResource(R.string.portraits_frame_zoom_value, (framing.zoom * 100).roundToInt()),
        value = framing.zoom,
        range = 1f..MAX_ZOOM,
        onChange = { show(zoom = it) },
        onDone = actions::commitPicture,
    )
    // Left and right are the picture's own, so this slider never mirrors.
    val horizontal = stringResource(R.string.portraits_frame_horizontal)
    val fromLeft = stringResource(R.string.portraits_frame_horizontal_value, percent(framing.offsetX))
    SliderLabel(horizontal, fromLeft)
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        DescribedSlider(horizontal, fromLeft, framing.offsetX, -1f..1f, { show(x = it) }, actions::commitPicture)
    }
    LabeledSlider(
        label = stringResource(R.string.portraits_frame_vertical),
        shown = stringResource(R.string.portraits_frame_vertical_value, percent(framing.offsetY)),
        value = framing.offsetY,
        range = -1f..1f,
        onChange = { show(y = it) },
        onDone = actions::commitPicture,
    )
    ActionButton(
        text = stringResource(R.string.portraits_frame_centre_action),
        onClick = {
            actions.previewFraming(Framing())
            actions.commitPicture()
        },
        modifier = Modifier.fillMaxWidth(),
        icon = Icons.Rounded.CenterFocusStrong,
    )
}

/** Where the video starts before it loops, by slider or in steps of a second. */
@Composable
private fun VideoStartControls(start: Duration, length: Duration, actions: EditorActions) {
    val latest = latestStart(length)
    if (latest.isZero) return
    val format = rememberDurationFormat()
    val shown = startWithin(start, length)

    fun step(by: Long) {
        actions.previewVideoStart(startWithin(shown.plusSeconds(by), length))
        actions.commitPicture()
    }

    SectionLabel(stringResource(R.string.portraits_video_title))
    val label = stringResource(R.string.portraits_video_start)
    SliderLabel(label, format.clock(shown))
    DescribedSlider(
        label = label,
        spoken = format.spoken(shown),
        value = shown.toMillis() / 1000f,
        range = 0f..latest.toMillis() / 1000f,
        onChange = { actions.previewVideoStart(Duration.ofMillis((it * 1000).toLong())) },
        onDone = actions::commitPicture,
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionButton(
            text = stringResource(R.string.portraits_video_earlier_action),
            onClick = { step(-1) },
            modifier = Modifier.weight(1f),
            enabled = shown > Duration.ZERO,
        )
        ActionButton(
            text = stringResource(R.string.portraits_video_later_action),
            onClick = { step(1) },
            modifier = Modifier.weight(1f),
            enabled = shown < latest,
        )
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    shown: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    onDone: () -> Unit,
) {
    SliderLabel(label, shown)
    DescribedSlider(label, shown, value, range, onChange, onDone)
}

/** The words above a slider. The slider itself says them to a screen reader. */
@Composable
private fun SliderLabel(label: String, shown: String) {
    Column(Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp, end = 8.dp).clearAndSetSemantics {}) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Text(shown, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DescribedSlider(
    label: String,
    spoken: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    onDone: () -> Unit,
) {
    val slider = remember(range) { SliderState(value = value.coerceIn(range), trackRange = range) }
    // The caller owns the value; the slider follows it.
    SideEffect { slider.value = value.coerceIn(range) }
    Slider(
        state = slider,
        onValueChange = onChange,
        onValueChangeFinished = onDone,
        modifier = Modifier.fillMaxWidth().semantics {
            contentDescription = label
            stateDescription = spoken
        },
    )
}
