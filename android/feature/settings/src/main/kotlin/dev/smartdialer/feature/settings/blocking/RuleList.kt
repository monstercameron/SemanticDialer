package dev.smartdialer.feature.settings.blocking

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.Pattern
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.smartdialer.feature.settings.R
import dev.smartdialer.model.CallRule
import dev.smartdialer.model.RuleId
import dev.smartdialer.model.RuleMatch
import dev.smartdialer.model.RuleSchedule
import dev.smartdialer.ui.components.ListRow

private val CallRule.icon: ImageVector
    get() = if (schedule == RuleSchedule.Nights) {
        Icons.Rounded.Bedtime
    } else {
        when (match) {
            is RuleMatch.Prefix -> Icons.Rounded.Tag
            is RuleMatch.Pattern -> Icons.Rounded.Pattern
            is RuleMatch.Country -> Icons.Rounded.Public
            RuleMatch.NotInContacts -> Icons.Rounded.PersonSearch
            is RuleMatch.Repeat -> Icons.Rounded.Repeat
        }
    }

/** The order while a rule is being dragged, and how far that rule is from its place. */
private class Drag(val rule: RuleId, order: List<RuleId>) {
    var order by mutableStateOf(order)
    var offset by mutableFloatStateOf(0f)

    /** Adds [delta] pixels, swapping with a neighbor once the rule is more than half way past it. */
    fun move(delta: Float, heights: Map<RuleId, Int>, gap: Float) {
        offset += delta
        val index = order.indexOf(rule)
        val step = if (offset > 0) 1 else -1
        val neighbor = order.getOrNull(index + step)
        if (index < 0 || neighbor == null) {
            // Already first or last: stay inside the user's own rules.
            offset = 0f
            return
        }
        val distance = (heights[neighbor] ?: return) + gap
        if (offset * step > distance / 2) {
            order = order.toMutableList().apply { add(index + step, removeAt(index)) }
            offset -= distance * step
        }
    }
}

/**
 * The user's rules. There are three ways to reorder them: dragging a handle, pressing it for a
 * menu with "Move up" and "Move down", and a screen reader's actions on the row.
 * [onMoved] reports a rule moved without dragging, so that it can be announced.
 */
@Composable
internal fun ReorderableRules(
    rules: List<CallRule>,
    onOpen: (RuleId) -> Unit,
    onMove: (RuleId, Int) -> Unit,
    onReorder: (List<RuleId>) -> Unit,
    onMoved: (RuleId) -> Unit,
) {
    var drag by remember { mutableStateOf<Drag?>(null) }
    val heights = remember { mutableMapOf<RuleId, Int>() }
    val gap = with(LocalDensity.current) { 2.dp.toPx() }
    val latest by rememberUpdatedState(rules)
    val reorder by rememberUpdatedState(onReorder)
    val shown = drag?.let { rules.inOrder(it.order) } ?: rules

    fun move(id: RuleId, by: Int): Boolean {
        onMove(id, by)
        onMoved(id)
        return true
    }

    shown.forEachIndexed { index, rule ->
        key(rule.id) {
            val title = ruleTitle(rule)
            val up = stringResource(R.string.settings_blocking_move_up_action)
            val down = stringResource(R.string.settings_blocking_move_down_action)
            ListRow(
                title,
                modifier = Modifier
                    .onSizeChanged { heights[rule.id] = it.height }
                    .zIndex(if (drag?.rule == rule.id) 1f else 0f)
                    .graphicsLayer {
                        val current = drag
                        if (current?.rule == rule.id) {
                            translationY = current.offset
                            alpha = 0.9f
                        }
                    }
                    .semantics {
                        customActions = buildList {
                            if (index > 0) add(CustomAccessibilityAction(up) { move(rule.id, -1) })
                            if (index < shown.lastIndex) add(CustomAccessibilityAction(down) { move(rule.id, 1) })
                        }
                    },
                supporting = ruleDetail(rule),
                icon = rule.icon,
                trailing = {
                    DragHandle(
                        title = title,
                        canMoveUp = index > 0,
                        canMoveDown = index < shown.lastIndex,
                        onMove = { move(rule.id, it) },
                        modifier = Modifier.pointerInput(rule.id) {
                            detectVerticalDragGestures(
                                onDragStart = { drag = Drag(rule.id, latest.map { it.id }) },
                                onDragEnd = {
                                    drag?.let { if (it.order != latest.map { saved -> saved.id }) reorder(it.order) }
                                    drag = null
                                },
                                onDragCancel = { drag = null },
                            ) { change, amount ->
                                change.consume()
                                drag?.move(amount, heights, gap)
                            }
                        },
                    )
                },
                onClick = { onOpen(rule.id) },
            )
        }
    }
}

/** Drag it, or press it and choose a direction. */
@Composable
private fun DragHandle(
    title: String,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMove: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    val description = stringResource(R.string.settings_blocking_reorder_description, title)
    Box {
        Box(
            Modifier
                .size(48.dp)
                .clickable(
                    onClickLabel = stringResource(R.string.settings_blocking_reorder_action),
                    role = Role.Button,
                ) { menu = true }
                .then(modifier)
                .semantics { contentDescription = description },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.DragIndicator, contentDescription = null)
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.settings_blocking_move_up_action)) },
                onClick = {
                    menu = false
                    onMove(-1)
                },
                leadingIcon = { Icon(Icons.Rounded.ArrowUpward, contentDescription = null) },
                enabled = canMoveUp,
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.settings_blocking_move_down_action)) },
                onClick = {
                    menu = false
                    onMove(1)
                },
                leadingIcon = { Icon(Icons.Rounded.ArrowDownward, contentDescription = null) },
                enabled = canMoveDown,
            )
        }
    }
}
