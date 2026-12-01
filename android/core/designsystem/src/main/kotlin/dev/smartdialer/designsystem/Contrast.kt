package dev.smartdialer.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import kotlin.math.max
import kotlin.math.min

/** The least contrast (WCAG 2.x) of ordinary text, and of large text, icons and control outlines. */
const val MIN_TEXT_CONTRAST = 4.5f
const val MIN_LARGE_CONTRAST = 3f

/**
 * How dark the ground is that goes under text lying on a picture. With it light text keeps
 * [MIN_TEXT_CONTRAST] even where the picture behind is white.
 */
const val PICTURE_SCRIM_ALPHA = 0.65f

/** The contrast between two colors, from 1 to 21. [text] may be translucent; [ground] is not. */
fun contrastRatio(text: Color, ground: Color): Float {
    val a = text.compositeOver(ground).luminance()
    val b = ground.luminance()
    return (max(a, b) + 0.05f) / (min(a, b) + 0.05f)
}
