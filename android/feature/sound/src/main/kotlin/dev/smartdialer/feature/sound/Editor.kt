@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package dev.smartdialer.feature.sound

import android.os.SystemClock
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.ConnectedChoice
import dev.smartdialer.ui.data.LocalAppState
import dev.smartdialer.ui.data.VibrationPattern
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page
import kotlinx.coroutines.delay

private const val COLUMNS = 8
private const val DRAFT = "draft"
private val gridGap = 6.dp

/** The melody being edited. Nothing changes in the stores until it is saved. */
@Stable
private class Draft(name: String, stepMillis: Int, steps: List<Int>) {
    var name by mutableStateOf(name)
    var stepMillis by mutableIntStateOf(stepMillis)
    var steps by mutableStateOf(steps)

    fun paint(index: Int, level: Int) {
        if (index in steps.indices && steps[index] != level) {
            steps = steps.toMutableList().also { it[index] = level }
        }
    }

    fun resize(length: Int) {
        steps = List(length) { steps.getOrElse(it) { 0 } }
    }

    fun clear() {
        steps = List(steps.size) { 0 }
    }
}

private val draftSaver: Saver<Draft, Any> = listSaver<Draft, Any>(
    save = { listOf(it.name, it.stepMillis, ArrayList(it.steps)) },
    restore = { saved ->
        @Suppress("UNCHECKED_CAST")
        Draft(saved[0] as String, saved[1] as Int, saved[2] as List<Int>)
    },
)

/** One recording of a tapped rhythm: it lasts as long as the melody, from the first press. */
@Stable
private class Take {
    var startedAt by mutableStateOf<Long?>(null)
        private set
    private var downAt: Long? = null
    private val spans = mutableListOf<Pair<Long, Long>>()

    val recording: Boolean get() = startedAt != null

    fun press() {
        val now = SystemClock.uptimeMillis()
        val start = startedAt ?: now.also {
            spans.clear()
            startedAt = it
        }
        downAt = now - start
    }

    fun lift(stepMillis: Int) {
        val start = startedAt ?: return
        val down = downAt ?: return
        // A quick tap still counts as one step.
        spans += down to maxOf(SystemClock.uptimeMillis() - start, down + stepMillis * 6L / 10)
        downAt = null
    }

    /** Presses become steps of [strength]; a step needs to be held for more than a quarter of it. */
    fun finish(length: Int, stepMillis: Int, strength: Int): List<Int> {
        val start = startedAt ?: SystemClock.uptimeMillis()
        val held = downAt
        val all = if (held == null) spans.toList() else spans + (held to SystemClock.uptimeMillis() - start)
        cancel()
        return List(length) { i ->
            val from = i.toLong() * stepMillis
            val covered = all.sumOf { (a, b) -> maxOf(0L, minOf(b, from + stepMillis) - maxOf(a, from)) }
            if (covered * 4 > stepMillis) strength else 0
        }
    }

    fun cancel() {
        startedAt = null
        downAt = null
        spans.clear()
    }
}

private fun KeyEvent.isActivation() =
    key == Key.Enter || key == Key.NumPadEnter || key == Key.Spacebar || key == Key.DirectionCenter

