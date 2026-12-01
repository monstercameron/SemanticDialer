package dev.smartdialer.ui.nav

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf

enum class PaneRole { Single, List, Detail }

/** How the current page is being shown. The app shell provides it. */
@Immutable
data class PaneInfo(
    val role: PaneRole = PaneRole.Single,
    /** A side navigation rail is visible. */
    val hasRail: Boolean = false,
    /** The window is split by a vertical fold; keep controls off the middle. */
    val verticalFold: Boolean = false,
)

val LocalPaneInfo = compositionLocalOf { PaneInfo() }
