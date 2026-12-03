package dev.smartdialer.feature.everyday

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.smartdialer.ui.components.Avatar
import dev.smartdialer.ui.components.AvatarSubject

@Composable
private fun PlaceTag(name: String) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(8.dp)) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 1.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Rounded.LocationOn,
                contentDescription = stringResource(R.string.everyday_place_description),
                Modifier.size(12.dp),
            )
            Text(name, Modifier.padding(start = 2.dp), style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}

@Composable
private fun RecordedTag() {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.primaryContainer, shape = RoundedCornerShape(8.dp)) {
        Row(Modifier.padding(horizontal = 7.dp, vertical = 1.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Rounded.GraphicEq,
                contentDescription = null,
                Modifier.size(12.dp),
                tint = colors.onPrimaryContainer,
            )
            Text(
                stringResource(R.string.everyday_home_detail_recorded),
                Modifier.padding(start = 3.dp),
                style = MaterialTheme.typography.labelSmall,
                color = colors.onPrimaryContainer,
                maxLines = 1,
            )
        }
    }
}

/**
 * A row about one call: like a list row, but the second line can hold the call's direction and the
 * place it happened. [trailing] is part of the row; [action] sits outside the row's click target.
 */
@Composable
internal fun CallRow(
    title: String,
    detail: String,
    modifier: Modifier = Modifier,
    avatarName: String? = null,
    icon: ImageVector? = null,
    iconLabel: String? = null,
    detailIcon: ImageVector? = null,
    detailIconLabel: String? = null,
    place: String? = null,
    recorded: Boolean = false,
    alert: Boolean = false,
    onClickLabel: String? = null,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    action: (@Composable () -> Unit)? = null,
    /** The caller shown by [avatarName] is likely spam. */
    spam: Boolean = false,
    /** Whose picture the avatar shows, where there is one. */
    avatarSubject: AvatarSubject? = null,
    iconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    detailIconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    detailColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = colors.surfaceBright,
        shape = RoundedCornerShape(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val click = if (onClick != null) {
                Modifier.clickable(onClickLabel = onClickLabel, role = Role.Button, onClick = onClick)
            } else {
                Modifier.semantics(mergeDescendants = true) {}
            }
            Row(
                Modifier
                    .weight(1f)
                    .then(click)
                    .heightIn(min = 72.dp)
                    .padding(start = 16.dp, top = 10.dp, end = if (action == null) 16.dp else 8.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (avatarName != null) Avatar(avatarName, spam = spam, subject = avatarSubject)
                if (icon != null) Icon(icon, contentDescription = iconLabel, tint = iconTint)
                Column(Modifier.weight(1f)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (alert) colors.error else Color.Unspecified,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (detailIcon != null) {
                                Icon(
                                    detailIcon,
                                    contentDescription = detailIconLabel,
                                    Modifier.padding(end = 4.dp).size(16.dp),
                                    tint = detailIconTint,
                                )
                            }
                            Text(detail, style = MaterialTheme.typography.bodyMedium, color = detailColor)
                        }
                        if (recorded) RecordedTag()
                        if (place != null) PlaceTag(place)
                    }
                }
                trailing?.invoke()
            }
            if (action != null) Box(Modifier.padding(end = 8.dp)) { action() }
        }
    }
}
