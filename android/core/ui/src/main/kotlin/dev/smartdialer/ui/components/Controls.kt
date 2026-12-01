@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package dev.smartdialer.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.smartdialer.designsystem.LocalCallColors

enum class ActionStyle { Filled, Tonal, Call, End }

/** Small is 40dp, Medium 56dp, Large 96dp tall. */
enum class ActionSize { Small, Medium, Large }

/** A Material 3 Expressive button that changes shape when pressed. Call is green, End is red. */
@Composable
fun ActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    style: ActionStyle = ActionStyle.Tonal,
    size: ActionSize = ActionSize.Small,
    enabled: Boolean = true,
) {
    val short = isShortWindow()
    // On short screens the large button shrinks so that everything below and above it still fits.
    val height = when (size) {
        ActionSize.Small -> ButtonDefaults.MinHeight

        ActionSize.Medium -> ButtonDefaults.MediumContainerHeight

        ActionSize.Large ->
            if (short) ButtonDefaults.MediumContainerHeight else ButtonDefaults.LargeContainerHeight
    }
    val scheme = MaterialTheme.colorScheme
    val call = LocalCallColors.current
    val (container, content) = when (style) {
        ActionStyle.Filled -> scheme.primary to scheme.onPrimary
        ActionStyle.Tonal -> scheme.secondaryContainer to scheme.onSecondaryContainer
        ActionStyle.Call -> call.call to call.onCall
        ActionStyle.End -> scheme.error to scheme.onError
    }
    val large = size == ActionSize.Large && !short
    val horizontal = when {
        large -> 24.dp

        size == ActionSize.Small -> 16.dp

        // Narrow, so that three buttons fit side by side on a phone.
        else -> 12.dp
    }
    Button(
        onClick = onClick,
        shapes = ButtonDefaults.shapesFor(height),
        modifier = modifier.heightIn(min = height),
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(containerColor = container, contentColor = content),
        contentPadding = PaddingValues(horizontal = horizontal, vertical = 8.dp),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(ButtonDefaults.iconSizeFor(height)))
            Spacer(Modifier.width(ButtonDefaults.iconSpacingFor(height)))
        }
        Text(
            text,
            style = if (large) {
                MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Medium)
            } else {
                MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
            },
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A round toggle that turns square when selected, with a label under it (in-call controls). */
@Composable
fun ToggleControl(
    icon: ImageVector,
    label: String,
    checked: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    horizontal: Boolean = false,
    enabled: Boolean = true,
) {
    val short = isShortWindow()
    val height = when {
        horizontal -> if (short) 40.dp else 56.dp
        else -> if (short) 44.dp else 64.dp
    }
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val corner by animateDpAsState(
        targetValue = when {
            pressed -> 12.dp
            checked -> 16.dp
            else -> height / 2
        },
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "control corner",
    )
    val scheme = MaterialTheme.colorScheme
    val container by animateColorAsState(
        targetValue = if (checked) scheme.primary else scheme.surfaceBright,
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "control container",
    )
    val content by animateColorAsState(
        targetValue = if (checked) scheme.onPrimary else scheme.onSurface,
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "control content",
    )
    // The spring overshoots, and a corner radius may not be negative.
    val shape = RoundedCornerShape(corner.coerceAtLeast(0.dp))
    val toggle = modifier
        .minimumInteractiveComponentSize()
        .toggleable(
            value = checked,
            interactionSource = interactions,
            indication = null,
            enabled = enabled,
            role = Role.Switch,
            onValueChange = { onClick() },
        )
        .alpha(if (enabled) 1f else 0.38f)
    val surface = Modifier
        .fillMaxWidth()
        .height(height)
        .clip(shape)
        .background(container)
        .indication(interactions, ripple(color = content))

    if (horizontal) {
        Row(
            modifier = toggle.then(surface).padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = content)
            Text(
                label,
                color = content,
                style = MaterialTheme.typography.labelLarge,
                maxLines = if (short) 1 else 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    } else {
        Column(
            modifier = toggle,
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(surface, contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = content)
            }
            Text(
                label,
                color = scheme.onSurface,
                style = MaterialTheme.typography.labelMedium,
                textAlign = TextAlign.Center,
                maxLines = if (short) 1 else 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Pick exactly one of a few choices: a connected button group. */
@Composable
fun <T> ConnectedChoice(
    choices: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        choices.forEachIndexed { index, (value, label) ->
            key(value) {
                val shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    choices.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                }
                ToggleButton(
                    checked = value == selected,
                    onCheckedChange = { onSelect(value) },
                    // Longer labels get more of the width.
                    modifier = Modifier
                        .weight(label.length + 8f)
                        .semantics { role = Role.RadioButton },
                    shapes = shapes,
                    colors = ToggleButtonDefaults.colors(
                        containerColor = scheme.secondaryContainer,
                        contentColor = scheme.onSecondaryContainer,
                        checkedContainerColor = scheme.secondary,
                        checkedContentColor = scheme.onSecondary,
                    ),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) {
                    Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** A horizontally scrolling row of filter chips with one selected. */
@Composable
fun FilterChipRow(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEachIndexed { index, label ->
            val on = index == selected
            FilterChip(
                selected = on,
                onClick = { onSelect(index) },
                label = { Text(label) },
                shapes = FilterChipDefaults.shapes(
                    shape = RoundedCornerShape(8.dp),
                    selectedShape = RoundedCornerShape(8.dp),
                    pressedShape = RoundedCornerShape(16.dp),
                ),
                modifier = Modifier.semantics { role = Role.RadioButton },
                leadingIcon = if (!on) {
                    null
                } else {
                    {
                        Icon(
                            Icons.Rounded.Check,
                            contentDescription = null,
                            modifier = Modifier.size(FilterChipDefaults.IconSize),
                        )
                    }
                },
            )
        }
    }
}

enum class BannerKind { Info, Warning }

/** A rounded message strip with an icon. */
@Composable
fun Banner(
    text: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    kind: BannerKind = BannerKind.Info,
    onClick: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val call = LocalCallColors.current
    val (container, content) = when (kind) {
        BannerKind.Info -> scheme.secondaryContainer to scheme.onSecondaryContainer
        BannerKind.Warning -> call.warnContainer to call.onWarnContainer
    }
    val action = if (onClick != null) {
        Modifier.clickable(role = Role.Button, onClick = onClick)
    } else {
        Modifier.semantics(mergeDescendants = true) {}
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(container)
            .then(action)
            .heightIn(min = 52.dp)
            .padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = content)
        Text(text, color = content, style = MaterialTheme.typography.bodyMedium)
    }
}
