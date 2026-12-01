@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package dev.smartdialer.feature.sound.editor

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.sound.R
import dev.smartdialer.ui.a11y.orSnap
import dev.smartdialer.ui.a11y.rememberAnimationsRemoved

/** Tap and hold to play a rhythm. */
@Composable
internal fun TapPad(recording: Boolean, height: Dp, onPress: () -> Unit, onLift: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    var held by remember { mutableStateOf(false) }
    val corner by animateDpAsState(
        targetValue = if (held) 16.dp else 28.dp,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec<Dp>().orSnap(rememberAnimationsRemoved()),
        label = "pad corner",
    )
    // The gesture block below outlives recompositions, so it reads the latest callbacks from here.
    val press by rememberUpdatedState(onPress)
    val lift by rememberUpdatedState(onLift)
    val addTap = stringResource(R.string.sound_editor_add_tap_action)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = height)
            .onActivationKey(
                onDown = {
                    if (!held) {
                        held = true
                        press()
                    }
                },
                onUp = {
                    held = false
                    lift()
                },
            )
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
                onClick(label = addTap) {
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
            Modifier.heightIn(min = height).padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Rounded.TouchApp, contentDescription = null, modifier = Modifier.size(32.dp))
            Text(
                stringResource(if (recording) R.string.sound_editor_recording else R.string.sound_editor_tap_here),
                style = MaterialTheme.typography.titleSmall,
                textAlign = TextAlign.Center,
            )
        }
    }
}
