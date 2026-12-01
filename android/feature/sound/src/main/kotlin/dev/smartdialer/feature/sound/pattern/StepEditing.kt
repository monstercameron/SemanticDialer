// The editor's changes to a list of steps, as plain functions.

package dev.smartdialer.feature.sound.pattern

import dev.smartdialer.model.VibrationPattern

private const val STRENGTHS = VibrationPattern.MAX_STRENGTH + 1

/** These steps with the one at [index] at [level]; unchanged when there is no such step. */
internal fun List<Int>.painted(index: Int, level: Int): List<Int> {
    if (index !in indices || this[index] == level) return this
    return toMutableList().also { it[index] = level.coerceIn(0, VibrationPattern.MAX_STRENGTH) }
}

/** These steps cut or extended with still steps to [length]. */
internal fun List<Int>.resized(length: Int): List<Int> = List(length) { getOrElse(it) { 0 } }

/** What pressing a step does: the next strength, and still after the strongest. */
internal fun nextStrength(level: Int): Int = (level + 1) % STRENGTHS

/** What a stroke that starts on a step of [level] paints with [brush]: the brush, or still to erase. */
internal fun strokePaint(level: Int, brush: Int): Int = if (level == brush) 0 else brush

/** The measures of the step grid, all in pixels. */
internal data class GridShape(
    val width: Float,
    val cellHeight: Float,
    val gap: Float,
    val columns: Int,
    val steps: Int,
    val rightToLeft: Boolean,
) {
    /** The step under a point, or null in a gap or outside the grid. */
    fun stepAt(x: Float, y: Float): Int? {
        val wide = (width - gap * (columns - 1)) / columns
        val fromStart = if (rightToLeft) width - x else x
        if (fromStart < 0 || y < 0) return null
        val column = (fromStart / (wide + gap)).toInt()
        val row = (y / (cellHeight + gap)).toInt()
        if (column >= columns || fromStart - column * (wide + gap) > wide) return null
        if (y - row * (cellHeight + gap) > cellHeight) return null
        return (row * columns + column).takeIf { it in 0 until steps }
    }
}
