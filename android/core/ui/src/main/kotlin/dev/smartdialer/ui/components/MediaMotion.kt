package dev.smartdialer.ui.components

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/** True while the system "remove animations" setting is on (animator duration scale 0). */
@Composable
internal fun rememberMediaAnimationsRemoved(): Boolean {
    val resolver = LocalContext.current.contentResolver
    fun read() = Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    var removed by remember(resolver) { mutableStateOf(read()) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                removed = read()
            }
        }
        val setting = Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE)
        resolver.registerContentObserver(setting, false, observer)
        removed = read()
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return removed
}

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
