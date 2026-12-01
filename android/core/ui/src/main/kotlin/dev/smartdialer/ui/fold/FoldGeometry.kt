// Where a hinge lies and what it leaves free. Plain arithmetic in whole pixels, so that it can be
// tested without a phone.

package dev.smartdialer.ui.fold

import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.IntRect

/** A hinge or crease that no control or text may lie on, in window pixels. */
@Immutable
data class Hinge(
    val bounds: IntRect,
    /** It runs from top to bottom and divides left from right, as on a phone held like a book. */
    val vertical: Boolean,
)

/** The smallest and largest size of an element along one axis, in pixels. */
data class Span(val min: Int, val max: Int)

/**
 * The sizes content may take across a hinge when the element's own are [own] and the larger side
 * of the hinge is [part] pixels. Content never gets more than the part. When the element is told
 * its exact size (min equals max, as after `fillMaxWidth`), the content fills the part exactly.
 * Otherwise the minimum is only lowered, never raised: a minimum that reaches a navigation bar is
 * handed on to each of its items, which would then each be as wide as the bar. A span whose max is
 * [unbounded] is left as it is.
 */
fun narrowedTo(own: Span, part: Int, unbounded: Int = Int.MAX_VALUE): Span {
    if (own.max == unbounded) return own
    val across = part.coerceIn(0, own.max)
    return if (own.min == own.max) Span(across, across) else Span(own.min.coerceAtMost(across), across)
}

/** The hinge to keep clear of: none for a flat fold that neither separates nor hides anything. */
fun hingeOf(bounds: IntRect, vertical: Boolean, separating: Boolean, occluding: Boolean): Hinge? =
    if (separating || occluding) Hinge(bounds, vertical) else null

/**
 * What a hinge leaves free of an area, in the area's own pixels, counted from its left and top.
 * [start] is the part read first: the upper one, or the left one (the right one in a right-to-left
 * language). A part can be empty.
 */
@Immutable
data class FoldSplit(val start: IntRect, val end: IntRect, val vertical: Boolean) {
    /** The size of [part] across the hinge. */
    private fun across(part: IntRect) = if (vertical) part.width else part.height

    /** The part for content that stays in one piece: [start], unless [end] is clearly larger. */
    val larger: IntRect get() = if (across(end) * 10 > across(start) * 11) end else start

    /** Whether both parts are at least [minimum] pixels across. */
    fun fits(minimum: Int): Boolean = across(start) >= minimum && across(end) >= minimum

    /**
     * Where two blocks of a page go: one on each side of the hinge. When a side is smaller than
     * [minimum], both share the larger side, the first above the second.
     */
    fun places(minimum: Int): Pair<IntRect, IntRect> {
        if (fits(minimum)) return start to end
        val whole = larger
        val middle = whole.top + whole.height * 2 / 5
        return IntRect(whole.left, whole.top, whole.right, middle) to
            IntRect(whole.left, middle, whole.right, whole.bottom)
    }
}

/**
 * Divides [area] (in window pixels) around [hinge], leaving [clearance] pixels free on each side of
 * it. Null when there is no hinge or it does not reach into the area.
 */
fun splitAround(area: IntRect, hinge: Hinge?, clearance: Int, rightToLeft: Boolean = false): FoldSplit? {
    if (hinge == null || area.width <= 0 || area.height <= 0) return null
    val bounds = hinge.bounds
    if (hinge.vertical) {
        if (bounds.top >= area.bottom || bounds.bottom <= area.top) return null
        val from = bounds.left - clearance - area.left
        val to = bounds.right + clearance - area.left
        if (to <= 0 || from >= area.width) return null
        val left = IntRect(0, 0, from.coerceAtLeast(0), area.height)
        val right = IntRect(to.coerceAtMost(area.width), 0, area.width, area.height)
        return if (rightToLeft) FoldSplit(right, left, true) else FoldSplit(left, right, true)
    }
    if (bounds.left >= area.right || bounds.right <= area.left) return null
    val from = bounds.top - clearance - area.top
    val to = bounds.bottom + clearance - area.top
    if (to <= 0 || from >= area.height) return null
    val upper = IntRect(0, 0, area.width, from.coerceAtLeast(0))
    val lower = IntRect(0, to.coerceAtMost(area.height), area.width, area.height)
    return FoldSplit(upper, lower, false)
}
