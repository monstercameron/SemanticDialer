package dev.smartdialer.feature.sound

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.smartdialer.ui.a11y.announceChanges
import dev.smartdialer.ui.components.DialerTopBar

/** What a page says above its content, such as that a feature is paused. */
internal val LocalPageNotice = compositionLocalOf<(@Composable () -> Unit)?> { null }

/** Top bar and a scrolling column that stays readable on wide panes. */
@Composable
internal fun SoundScaffold(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.(short: Boolean) -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val short = maxHeight < 480.dp
        Column(Modifier.fillMaxSize()) {
            DialerTopBar(title, onBack = onBack)
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    Modifier.widthIn(max = 632.dp).fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp),
                ) {
                    LocalPageNotice.current?.invoke()
                    content(short)
                }
            }
        }
    }
}

@Composable
internal fun SectionLabel(text: String) {
    Text(
        text,
        Modifier.padding(start = 8.dp, end = 8.dp, top = 16.dp, bottom = 8.dp).semantics { heading() },
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
    )
}

/** A small centered note. [announce] makes screen readers speak it when it appears. */
@Composable
internal fun Footnote(text: String, modifier: Modifier = Modifier, announce: Boolean = false) {
    Text(
        text,
        modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .then(if (announce) Modifier.announceChanges() else Modifier),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

/** Says that the last change was lost, when it was. */
@Composable
internal fun SaveFailure(failed: Boolean) {
    if (failed) Footnote(stringResource(R.string.sound_save_failed), announce = true)
}

/** The steps of a melody as small bars; the bar at [step] is highlighted. Decorative. */
@Composable
internal fun Dots(steps: List<Int>, step: Int, modifier: Modifier = Modifier) {
    val still = MaterialTheme.colorScheme.onSurfaceVariant
    val now = MaterialTheme.colorScheme.primary
    Canvas(modifier.fillMaxWidth().height(28.dp)) {
        if (steps.isEmpty()) return@Canvas
        val gap = 2.dp.toPx()
        val width = ((size.width - gap * (steps.size - 1)) / steps.size).coerceIn(1f, 6.dp.toPx())
        steps.forEachIndexed { i, level ->
            val height = (3 + level * 5).dp.toPx() * if (i == step) 1.5f else 1f
            val start = i * (width + gap)
            val left = if (layoutDirection == LayoutDirection.Rtl) size.width - start - width else start
            drawRoundRect(
                color = if (i == step) now else still,
                topLeft = Offset(left, (size.height - height) / 2),
                size = Size(width, height),
                cornerRadius = CornerRadius(3.dp.toPx()),
            )
        }
    }
}

/**
 * A radio row of a segmented group with optional extra and play buttons beside it.
 * [below] draws under the title. [announce] speaks [supporting] when it appears.
 */
@Composable
internal fun PickRow(
    selected: Boolean,
    title: String,
    onPick: () -> Unit,
    supporting: String? = null,
    announce: Boolean = false,
    below: (@Composable () -> Unit)? = null,
    playing: Boolean = false,
    onPlay: (() -> Unit)? = null,
    extra: (@Composable () -> Unit)? = null,
) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(4.dp),
        color = MaterialTheme.colorScheme.surfaceBright,
    ) {
        Row(Modifier.padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier
                    .weight(1f)
                    .selectable(selected = selected, role = Role.RadioButton, onClick = onPick)
                    .defaultMinSize(minHeight = 60.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = selected, onClick = null)
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    if (supporting != null) {
                        Text(
                            supporting,
                            if (announce) Modifier.announceChanges() else Modifier,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    below?.invoke()
                }
            }
            extra?.invoke()
            if (onPlay != null) {
                IconButton(onClick = onPlay) {
                    Icon(
                        if (playing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(
                            if (playing) R.string.sound_stop_description else R.string.sound_play_description,
                            title,
                        ),
                    )
                }
            }
        }
    }
}
