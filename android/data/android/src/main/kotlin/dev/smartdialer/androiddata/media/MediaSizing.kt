package dev.smartdialer.androiddata.media

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** [source] made small enough for [maxEdge] and [maxPixels], keeping its shape. Never larger. */
internal fun fitWithin(source: PixelSize, maxEdge: Int, maxPixels: Long): PixelSize {
    val byEdge = maxEdge.toDouble() / max(source.width, source.height)
    val byArea = sqrt(maxPixels.toDouble() / source.pixels)
    return source.scaledDown(min(byEdge, byArea))
}

/**
 * The smallest size of [source] that still covers a [width] by [height] view, kept within
 * [maxPixels]. Never larger than [source]. This is what is decoded, so that a large picture takes
 * only the memory its use needs.
 */
internal fun coverSize(source: PixelSize, width: Int, height: Int, maxPixels: Long): PixelSize {
    val cover = max(width.toDouble() / source.width, height.toDouble() / source.height)
    val byArea = sqrt(maxPixels.toDouble() / source.pixels)
    return source.scaledDown(min(cover, byArea))
}

private fun PixelSize.scaledDown(scale: Double): PixelSize {
    if (scale >= 1.0) return this
    // Rounding down by a whisker keeps the result within the area limit.
    fun side(length: Int) = max(1, min((length * scale).roundToInt(), floor(length * scale + 0.001).toInt()))
    return PixelSize(side(width), side(height))
}
