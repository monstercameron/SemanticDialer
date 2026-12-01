@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package dev.smartdialer.feature.calls.ui

import android.util.Log
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import dev.smartdialer.designsystem.LocalCallColors
import dev.smartdialer.feature.calls.R
import dev.smartdialer.ui.a11y.orSnap
import dev.smartdialer.ui.a11y.rememberAnimationsRemoved
import kotlin.math.max

private const val TAG = "SmartDialerAnswer"

/**
 * Drag the handle toward the end to answer, toward the start to decline. A screen reader gets one
 * button that answers, with Decline in its actions; a keyboard answers with Enter. The words at the
 * ends move under the handle's track when the text is large. Only a drag or key press made here from
 * start to end counts, and no drag while [touchBlocked].
 */
@Composable
internal fun SwipeToAnswer(
    onAnswer: () -> Unit,
    onDecline: () -> Unit,
    short: Boolean,
    touchBlocked: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val large = largeText()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Surface(
            Modifier.fillMaxWidth().height(if (short) 72.dp else 96.dp),
            shape = RoundedCornerShape(48.dp),
            color = colors.surfaceBright,
            contentColor = colors.onSurface,
        ) {
            Track(onAnswer, onDecline, short, hintsInside = !large, touchBlocked = touchBlocked)
        }
        // Under the track they may lie on a caller's picture, so they get a ground of their own.
        if (large) {
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = colors.surfaceBright) {
                Hints(Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            }
        }
    }
}

@Composable
private fun Track(
    onAnswer: () -> Unit,
    onDecline: () -> Unit,
    short: Boolean,
    hintsInside: Boolean,
    touchBlocked: Boolean,
) {
    val call = LocalCallColors.current
    val answer by rememberUpdatedState(onAnswer)
    val decline by rememberUpdatedState(onDecline)
    val blocked by rememberUpdatedState(touchBlocked)
    val press = remember { FreshKeyPress() }
    val removed = rememberAnimationsRemoved()
    val spring = MaterialTheme.motionScheme.fastSpatialSpec<Float>().orSnap(removed)
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    val description = stringResource(R.string.calls_incoming_swipe_description)
    val answerLabel = stringResource(R.string.calls_incoming_answer)
    val declineLabel = stringResource(R.string.calls_incoming_decline)
    BoxWithConstraints(contentAlignment = Alignment.Center) {
        val knobWidth = 96.dp
        val limit = with(LocalDensity.current) { min(118.dp, (maxWidth - knobWidth) / 2 - 8.dp).toPx() }
        var offset by remember { mutableFloatStateOf(0f) }
        var dragged by remember { mutableStateOf(false) }
        // Counts the drags that have ended, so that the handle springs back after each.
        var letGo by remember { mutableIntStateOf(0) }
        // A new drag ends the spring, and takes the handle over.
        LaunchedEffect(letGo, dragged) {
            if (letGo == 0 || dragged) return@LaunchedEffect
            animate(offset, 0f, animationSpec = spring) { value, _ -> offset = value }
        }
        val corner by animateDpAsState(
            if (dragged) 28.dp else 40.dp,
            MaterialTheme.motionScheme.fastSpatialSpec<androidx.compose.ui.unit.Dp>().orSnap(removed),
            label = "knob corner",
        )
        if (hintsInside) Hints(Modifier.padding(horizontal = 20.dp))
        Surface(
            Modifier
                .size(knobWidth, if (short) 60.dp else 80.dp)
                .graphicsLayer { translationX = offset * direction }
                // Not draggable(), which reports a drag the system took away as one let go.
                .pointerInput(limit, direction) {
                    val reach = max(limit, 0f)

                    fun end(cancelled: Boolean) {
                        dragged = false
                        when (swipeOutcome(offset, reach, cancelled, enabled = !blocked)) {
                            SwipeOutcome.Answer -> {
                                Log.i(TAG, "Answer: the handle was swiped")
                                answer()
                            }

                            SwipeOutcome.Decline -> decline()

                            SwipeOutcome.Nothing -> Unit
                        }
                        letGo++
                    }
                    detectHorizontalDragGestures(
                        onDragStart = {
                            dragged = true
                            offset = 0f
                        },
                        onDragEnd = { end(cancelled = false) },
                        onDragCancel = { end(cancelled = true) },
                    ) { change, delta ->
                        change.consume()
                        offset = (offset + delta * direction).coerceIn(-reach, reach)
                    }
                }
                .onFocusChanged { if (!it.isFocused) press.forget() }
                .onKeyEvent {
                    val enter = it.key == Key.Enter || it.key == Key.NumPadEnter || it.key == Key.DirectionCenter
                    if (enter && it.type == KeyEventType.KeyDown) {
                        press.pressed(it.key, it.nativeKeyEvent.repeatCount)
                    } else if (enter && press.released(it.key, it.nativeKeyEvent.isCanceled)) {
                        Log.i(TAG, "Answer: a key on the handle")
                        answer()
                    }
                    enter
                }
                .focusable()
                .semantics {
                    contentDescription = description
                    role = Role.Button
                    onClick(label = answerLabel) {
                        Log.i(TAG, "Answer: an accessibility service pressed the handle")
                        answer()
                        true
                    }
                    customActions = listOf(
                        CustomAccessibilityAction(declineLabel) {
                            decline()
                            true
                        },
                    )
                },
            shape = RoundedCornerShape(corner.coerceAtLeast(0.dp)),
            color = call.call,
            contentColor = call.onCall,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Call, contentDescription = null, Modifier.size(32.dp))
            }
        }
    }
}

/** The words at the two ends. The handle's own description and actions say the same. */
@Composable
private fun Hints(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().clearAndSetSemantics {},
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Hint(stringResource(R.string.calls_incoming_decline), Icons.Rounded.CallEnd, colors.error, iconFirst = true)
        Hint(stringResource(R.string.calls_incoming_answer), Icons.Rounded.Call, colors.onSurface, iconFirst = false)
    }
}

@Composable
private fun Hint(text: String, icon: ImageVector, color: Color, iconFirst: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (iconFirst) Icon(icon, contentDescription = null, tint = color)
        Text(text, style = MaterialTheme.typography.labelLarge, color = color)
        if (!iconFirst) Icon(icon, contentDescription = null, tint = color)
    }
}