@Composable
internal fun VibrationEditor(navigator: Navigator, modifier: Modifier) {
    val state = LocalAppState.current
    val sounds = state.sounds
    val sourceId = state.patternId
    val source = sounds.patterns.firstOrNull { it.id == sourceId }
    val mine = source != null && !source.builtIn

    val draft = rememberSaveable(sourceId, saver = draftSaver) {
        Draft(
            name = when {
                source == null -> "Melody ${sounds.customPatterns.size + 1}"
                source.builtIn -> "${source.name} copy"
                else -> source.name
            },
            stepMillis = source?.stepMillis ?: 125,
            steps = source?.steps?.toList() ?: List(16) { 0 },
        )
    }
    var brush by rememberSaveable { mutableIntStateOf(3) }
    val take = remember(draft) { Take() }
    val preview = rememberPreview { VibrationPattern(DRAFT, draft.name, draft.stepMillis, draft.steps) }
    val playing = preview.key == DRAFT

    LaunchedEffect(take, take.startedAt) {
        if (!take.recording) return@LaunchedEffect
        val length = draft.steps.size
        val millis = draft.stepMillis
        delay(length.toLong() * millis)
        draft.steps = take.finish(length, millis, brush)
    }

    /** Speed, length and clearing end whatever is playing or recording. */
    fun change(edit: () -> Unit) {
        preview.stop()
        take.cancel()
        edit()
    }

    fun leave() {
        if (navigator.canGoBack) navigator.back() else navigator.open(Page.Vibration)
    }

    fun save() {
        change {}
        val pattern = VibrationPattern(
            id = if (mine) source!!.id else "mine-${System.currentTimeMillis()}",
            name = draft.name.trim().ifEmpty { "My melody" },
            stepMillis = draft.stepMillis,
            steps = draft.steps.toList(),
        )
        sounds.savePattern(pattern)
        state.pickPattern(pattern.id)
        state.patternId = pattern.id
        leave()
    }

    SoundScaffold("Vibration melody", navigator, modifier) { short ->
        OutlinedTextField(
            value = draft.name,
            onValueChange = { draft.name = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Melody name") },
            singleLine = true,
        )
        StepGrid(
            draft = draft,
            brush = { brush },
            current = if (playing) preview.step else -1,
            cellHeight = if (short) 48.dp else 72.dp,
            modifier = Modifier.padding(top = 8.dp),
        )
        SectionLabel("Strength to draw with")
        ConnectedChoice(
            choices = listOf(1 to "Soft", 2 to "Medium", 3 to "Strong"),
            selected = brush,
            onSelect = { brush = it },
            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
        )
        TapPad(
            recording = take.recording,
            height = if (short) 80.dp else 112.dp,
            onPress = {
                preview.stop()
                take.press()
            },
            onLift = { take.lift(draft.stepMillis) },
        )
        SectionLabel("Speed")
        ConnectedChoice(
            choices = listOf(180 to "Slow", 125 to "Medium", 85 to "Fast"),
            selected = draft.stepMillis,
            onSelect = { change { draft.stepMillis = it } },
            modifier = Modifier.fillMaxWidth(),
        )
        SectionLabel("Length")
        ConnectedChoice(
            choices = listOf(16 to "Short", 32 to "Long"),
            selected = draft.steps.size,
            onSelect = { change { draft.resize(it) } },
            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionButton(
                text = "Follow ringtone",
                onClick = {},
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.GraphicEq,
                size = ActionSize.Medium,
                enabled = false,
            )
            ActionButton(
                text = "Clear",
                onClick = { change { draft.clear() } },
                modifier = Modifier.weight(1f),
                icon = Icons.AutoMirrored.Rounded.Backspace,
                size = ActionSize.Medium,
            )
        }
        Footnote("Follow ringtone needs audio, which arrives later.")
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionButton(
                text = if (playing) "Stop" else "Play",
                onClick = {
                    take.cancel()
                    preview.toggle(DRAFT)
                },
                modifier = Modifier.weight(1f),
                icon = if (playing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                size = ActionSize.Medium,
            )
            ActionButton(
                text = "Save and use",
                onClick = { save() },
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.Check,
                style = ActionStyle.Filled,
                size = ActionSize.Medium,
            )
        }
        if (playing) Footnote("Preview only. Vibration playback arrives later.", announce = true)
        if (mine) {
            Spacer(Modifier.height(16.dp))
            ActionButton(
                text = "Delete melody",
                onClick = {
                    change {}
                    val id = source!!.id
                    leave()
                    sounds.removePattern(id)
                    state.patternId = null
                },
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Rounded.Delete,
                size = ActionSize.Medium,
            )
        }
    }
}

/**
 * The melody as a grid of steps. Touching a step paints it with the brush (or empties it if it
 * already has that strength), and dragging carries the same paint to other steps.
 */
@Composable
private fun StepGrid(
    draft: Draft,
    brush: () -> Int,
    current: Int,
    cellHeight: Dp,
    modifier: Modifier = Modifier,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Column(
        modifier
            .fillMaxWidth()
            .pointerInput(draft, cellHeight, rtl) {
                val gap = gridGap.toPx()
                val tall = cellHeight.toPx()
                // The step under a point, or null in a gap or outside the grid.
                fun stepAt(x: Float, y: Float): Int? {
                    val wide = (size.width - gap * (COLUMNS - 1)) / COLUMNS
                    val fromStart = if (rtl) size.width - x else x
                    if (fromStart < 0 || y < 0) return null
                    val column = (fromStart / (wide + gap)).toInt()
                    val row = (y / (tall + gap)).toInt()
                    if (column >= COLUMNS || fromStart - column * (wide + gap) > wide) return null
                    if (y - row * (tall + gap) > tall) return null
                    return (row * COLUMNS + column).takeIf { it in draft.steps.indices }
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    // Consuming keeps the page from scrolling while drawing.
                    down.consume()
                    val first = stepAt(down.position.x, down.position.y) ?: return@awaitEachGesture
                    val paint = if (draft.steps[first] == brush()) 0 else brush()
                    draft.paint(first, paint)
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        change.consume()
                        if (!change.pressed) break
                        stepAt(change.position.x, change.position.y)?.let { draft.paint(it, paint) }
                    }
                }
            },
        verticalArrangement = Arrangement.spacedBy(gridGap),
    ) {
        draft.steps.indices.chunked(COLUMNS).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(gridGap)) {
                row.forEach { i ->
                    StepCell(
                        index = i,
                        level = draft.steps[i],
                        now = i == current,
                        height = cellHeight,
                        onCycle = { draft.paint(i, (draft.steps[i] + 1) % 4) },
                        modifier = Modifier.weight(1f),
                    )
                }
                repeat(COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** One step. Screen readers and keyboards cycle its strength. */
@Composable
private fun StepCell(
    index: Int,
    level: Int,
    now: Boolean,
    height: Dp,
    onCycle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    var focused by remember { mutableStateOf(false) }
    val fraction by animateFloatAsState(
        targetValue = level / 3f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "strength",
    )
    val bar = when (level) {
        1 -> colors.tertiaryContainer
        2 -> colors.primaryFixedDim
        3 -> colors.primary
        else -> colors.outlineVariant
    }
    val outline = when {
        now -> BorderStroke(3.dp, colors.primary)
        focused -> BorderStroke(2.dp, colors.secondary)
        else -> null
    }
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier
            .height(height)
            .background(colors.surfaceBright, shape)
            .then(if (outline != null) Modifier.border(outline, shape) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .onKeyEvent {
                if (!it.isActivation()) return@onKeyEvent false
                if (it.type == KeyEventType.KeyUp) onCycle()
                true
            }
            .focusable()
            .semantics(mergeDescendants = true) {
                contentDescription = "Step ${index + 1}, strength $level of 3" + if (now) ", playing" else ""
                role = Role.Button
                onClick(label = "Change strength") {
                    onCycle()
                    true
                }
            }
            .padding(4.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(((height - 8.dp) * fraction.coerceIn(0f, 1f)).coerceAtLeast(6.dp))
                .background(bar, RoundedCornerShape(8.dp)),
        )
    }
}

/** Tap and hold to play a rhythm. */
@Composable
private fun TapPad(recording: Boolean, height: Dp, onPress: () -> Unit, onLift: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    var held by remember { mutableStateOf(false) }
    val corner by animateDpAsState(
        targetValue = if (held) 16.dp else 28.dp,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "pad corner",
    )
    // The gesture block below outlives recompositions, so it reads the latest callbacks from here.
    val press by rememberUpdatedState(onPress)
    val lift by rememberUpdatedState(onLift)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .onKeyEvent {
                if (!it.isActivation()) return@onKeyEvent false
                if (it.type == KeyEventType.KeyUp) {
                    held = false
                    lift()
                } else if (!held) {
                    held = true
                    press()
                }
                true
            }
            .focusable()
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown().consume()
                    held = true
                    press()
                    try {
                        do {
                            val event = awaitPointerEvent()
                            event.changes.forEach { it.consume() }
                        } while (event.changes.any { it.pressed })
                    } finally {
                        held = false
                        lift()
                    }
                }
            }
            .semantics(mergeDescendants = true) {
                role = Role.Button
                onClick(label = "Add a tap") {
                    press()
                    lift()
                    true
                }
            },
        shape = RoundedCornerShape(corner.coerceAtLeast(0.dp)),
        color = if (held) colors.primary else colors.secondaryContainer,
        contentColor = if (held) colors.onPrimary else colors.onSecondaryContainer,
        border = if (recording) BorderStroke(3.dp, colors.error) else null,
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Rounded.TouchApp, contentDescription = null, modifier = Modifier.size(32.dp))
            Text(
                if (recording) "Recording… keep tapping" else "Tap your rhythm here",
                style = MaterialTheme.typography.titleSmall,
            )
        }
    }
}
