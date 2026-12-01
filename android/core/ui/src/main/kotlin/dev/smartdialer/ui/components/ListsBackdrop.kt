package dev.smartdialer.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import kotlin.math.abs

internal val ListGap = 2.dp
internal val ListInnerCorner = 4.dp
internal val ListOuterCorner = 16.dp

private data class Slot(val top: Int, val height: Int)

/**
 * Lays out a segmented group and paints the item background behind children that are not list
 * rows (a note field, a row with a button beside it). List rows paint their own, so that their
 * corners can change shape when pressed.
 */
@Stable
internal class ListsBackdrop : Arrangement.Vertical {
    private var slots by mutableStateOf(emptyList<Slot>())
    private val rows = mutableStateMapOf<Any, Rect>()

    override val spacing: Dp get() = ListGap

    override fun Density.arrange(totalSize: Int, sizes: IntArray, outPositions: IntArray) {
        val gap = ListGap.roundToPx()
        var top = 0
        for (i in sizes.indices) {
            outPositions[i] = top
            top += sizes[i] + gap
        }
        slots = List(sizes.size) { Slot(outPositions[it], sizes[it]) }
    }

    fun container(color: Color): Modifier = Modifier
        .drawBehind {
            val radius = CornerRadius(ListInnerCorner.toPx())
            slots.forEach { slot ->
                val isRow = rows.values.any {
                    abs(it.top - slot.top) < 1f && abs(it.height - slot.height) < 1f &&
                        abs(it.width - size.width) < 1f
                }
                if (slot.height > 0 && !isRow) {
                    drawRoundRect(
                        color,
                        Offset(0f, slot.top.toFloat()),
                        Size(size.width, slot.height.toFloat()),
                        radius,
                    )
                }
            }
        }

    /** Applied by a row that paints its own background. */
    @Composable
    fun selfPainted(): Modifier {
        val key = remember { Any() }
        DisposableEffect(key) { onDispose { rows.remove(key) } }
        // Bounds within the parent layout: they match a slot only for a direct child of the group.
        return Modifier.onPlaced { rows[key] = Rect(it.positionInParent(), it.size.toSize()) }
    }
}

internal val LocalListsBackdrop = staticCompositionLocalOf<ListsBackdrop?> { null }
