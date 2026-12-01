@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package dev.smartdialer.feature.sound.editor

import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.sound.R
import dev.smartdialer.feature.sound.pattern.GridShape
import dev.smartdialer.feature.sound.pattern.strokePaint
import dev.smartdialer.model.VibrationPattern
import dev.smartdialer.ui.a11y.orSnap
import dev.smartdialer.ui.a11y.rememberAnimationsRemoved
import kotlin.math.roundToInt

private const val WIDE_COLUMNS = 8
private const val NARROW_COLUMNS = 4
private val gridGap = 6.dp
private val minimumTarget = 48.dp

private val strengthNames = listOf(
    R.string.sound_editor_strength_off,
    R.string.sound_editor_strength_soft,
    R.string.sound_editor_strength_medium,
    R.string.sound_editor_strength_strong,
)

/** Whether a screen reader that explores by touch, such as TalkBack, is on. Follows changes. */
@Composable
internal fun rememberTouchExploration(): Boolean {
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService(AccessibilityManager::class.java) }
    var on by remember(manager) { mutableStateOf(manager?.isTouchExplorationEnabled == true) }
    DisposableEffect(manager) {
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { on = it }
        manager?.addTouchExplorationStateChangeListener(listener)
        on = manager?.isTouchExplorationEnabled == true
        onDispose { manager?.removeTouchExplorationStateChangeListener(listener) }
    }
    return on
}

/** Eight steps to a row, or four when [largeTargets] are wanted and eight would be too narrow. */
internal fun gridColumns(width: Dp, largeTargets: Boolean): Int {
    val eachOfEight = (width - gridGap * (WIDE_COLUMNS - 1)) / WIDE_COLUMNS
    return if (largeTargets && eachOfEight < minimumTarget) NARROW_COLUMNS else WIDE_COLUMNS
}

/**
 * The melody as a grid of steps. Touching a step paints it with the brush (or empties it if it
 * already has that strength), and dragging carries the same paint to other steps. Screen readers
 * adjust each step like a slider; keyboards cycle its strength.
 */
@Composable
internal fun StepGrid(
    steps: List<Int>,
    brush: Int,
    current: Int,
    cellHeight: Dp,
    largeTargets: Boolean,
    actions: EditorActions,
    modifier: Modifier = Modifier,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // The gesture block outlives recompositions, so it reads the latest values from here.
    val latestSteps by rememberUpdatedState(steps)
    val latestBrush by rememberUpdatedState(brush)
    val latestActions by rememberUpdatedState(actions)
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val columns = gridColumns(maxWidth, largeTargets)
        Column(
            Modifier
                .fillMaxWidth()
                .pointerInput(columns, cellHeight, rtl, steps.size) {
                    val shape = GridShape(
                        width = size.width.toFloat(),
                        cellHeight = cellHeight.toPx(),
                        gap = gridGap.toPx(),
                        columns = columns,
                        steps = steps.size,
                        rightToLeft = rtl,
                    )
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        // Consuming keeps the page from scrolling while drawing.
                        down.consume()
                        val first = shape.stepAt(down.position.x, down.position.y) ?: return@awaitEachGesture
                        val paint = strokePaint(latestSteps.getOrElse(first) { 0 }, latestBrush)
                        latestActions.paint(first, paint)
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            change.consume()
                            if (!change.pressed) break
                            shape.stepAt(change.position.x, change.position.y)
                                ?.let { latestActions.paint(it, paint) }
                        }
                    }
                },
            verticalArrangement = Arrangement.spacedBy(gridGap),
        ) {
            steps.indices.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(gridGap)) {
                    row.forEach { i ->
                        StepCell(
                            index = i,
                            level = steps[i],
                            now = i == current,
                            height = cellHeight,
                            actions = actions,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

private fun KeyEvent.isActivation() =
    key == Key.Enter || key == Key.NumPadEnter || key == Key.Spacebar || key == Key.DirectionCenter

/** Whether a key press is one that presses the thing in focus. */
internal fun Modifier.onActivationKey(onDown: () -> Unit = {}, onUp: () -> Unit): Modifier = onKeyEvent {
    if (!it.isActivation()) return@onKeyEvent false
    if (it.type == KeyEventType.KeyUp) onUp() else onDown()
    true
}

@Composable
private fun StepCell(
    index: Int,
    level: Int,
    now: Boolean,
    height: Dp,
    actions: EditorActions,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    var focused by remember { mutableStateOf(false) }
    val fraction by animateFloatAsState(
        targetValue = level / VibrationPattern.MAX_STRENGTH.toFloat(),
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>().orSnap(rememberAnimationsRemoved()),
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
    val label = stringResource(R.string.sound_editor_step_description, index + 1)
    val strength = stringResource(strengthNames[level])
    val change = stringResource(R.string.sound_editor_change_strength_action)
    Box(
        modifier
            .height(height)
            .background(colors.surfaceBright, shape)
            .then(if (outline != null) Modifier.border(outline, shape) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .onActivationKey { actions.cycle(index) }
            .focusable()
            .semantics(mergeDescendants = true) {
                contentDescription = label
                stateDescription = strength
                // Makes the step adjustable: TalkBack swipes or volume keys move one strength.
                progressBarRangeInfo = ProgressBarRangeInfo(
                    current = level.toFloat(),
                    range = 0f..VibrationPattern.MAX_STRENGTH.toFloat(),
                    steps = VibrationPattern.MAX_STRENGTH - 1,
                )
                setProgress { target ->
                    val next = target.roundToInt().coerceIn(0, VibrationPattern.MAX_STRENGTH)
                    if (next != level) actions.paint(index, next)
                    next != level
                }
                onClick(label = change) {
                    actions.cycle(index)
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
