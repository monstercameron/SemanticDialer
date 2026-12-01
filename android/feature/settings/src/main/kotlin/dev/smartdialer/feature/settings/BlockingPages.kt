package dev.smartdialer.feature.settings

import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.PersonOff
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Report
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.Banner
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.components.SwitchRow
import dev.smartdialer.ui.data.CallRule
import dev.smartdialer.ui.data.RuleAction
import dev.smartdialer.ui.data.RuleMatch
import dev.smartdialer.ui.data.RuleTime
import dev.smartdialer.ui.data.SettingsState
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

@Composable
internal fun BlockingPage(navigator: Navigator, modifier: Modifier) {
    val state = rememberSettingsState()
    fun edit(id: Int?) {
        state.editingRuleId = id
        navigator.open(Page.Rule)
    }
    SettingsScaffold("Spam and blocking", navigator, modifier) {
        SegmentedGroup {
            SwitchRow("Warn about likely spam", state.warnSpam, {
                state.warnSpam = it
            }, supporting = "From your imported lists", icon = Icons.Rounded.Report)
            SwitchRow("Block likely spam", state.blockSpam, {
                state.blockSpam = it
            }, supporting = "Blocked calls stay in history", icon = Icons.Rounded.Block)
            SwitchRow("Block hidden numbers", state.blockHidden, {
                state.blockHidden = it
            }, icon = Icons.Rounded.VisibilityOff)
        }
        SegmentedGroup(title = "Rules, checked top to bottom") {
            ListRow("Always allow contacts", supporting = "Built in", icon = Icons.Rounded.Verified)
            ReorderableRules(state, onOpen = { edit(it.id) })
        }
        SegmentedGroup(title = "Blocked numbers") {
            if (state.blocked.isEmpty()) ListRow("No blocked numbers", icon = Icons.Rounded.PersonOff)
            state.blocked.toList().forEach { number ->
                key(number) {
                    ListRow(
                        number,
                        icon = Icons.Rounded.PersonOff,
                        trailing = {
                            IconButton(onClick = { state.blocked.remove(number) }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Unblock $number")
                            }
                        },
                    )
                }
            }
        }
        ActionButton(
            "Add rule",
            onClick = { edit(null) },
            modifier = Modifier.fillMaxWidth(),
            icon = Icons.Rounded.Add,
            style = ActionStyle.Filled,
            size = ActionSize.Medium,
        )
    }
}

private val RuleMatch.icon
    get() = when (this) {
        RuleMatch.Prefix -> Icons.Rounded.Tag
        RuleMatch.Country -> Icons.Rounded.Public
        RuleMatch.NotInContacts -> Icons.Rounded.PersonSearch
        RuleMatch.Repeat -> Icons.Rounded.Repeat
    }

