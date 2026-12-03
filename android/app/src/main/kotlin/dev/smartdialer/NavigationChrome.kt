package dev.smartdialer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dialpad
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Voicemail
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Voicemail
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationItemIconPosition
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarArrangement
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailDefaults
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.smartdialer.ui.fold.offHinge

internal val RailWidth = 84.dp

private fun Tab.icon(selected: Boolean): ImageVector = when (this) {
    Tab.Home -> if (selected) Icons.Rounded.Home else Icons.Outlined.Home
    Tab.Keypad -> if (selected) Icons.Rounded.Dialpad else Icons.Outlined.Dialpad
    Tab.Messages -> if (selected) Icons.Rounded.Voicemail else Icons.Outlined.Voicemail
}

/** The 64dp navigation bar. Wide windows put each label beside its icon. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun BottomBar(
    selected: Tab?,
    wide: Boolean,
    insets: WindowInsets,
    onSelect: (Tab) -> Unit,
    modifier: Modifier = Modifier,
) {
    ShortNavigationBar(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        windowInsets = insets,
        arrangement = if (wide) ShortNavigationBarArrangement.Centered else ShortNavigationBarArrangement.EqualWeight,
    ) {
        Tab.entries.forEach { tab ->
            ShortNavigationBarItem(
                selected = tab == selected,
                onClick = { onSelect(tab) },
                // The label names the destination, so the icon needs no description of its own.
                icon = { Icon(tab.icon(tab == selected), contentDescription = null) },
                label = { Text(stringResource(tab.page.titleRes)) },
                iconPosition = if (wide) NavigationItemIconPosition.Start else NavigationItemIconPosition.Top,
            )
        }
    }
}

/** The side navigation rail, with room for [footer] below the destinations. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SideRail(
    selected: Tab?,
    insets: WindowInsets,
    onSelect: (Tab) -> Unit,
    footer: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxHeight().windowInsetsPadding(insets).width(RailWidth),
        verticalArrangement = Arrangement.Top,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        WideNavigationRail(
            // The destinations stay on one side of a hinge across the rail.
            modifier = Modifier.weight(1f).offHinge(),
            colors = WideNavigationRailDefaults.colors(containerColor = Color.Transparent),
            windowInsets = WindowInsets(0, 0, 0, 0),
        ) {
            Tab.entries.forEach { tab ->
                WideNavigationRailItem(
                    selected = tab == selected,
                    onClick = { onSelect(tab) },
                    icon = { Icon(tab.icon(tab == selected), contentDescription = null) },
                    label = { Text(stringResource(tab.page.titleRes)) },
                    railExpanded = false,
                )
            }
        }
        footer()
    }
}
