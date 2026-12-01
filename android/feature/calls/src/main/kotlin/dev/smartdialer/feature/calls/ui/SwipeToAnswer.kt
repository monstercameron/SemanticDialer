@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package dev.smartdialer.feature.calls.ui

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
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
import kotlinx.coroutines.CancellationException

/** How far toward an end the handle must be let go to count. */
private const val SWIPE_COMMITS_AT = 0.7f

/**
 * Drag the handle toward the end to answer, toward the start to decline. A screen reader gets one
 * button that answers, with Decline in its actions; a keyboard answers with Enter. The words at the
 * ends move under the handle's track when the text is large.
 */
@Composable
internal fun SwipeToAnswer(onAnswer: () -> Unit, onDecline: () -> Unit, short: Boolean) {
    val colors = MaterialTheme.colorScheme
    val large = largeText()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Surface(
            Modifier.fillMaxWidth().height(if (short) 72.dp else 96.dp),
            shape = RoundedCornerShape(48.dp),
            color = colors.surfaceBright,
            contentColor = colors.onSurface,
        ) {
            Track(onAnswer, onDecline, short, hintsInside = !large)
        }
        if (large) Hints()
    }
}

@Composable
private fun Track(onAnswer: () -> Unit, onDecline: () -> Unit, short: Boolean, hintsInside: Boolean) {
    val call = LocalCallColors.current
    val answer by rememberUpdatedState(onAnswer)
    val decline by rememberUpdatedState(onDecline)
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
        val interaction = remember { MutableInteractionSource() }
        val dragged by interaction.collectIsDraggedAsState()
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
                .draggable(
                    state = rememberDraggableState { delta ->
                        offset = (offset + delta * direction).coerceIn(-limit, limit)
                    },
                    orientation = Orientation.Horizontal,
                    interactionSource = interaction,
                    onDragStopped = {
                        when {
                            offset > limit * SWIPE_COMMITS_AT -> answer()
                            offset < -limit * SWIPE_COMMITS_AT -> decline()
                        }
                        try {
                            animate(offset, 0f, animationSpec = spring) { value, _ -> offset = value }
                        } catch (cancelled: CancellationException) {
                            offset = 0f
                            throw cancelled
                        }
                    },
                )
                .onKeyEvent {
                    val enter = it.key == Key.Enter || it.key == Key.DirectionCenter
                    if (enter && it.type == KeyEventType.KeyUp) answer()
                    enter
                }
                .focusable()
                .semantics {
                    contentDescription = description
                    role = Role.Button
                    onClick(label = answerLabel) {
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
