package dev.smartdialer.ui.components

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max

/** From this font scale up, a bar title may take two lines. */
private const val LARGE_FONT_SCALE = 1.3f

/** Space kept above and below a bar title. */
private val TitleRoom = 4.dp

/** The lines a bar title may take and the heights that hold them. */
internal data class BarSizes(val titleLines: Int, val collapsed: Dp, val expanded: Dp)

/**
 * The usual heights, made taller when a title with lines of [titleLine] would not fit. In a [large]
 * bar the title sits in the part below the collapsed height; in a small bar it has the whole height.
 */
internal fun barSizes(
    usualCollapsed: Dp,
    usualExpanded: Dp,
    titleLine: Dp,
    fontScale: Float,
    large: Boolean,
): BarSizes {
    val lines = if (fontScale >= LARGE_FONT_SCALE) 2 else 1
    val title = titleLine * lines + TitleRoom
    val needed = if (large) usualCollapsed + title else title
    return BarSizes(lines, usualCollapsed, max(usualExpanded, needed))
}
