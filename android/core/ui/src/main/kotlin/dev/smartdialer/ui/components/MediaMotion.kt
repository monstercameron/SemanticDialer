package dev.smartdialer.ui.components

import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember

/**
 * Seconds of movement so far. It advances only while [running] and holds its value otherwise, so
 * paused artwork keeps its current frame. Read it while drawing to avoid recomposing every frame.
 */
@Composable
internal fun rememberMediaClock(running: Boolean): FloatState {
    val seconds = remember { mutableFloatStateOf(0f) }
    if (running) {
        LaunchedEffect(Unit) {
            var last = withInfiniteAnimationFrameNanos { it }
            while (true) {
                withInfiniteAnimationFrameNanos { now ->
                    seconds.floatValue += (now - last) / 1_000_000_000f
                    last = now
                }
            }
        }
    }
    return seconds
}
