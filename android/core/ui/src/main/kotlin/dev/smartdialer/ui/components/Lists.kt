@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package dev.smartdialer.ui.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private val RowMinHeight = 72.dp

/** The small colored heading above a group. */
@Composable
internal fun GroupTitle(title: String) {
    Text(
        title,
        modifier = Modifier
            .padding(start = 8.dp, top = 4.dp, end = 8.dp, bottom = 8.dp)
            .semantics { heading() },
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.primary,
    )
}

/**
 * A titled group of rows drawn as a Material 3 Expressive segmented list (2dp gaps, round ends).
 * All rows are composed at once: use [segmentedListItems] in a lazy list for long lists.
 */
@Composable
fun SegmentedGroup(modifier: Modifier = Modifier, title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val backdrop = remember { ListsBackdrop() }
    val arrangement: Arrangement.Vertical = backdrop
    // The gap below separates one group from whatever follows; the page supplies the side padding.
    Column(modifier.fillMaxWidth().padding(bottom = ListGroupSpacing)) {
        if (title != null) GroupTitle(title)
        CompositionLocalProvider(LocalListsBackdrop provides backdrop) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(ListOuterCorner))
                    .then(backdrop.container(MaterialTheme.colorScheme.surfaceBright)),
                verticalArrangement = arrangement,
                content = content,
            )
        }
    }
}

/**
 * One row of a segmented group. With [onClick] it is announced as a button, unless [modifier] sets
 * another role, such as a radio button. Without, its words are read as one item. [danger] colors a
 * destructive row, so its words must say what it destroys.
 */
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    icon: ImageVector? = null,
    danger: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val rowModifier = modifier.rowFrame()
    val shapes = rowShapes()
    val colors = rowColors(danger)
    val leadingContent: (@Composable () -> Unit)? = when {
        leading != null && icon != null -> {
            {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    leading()
                    Icon(icon, contentDescription = null)
                }
            }
        }

        leading != null -> leading

        icon != null -> {
            { Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp)) }
        }

        else -> null
    }
    val supportingContent = supportingText(supporting)
    val titleContent: @Composable () -> Unit = { Text(title, style = MaterialTheme.typography.titleMedium) }

    if (onClick != null) {
        SegmentedListItem(
            onClick = onClick,
            shapes = shapes,
            // Of two roles the outer one counts, so a role in the caller's modifier wins.
            modifier = rowModifier.semantics { role = Role.Button },
            leadingContent = leadingContent,
            trailingContent = trailing,
            supportingContent = supportingContent,
            verticalAlignment = Alignment.CenterVertically,
            colors = colors,
            content = titleContent,
        )
    } else {
        SegmentedListItem(
            shapes = shapes,
            modifier = rowModifier.semantics(mergeDescendants = true) {},
            leadingContent = leadingContent,
            trailingContent = trailing,
            supportingContent = supportingContent,
            verticalAlignment = Alignment.CenterVertically,
            colors = colors,
            content = titleContent,
        )
    }
}

/** A row with a switch; the whole row toggles and is announced as one switch. */
@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    // Shared with the switch, so that its thumb grows while the row is pressed.
    val interactions = remember { MutableInteractionSource() }
    val leadingContent: (@Composable () -> Unit)? = icon?.let {
        { Icon(it, contentDescription = null, modifier = Modifier.size(24.dp)) }
    }
    SegmentedListItem(
        onClick = { onCheckedChange(!checked) },
        enabled = enabled,
        shapes = rowShapes(),
        modifier = modifier.rowFrame().semantics {
            role = Role.Switch
            toggleableState = ToggleableState(checked)
        },
        leadingContent = leadingContent,
        trailingContent = {
            Switch(
                checked = checked,
                onCheckedChange = null,
                enabled = enabled,
                interactionSource = interactions,
                thumbContent = if (!checked) {
                    null
                } else {
                    {
                        Icon(
                            Icons.Rounded.Check,
                            contentDescription = null,
                            modifier = Modifier.size(SwitchDefaults.IconSize),
                        )
                    }
                },
            )
        },
        supportingContent = supportingText(supporting),
        verticalAlignment = Alignment.CenterVertically,
        colors = rowColors(danger = false),
        interactionSource = interactions,
        content = { Text(title, style = MaterialTheme.typography.titleMedium) },
    )
}

private fun supportingText(text: String?): (@Composable () -> Unit)? = text?.let {
    { Text(it, style = MaterialTheme.typography.bodyMedium) }
}

@Composable
private fun Modifier.rowFrame(): Modifier {
    val backdrop = LocalListsBackdrop.current
    val tracked = if (backdrop != null) backdrop.selfPainted() else Modifier
    return then(tracked).fillMaxWidth().heightIn(min = RowMinHeight)
}

/** Inside a group the ends are rounded by the group; a row on its own is rounded all round. */
@Composable
private fun rowShapes(): ListItemShapes {
    val grouped = LocalListsBackdrop.current != null
    val rest = RoundedCornerShape(if (grouped) ListInnerCorner else ListOuterCorner)
    val pressed = RoundedCornerShape(ListOuterCorner)
    return ListItemDefaults.shapes(
        shape = rest,
        selectedShape = rest,
        pressedShape = pressed,
        focusedShape = pressed,
        hoveredShape = rest,
        draggedShape = pressed,
    )
}

@Composable
private fun rowColors(danger: Boolean): ListItemColors {
    val scheme = MaterialTheme.colorScheme
    val main = if (danger) scheme.error else scheme.onSurface
    val side = if (danger) scheme.error else scheme.onSurfaceVariant
    return ListItemDefaults.segmentedColors(
        containerColor = scheme.surfaceBright,
        contentColor = main,
        leadingContentColor = side,
        trailingContentColor = scheme.onSurfaceVariant,
        supportingContentColor = scheme.onSurfaceVariant,
    )
}
