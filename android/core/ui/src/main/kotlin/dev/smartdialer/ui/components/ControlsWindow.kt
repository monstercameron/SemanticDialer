package dev.smartdialer.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp

/** A phone on its side or a small window: bars and in-call controls get shorter. */
@Composable
internal fun isShortWindow(): Boolean {
    val height = LocalWindowInfo.current.containerSize.height
    // Zero means the size is not known yet (previews), which is not treated as short.
    return height > 0 && with(LocalDensity.current) { height.toDp() } < 480.dp
}
