// What a layout needs to keep off a hinge: [rememberFoldArea] to ask where it crosses the layout,
// [offHinge] to keep a block on one side and [FoldPanes] to put two blocks on the two sides.

package dev.smartdialer.ui.fold

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker

/**
 * The hinge that divides the window, or null while the window is one surface. [DeviceHinge]
 * provides the phone's own; tests provide invented ones.
 */
val LocalHinge = compositionLocalOf<Hinge?> { null }

/** The room kept free on each side of a hinge. */
val HingeClearance = 12.dp

/** A side of a hinge smaller than this cannot hold a block of its own. */
val SmallestPart = 200.dp

/**
 * Provides [LocalHinge] from the folding features of this activity's window, as the posture
 * changes. A window with several hinges to avoid gets the first.
 */
@Composable
fun DeviceHinge(content: @Composable () -> Unit) {
    val activity = LocalActivity.current
    val hinge by produceState<Hinge?>(null, activity) {
        if (activity == null) return@produceState
        WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity).collect { window ->
            value = window.displayFeatures.filterIsInstance<FoldingFeature>().firstNotNullOfOrNull(::avoided)
        }
    }
    CompositionLocalProvider(LocalHinge provides hinge, content = content)
}

private fun avoided(fold: FoldingFeature): Hinge? = hingeOf(
    bounds = with(fold.bounds) { IntRect(left, top, right, bottom) },
    vertical = fold.orientation == FoldingFeature.Orientation.VERTICAL,
    separating = fold.isSeparating,
    occluding = fold.occlusionType == FoldingFeature.OcclusionType.FULL,
)

/** Where the hinge crosses one element: put [tracking] on the element and read [split]. */
@Immutable
class FoldArea(val tracking: Modifier, val split: FoldSplit?)

/** The [FoldArea] of one element. [FoldArea.split] follows the element as it moves or resizes. */
@Composable
fun rememberFoldArea(): FoldArea {
    val hinge = LocalHinge.current
    val clearance = with(LocalDensity.current) { HingeClearance.roundToPx() }
    val rightToLeft = LocalLayoutDirection.current == LayoutDirection.Rtl
    var bounds by remember { mutableStateOf<IntRect?>(null) }
    val tracking = Modifier.onGloballyPositioned { bounds = IntRect(it.positionInWindow().round(), it.size) }
    return FoldArea(tracking, bounds?.let { splitAround(it, hinge, clearance, rightToLeft) })
}

/**
 * Keeps this element's content on the larger side of a hinge that crosses it, and changes nothing
 * otherwise. It acts where the element's size across the hinge has an upper limit. Where that size
 * is set from outside (after `fillMaxWidth` for a vertical hinge) the element keeps it and the
 * content fills the larger side. Elsewhere the content may take up to the larger side, and its
 * minimum is only lowered (see [narrowedTo]).
 */
@Composable
fun Modifier.offHinge(): Modifier {
    val area = rememberFoldArea()
    val split = area.split ?: return then(area.tracking)
    return then(area.tracking).layout { measurable, constraints ->
        val part = split.larger
        // The element keeps its full size across the hinge whenever that is limited: the fold area
        // is measured on it, so an element that shrank to a part would no longer be crossed.
        // Across a horizontal hinge only a set height counts: a limit on height is usual for
        // content that wraps, and must not make it as high as the room there is.
        val filled = if (split.vertical) constraints.hasBoundedWidth else constraints.hasFixedHeight
        val inside = if (split.vertical) {
            val span = narrowedTo(Span(constraints.minWidth, constraints.maxWidth), part.width, Constraints.Infinity)
            constraints.copy(minWidth = span.min, maxWidth = span.max)
        } else {
            val span = narrowedTo(Span(constraints.minHeight, constraints.maxHeight), part.height, Constraints.Infinity)
            constraints.copy(minHeight = span.min, maxHeight = span.max)
        }
        // The content takes the part's size; the element keeps its own.
        val placeable = measurable.measure(inside)
        val width = constraints.constrainWidth(if (filled && split.vertical) constraints.maxWidth else placeable.width)
        val height = constraints.constrainHeight(
            if (filled && !split.vertical) constraints.maxHeight else placeable.height,
        )
        // The parts are counted from the left in every language.
        layout(width, height) { placeable.place(part.left, part.top) }
    }
}

/**
 * Two blocks of a page around the hinge that crosses it, [first] on the side read first. [split]
 * must be that of the same space. Each block fills its place (see [FoldSplit.places]).
 */
@Composable
fun FoldPanes(
    split: FoldSplit,
    modifier: Modifier = Modifier,
    first: @Composable () -> Unit,
    second: @Composable () -> Unit,
) {
    val minimum = with(LocalDensity.current) { SmallestPart.roundToPx() }
    Layout(contents = listOf(first, second), modifier = modifier) { blocks, constraints ->
        val places = split.places(minimum).toList()
        val placed = blocks.zip(places).flatMap { (block, place) ->
            block.map { it.measure(Constraints.fixed(place.width, place.height)) to place }
        }
        layout(constraints.maxWidth, constraints.maxHeight) {
            placed.forEach { (placeable, place) -> placeable.place(place.left, place.top) }
        }
    }
}
