@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package dev.smartdialer.feature.calls.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.calls.R
import dev.smartdialer.feature.calls.state.CallActions
import dev.smartdialer.feature.calls.state.CallerView
import dev.smartdialer.feature.calls.state.CallsView
import dev.smartdialer.ui.a11y.orSnap
import dev.smartdialer.ui.a11y.rememberAnimationsRemoved
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.format.isolateLtr

private val TONE_KEYS = listOf("123", "456", "789", "*0#")

/** How many sent tones the keypad heading shows. */
private const val TONES_SHOWN = 18

/**
 * Send tones and pick where the sound goes. A muted microphone can be turned on again from here, as
 * from every call screen. Captions that are on stay in view.
 */
@Composable
internal fun KeypadScreen(
    view: CallsView,
    call: CallerView,
    actions: CallActions,
    onHide: () -> Unit,
    modifier: Modifier = Modifier,
    captions: CaptionsView? = null,
) {
    CallSurface(modifier) {
        CallLayout(
            placement = CallerPlacement.Top,
            caller = { size ->
                StatusLine(callStatus(call, withSim = true))
                val typed = view.typed.takeLast(TONES_SHOWN)
                CallerName(if (typed.isEmpty()) titleText(call.title) else isolateLtr(typed), size)
                if (captions?.on == true) CaptionsPanel(captions, call, size)
            },
            controls = { size ->
                PauseCard(view.waitingToSend) { actions.continuePostDial(call.id, it) }
                Keys(size) { actions.sendTone(call.id, it) }
                if (view.audio.muted) UnmuteButton(actions)
            },
            extra = {
                if (view.audio.routes.isNotEmpty()) AudioOutputs(view.audio.routes, actions::setRoute)
            },
            pinned = { size ->
                val buttonSize = if (size.short) ActionSize.Medium else ActionSize.Large
                ButtonGroup(stacked = size.largeText) { each ->
                    ActionButton(
                        stringResource(R.string.calls_keypad_hide),
                        onHide,
                        each,
                        icon = Icons.Rounded.ExpandMore,
                        size = buttonSize,
                    )
                    ActionButton(
                        stringResource(R.string.calls_end),
                        { actions.end(call.id) },
                        each,
                        icon = Icons.Rounded.CallEnd,
                        style = ActionStyle.End,
                        size = buttonSize,
                    )
                }
            },
        )
    }
}

/** A phone keypad reads left to right in every language. */
@Composable
private fun Keys(size: CallSize, onKey: (Char) -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(verticalArrangement = Arrangement.spacedBy(if (size.short) 4.dp else 8.dp)) {
            TONE_KEYS.forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { key -> ToneKey(key, size, Modifier.weight(1f)) { onKey(key) } }
                }
            }
        }
    }
}

@Composable
private fun ToneKey(key: Char, size: CallSize, modifier: Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val corner by animateDpAsState(
        if (pressed) 16.dp else 28.dp,
        MaterialTheme.motionScheme.fastSpatialSpec<Dp>().orSnap(rememberAnimationsRemoved()),
        label = "key corner",
    )
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = if (size.short) 48.dp else 56.dp).semantics { role = Role.Button },
        // The spring overshoots, and a corner radius may not be negative.
        shape = RoundedCornerShape(corner.coerceAtLeast(0.dp)),
        color = if (pressed) colors.secondaryContainer else colors.surfaceBright,
        contentColor = if (pressed) colors.onSecondaryContainer else colors.onSurface,
        interactionSource = interaction,
    ) {
        Box(Modifier.heightIn(min = if (size.short) 48.dp else 56.dp), contentAlignment = Alignment.Center) {
            Text(key.toString(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium)
        }
    }
}