/** The user's rules. Drag the handle to reorder; screen readers get move up and move down actions. */
@Composable
private fun ReorderableRules(state: SettingsState, onOpen: (CallRule) -> Unit) {
    val rules = state.rules
    var draggedId by remember { mutableStateOf<Int?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    val heights = remember { mutableMapOf<Int, Int>() }
    val gap = with(LocalDensity.current) { 2.dp.toPx() }

    fun indexOf(id: Int) = rules.indexOfFirst { it.id == id }

    fun move(id: Int, by: Int): Boolean {
        val from = indexOf(id)
        val to = from + by
        if (from < 0 || to !in rules.indices) return false
        rules.add(to, rules.removeAt(from))
        return true
    }

    fun drag(id: Int, delta: Float) {
        offset += delta
        val index = indexOf(id)
        val step = if (offset > 0) 1 else -1
        val neighbor = rules.getOrNull(index + step)
        if (neighbor == null) {
            // Already first or last: stay inside the user's own rules.
            offset = 0f
            return
        }
        val distance = (heights[neighbor.id] ?: return) + gap
        if (offset * step > distance / 2 && move(id, step)) offset -= distance * step
    }

    fun release() {
        draggedId = null
        offset = 0f
    }

    rules.toList().forEachIndexed { index, rule ->
        key(rule.id) {
            val dragged = draggedId == rule.id
            ListRow(
                rule.title,
                modifier = Modifier
                    .onSizeChanged { heights[rule.id] = it.height }
                    .zIndex(if (dragged) 1f else 0f)
                    .graphicsLayer {
                        if (draggedId == rule.id) {
                            translationY = offset
                            alpha = 0.9f
                        }
                    }
                    .semantics {
                        customActions = buildList {
                            if (index > 0) add(CustomAccessibilityAction("Move up") { move(rule.id, -1) })
                            if (index <
                                rules.lastIndex
                            ) {
                                add(CustomAccessibilityAction("Move down") { move(rule.id, 1) })
                            }
                        }
                    },
                supporting = rule.detail,
                icon = if (rule.time == RuleTime.Nights) Icons.Rounded.Bedtime else rule.match.icon,
                trailing = {
                    Box(
                        Modifier
                            .size(48.dp)
                            .pointerInput(rule.id) {
                                detectVerticalDragGestures(
                                    onDragStart = {
                                        draggedId = rule.id
                                        offset = 0f
                                    },
                                    onDragEnd = { release() },
                                    onDragCancel = { release() },
                                ) { change, amount ->
                                    change.consume()
                                    drag(rule.id, amount)
                                }
                            }
                            .semantics { contentDescription = "Drag to reorder ${rule.title}" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.DragIndicator, contentDescription = null)
                    }
                },
                onClick = { onOpen(rule) },
            )
        }
    }
}

@Composable
internal fun RulePage(navigator: Navigator, modifier: Modifier) {
    val state = rememberSettingsState()
    // Keyed on the rule, so that choosing another one beside an open editor reloads the fields.
    val editing = state.editingRuleId
    val original = remember(editing) { state.rules.firstOrNull { it.id == editing } }
    var match by remember(editing) { mutableStateOf(original?.match ?: RuleMatch.Prefix) }
    var prefix by remember(editing) {
        mutableStateOf(original?.takeIf { it.match == RuleMatch.Prefix }?.value ?: "+1 900")
    }
    var country by remember(editing) { mutableStateOf(original?.takeIf { it.match == RuleMatch.Country }?.value ?: "") }
    var time by remember(editing) { mutableStateOf(original?.time ?: RuleTime.Any) }
    var action by remember(editing) { mutableStateOf(original?.action ?: RuleAction.Block) }
    val value = when (match) {
        RuleMatch.Prefix -> prefix
        RuleMatch.Country -> country
        else -> ""
    }.trim()
    val needsValue = match == RuleMatch.Prefix || match == RuleMatch.Country

    SettingsScaffold(if (original == null) "New rule" else "Edit rule", navigator, modifier) {
        Labeled("When a call matches") {
            WrappingChips(RuleMatch.entries.map { it to it.label }, match) { match = it }
        }
        if (needsValue) {
            OutlinedTextField(
                value = if (match == RuleMatch.Prefix) prefix else country,
                onValueChange = { if (match == RuleMatch.Prefix) prefix = it else country = it },
                modifier = Modifier.fillMaxWidth().padding(bottom = BlockGap),
                label = { Text(if (match == RuleMatch.Prefix) "Prefix" else "Country") },
                singleLine = true,
            )
        }
        Labeled("During") {
            WrappingChips(RuleTime.entries.map { it to it.label }, time) { time = it }
        }
        Labeled("Then") {
            WrappingChips(RuleAction.entries.map { it to it.label }, action) { action = it }
        }
        Banner(
            "Sample figure: would have matched 3 calls in the last 30 days.",
            Icons.Rounded.Science,
            Modifier.padding(bottom = BlockGap),
        )
        ActionButton(
            "Save rule",
            onClick = {
                val id = original?.id ?: state.nextRuleId()
                state.saveRule(CallRule(id, match, value, time, action))
                val previous = navigator.entries.getOrNull(navigator.entries.lastIndex - 1)
                if (previous != null) navigator.back()
                if (previous != Page.Blocking) navigator.open(Page.Blocking)
            },
            modifier = Modifier.fillMaxWidth(),
            icon = Icons.Rounded.Check,
            style = ActionStyle.Filled,
            size = ActionSize.Medium,
            enabled = !needsValue || value.isNotEmpty(),
        )
    }
}

/** Filter chips that wrap onto more lines, with exactly one selected. */
@Composable
private fun <T> WrappingChips(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, label) ->
            val on = value == selected
            FilterChip(
                selected = on,
                onClick = { onSelect(value) },
                label = { Text(label) },
                leadingIcon = if (on) {
                    { Icon(Icons.Rounded.Check, contentDescription = null, Modifier.size(FilterChipDefaults.IconSize)) }
                } else {
                    null
                },
            )
        }
    }
}
