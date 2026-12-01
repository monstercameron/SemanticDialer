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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.smartdialer.ui.components.DialerTopBar
import dev.smartdialer.ui.data.AppState
import dev.smartdialer.ui.data.PersonSound
import dev.smartdialer.ui.data.SoundStore
import dev.smartdialer.ui.data.VibrationPattern
import dev.smartdialer.ui.nav.Navigator
import kotlinx.coroutines.delay

internal fun firstName(name: String) = name.substringBefore(' ')

/** Changes one person's choices; a person with none left is "same as everyone" again. */
internal fun SoundStore.change(name: String, edit: (PersonSound) -> PersonSound) {
    val next = edit(people[name] ?: PersonSound())
    if (next == PersonSound()) people.remove(name) else people[name] = next
}

/** Gives a ringtone to the person the pickers are editing, or to everyone. */
internal fun AppState.pickTone(id: String?) {
    val target = soundTarget
    if (target != null) {
        sounds.change(target) { it.copy(toneId = id) }
    } else if (id != null) {
        sounds.toneId = id
    }
}

/** Gives a vibration melody to the person the pickers are editing, or to everyone. */
internal fun AppState.pickPattern(id: String?) {
    val target = soundTarget
    if (target != null) {
        sounds.change(target) { it.copy(patternId = id) }
    } else if (id != null) {
        sounds.patternId = id
    }
}

/**
 * A silent preview: it only remembers what is "playing" and which step it has reached.
 * One thing plays at a time, and it stops when the page is left.
 */
@Stable
internal class Preview {
    var key by mutableStateOf<String?>(null)
        private set
    var step by mutableIntStateOf(-1)

    fun toggle(next: String) {
        val stopping = key == next
        stop()
        if (!stopping) key = next
    }

    fun stop() {
        key = null
        step = -1
    }
}

/** [melodyFor] gives the melody that belongs to the thing playing, if it has one. */
@Composable
internal fun rememberPreview(melodyFor: (String) -> VibrationPattern? = { null }): Preview {
    val preview = remember { Preview() }
    val melody = preview.key?.let(melodyFor)
    val length = melody?.steps?.size ?: 0
    val millis = melody?.stepMillis ?: 0
    LaunchedEffect(preview.key, melody?.id, millis, length) {
        if (preview.key == null || length == 0) return@LaunchedEffect
        var index = 0
        while (true) {
            preview.step = index
            index = (index + 1) % length
            delay(millis.toLong())
        }
    }
    return preview
}

/** Top bar and a scrolling column that stays readable on wide panes. */
@Composable
internal fun SoundScaffold(
    title: String,
    navigator: Navigator,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.(short: Boolean) -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val short = maxHeight < 480.dp
        Column(Modifier.fillMaxSize()) {
            DialerTopBar(title, onBack = if (navigator.canGoBack) ({ navigator.back() }) else null)
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    Modifier.widthIn(max = 632.dp).fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp),
                ) {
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
            .then(if (announce) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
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
 * [below] draws under the title.
 */
@Composable
internal fun PickRow(
    selected: Boolean,
    title: String,
    onPick: () -> Unit,
    supporting: String? = null,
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
                        contentDescription = if (playing) "Stop $title" else "Play $title",
                    )
                }
            }
        }
    }
}
