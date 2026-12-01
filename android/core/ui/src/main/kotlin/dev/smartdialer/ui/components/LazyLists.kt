package dev.smartdialer.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The space below a group. */
internal val ListGroupSpacing = 16.dp

/** How one item of a lazy group is drawn: the radius of its corners and the space below it. */
internal data class SegmentPlace(val topCorner: Dp, val bottomCorner: Dp, val gapBelow: Dp)

/** The place of item [index] of a group of [count]: the ends of the group are round. */
internal fun segmentPlace(index: Int, count: Int): SegmentPlace {
    val last = index == count - 1
    return SegmentPlace(
        topCorner = if (index == 0) ListOuterCorner else ListInnerCorner,
        bottomCorner = if (last) ListOuterCorner else ListInnerCorner,
        gapBelow = if (last) ListGroupSpacing else ListGap,
    )
}

/**
 * A [SegmentedGroup] for a long list: each of [items] is its own item of a `LazyColumn`, so only
 * the rows on screen are composed.
 *
 * ```
 * LazyColumn {
 *     segmentedListItems(calls, key = { it.id.value }, title = heading) { call ->
 *         ListRow(call.name, onClick = { open(call) })
 *     }
 * }
 * ```
 *
 * [itemContent] draws one row, normally a [ListRow] or [SwitchRow]; anything else gets the row
 * background. An empty list adds nothing, not even the [title].
 *
 * [key] and [titleKey] must be unique in the whole list and of a type that can be saved, such as a
 * string. The group draws its own gaps, so the list must not add space between items.
 */
fun <T> LazyListScope.segmentedListItems(
    items: List<T>,
    key: ((item: T) -> Any)? = null,
    title: String? = null,
    titleKey: Any? = null,
    contentType: (item: T) -> Any? = { null },
    itemContent: @Composable ColumnScope.(item: T) -> Unit,
) {
    if (items.isEmpty()) return
    if (title != null) {
        item(key = titleKey, contentType = SegmentTitle) { GroupTitle(title) }
    }
    items(
        count = items.size,
        key = key?.let { keyOf -> { index: Int -> keyOf(items[index]) } },
        contentType = { index -> contentType(items[index]) },
    ) { index ->
        Segment(segmentPlace(index, items.size)) { itemContent(items[index]) }
    }
}

/** Marks the title items, so that a row's composition is never reused for one. */
private object SegmentTitle

@Composable
private fun Segment(place: SegmentPlace, content: @Composable ColumnScope.() -> Unit) {
    val backdrop = remember { ListsBackdrop() }
    val shape = RoundedCornerShape(
        topStart = place.topCorner,
        topEnd = place.topCorner,
        bottomEnd = place.bottomCorner,
        bottomStart = place.bottomCorner,
    )
    CompositionLocalProvider(LocalListsBackdrop provides backdrop) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = place.gapBelow)
                .clip(shape)
                .then(backdrop.container(MaterialTheme.colorScheme.surfaceBright)),
            verticalArrangement = backdrop,
            content = content,
        )
    }
}
