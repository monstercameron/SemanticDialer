package dev.smartdialer.ui.nav

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf

/** What the current page is: the only one, the list of two panes, or the detail beside it. */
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

/** The [PaneInfo] of the page being drawn. */
val LocalPaneInfo = compositionLocalOf { PaneInfo() }
