// A segmented group whose rows are separate, keyed items of a lazy list, so that long lists stay
// lazy. It looks like core:ui's SegmentedGroup, which composes all of its rows at once.

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package dev.smartdialer.feature.everyday

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

private val outerCorner = 16.dp
private val innerCorner = 4.dp

/** Where a row stands in its group. */
internal data class Segment(val first: Boolean, val last: Boolean) {
    val shape: RoundedCornerShape
        get() {
            val top = if (first) outerCorner else innerCorner
            val bottom = if (last) outerCorner else innerCorner
            return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
        }

    /** The gap to the next row, or to whatever follows the group. */
    val gap get() = if (last) 16.dp else 2.dp
}

/** Rounds a hand-built row as its place in the group asks. */
@Composable
internal fun SegmentBox(segment: Segment, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.fillMaxWidth().padding(bottom = segment.gap).clip(segment.shape)) { content() }
}

/** An optional heading and one lazy item for each of [items]. Every [key] is unique in the list. */
internal fun <T> LazyListScope.segmentedItems(
    items: List<T>,
    key: (T) -> String,
    headingKey: String? = null,
    heading: (@Composable () -> String)? = null,
    row: @Composable (T, Segment) -> Unit,
) {
    if (heading != null && headingKey != null) {
        item(key = headingKey) { SectionTitle(heading()) }
    }
    itemsIndexed(items, key = { _, item -> key(item) }) { index, item ->
        row(item, Segment(first = index == 0, last = index == items.lastIndex))
    }
}

/** A list row of a lazy group, with the look of core:ui's ListRow. */
@Composable
internal fun SegmentRow(
    title: String,
    segment: Segment,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val pressed = RoundedCornerShape(outerCorner)
    SegmentedListItem(
        onClick = onClick,
        shapes = ListItemDefaults.shapes(
            shape = segment.shape,
            selectedShape = segment.shape,
            pressedShape = pressed,
            focusedShape = pressed,
            hoveredShape = segment.shape,
            draggedShape = pressed,
        ),
        modifier = modifier.fillMaxWidth().padding(bottom = segment.gap).heightIn(min = 72.dp),
        leadingContent = leading,
        trailingContent = trailing,
        supportingContent = supporting?.let { { Text(it, style = MaterialTheme.typography.bodyMedium) } },
        verticalAlignment = Alignment.CenterVertically,
        colors = ListItemDefaults.segmentedColors(
            containerColor = scheme.surfaceBright,
            contentColor = scheme.onSurface,
            leadingContentColor = scheme.onSurfaceVariant,
            trailingContentColor = scheme.onSurfaceVariant,
            supportingContentColor = scheme.onSurfaceVariant,
        ),
        content = { Text(title, style = MaterialTheme.typography.titleMedium) },
    )
}
