package dev.smartdialer.ui.a11y

import android.provider.Settings
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import dev.smartdialer.ui.rememberSystemSetting

/**
 * True while the system "remove animations" setting is on. It follows changes. Read it once in a
 * component and pass it down, rather than once for every row of a list.
 */
@Composable
fun rememberAnimationsRemoved(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return rememberSystemSetting(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE)) {
        animationsRemoved(Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f))
    }
}

/** The setting is an animator duration scale of zero. */
fun animationsRemoved(durationScale: Float): Boolean = durationScale == 0f

/**
 * This animation, or an immediate jump to the end value when animations are removed. For shape,
 * size and position animations:
 *
 * ```
 * val removed = rememberAnimationsRemoved()
 * val corner by animateDpAsState(target, MaterialTheme.motionScheme.fastSpatialSpec<Dp>().orSnap(removed))
 * ```
 */
fun <T> FiniteAnimationSpec<T>.orSnap(animationsRemoved: Boolean): FiniteAnimationSpec<T> =
    if (animationsRemoved) snap() else this
