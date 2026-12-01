package dev.smartdialer.feature.everyday

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.smartdialer.ui.components.Avatar
import dev.smartdialer.ui.components.DialerTopBar
import dev.smartdialer.ui.nav.LocalPaneInfo
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

/** Pages this short (a phone on its side) use less chrome. */
internal val ShortHeight = 480.dp

/**
 * A scrolling single column. It stays 600dp wide and centered on wide panes. Items bring their own
 * space below them, as SegmentedGroup does.
 */
@Composable
internal fun PageColumn(modifier: Modifier = Modifier, content: LazyListScope.() -> Unit) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val side = if (maxWidth >= 640.dp) (maxWidth - 600.dp) / 2 else 16.dp
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = side, top = 4.dp, end = side, bottom = 4.dp),
            content = content,
        )
    }
}

/** A top bar above a [PageColumn]. */
@Composable
internal fun TopBarPage(
    title: String,
    navigator: Navigator,
    modifier: Modifier = Modifier,
    large: Boolean = false,
    actions: @Composable () -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    // A side rail already leads home, so a page opened from Home needs no back arrow beside it.
    val entries = navigator.entries
    val fromHome = entries.getOrNull(entries.lastIndex - 1) == Page.Home
    val showBack = navigator.canGoBack && !(LocalPaneInfo.current.hasRail && fromHome)
    Column(modifier.fillMaxSize()) {
        DialerTopBar(
            title = title,
            onBack = if (showBack) ({ navigator.back() }) else null,
            large = large,
            actions = { actions() },
        )
        PageColumn(Modifier.weight(1f), content)
    }
}

/** For buttons the design draws but that do nothing yet: they say so instead of staying silent. */
@Composable
internal fun rememberNotYet(): () -> Unit {
    val context = LocalContext.current
    return remember(context) {
        { Toast.makeText(context, "Not enabled yet", Toast.LENGTH_SHORT).show() }
    }
}

/** The small colored heading above a part of a page. */
@Composable
internal fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    // The same heading that SegmentedGroup draws.
    Text(
        text,
        modifier.padding(start = 8.dp, top = 4.dp, end = 8.dp, bottom = 8.dp).semantics { heading() },
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.primary,
    )
}

/** The large picture and name at the top of a page about one person. */
@Composable
internal fun Hero(name: String, avatarSize: Dp, modifier: Modifier = Modifier, detail: String? = null) {
    Column(
        modifier.fillMaxWidth().padding(top = 8.dp, bottom = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Avatar(name, size = avatarSize, shaped = true)
        Text(
            name,
            Modifier.padding(top = 12.dp).semantics { heading() },
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        if (detail != null) {
            Text(detail, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PlaceTag(name: String) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(8.dp)) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 1.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.LocationOn, contentDescription = "Place", Modifier.size(12.dp))
            Text(name, Modifier.padding(start = 2.dp), style = MaterialTheme.typography.labelSmall, maxLines = 1)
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
    alert: Boolean = false,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    action: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = colors.surfaceBright,
        shape = RoundedCornerShape(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier
                    .weight(1f)
                    .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
                    .heightIn(min = 72.dp)
                    .padding(start = 16.dp, top = 10.dp, end = if (action == null) 16.dp else 8.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (avatarName != null) Avatar(avatarName)
                if (icon != null) Icon(icon, contentDescription = iconLabel, tint = colors.onSurfaceVariant)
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
                                    tint = colors.onSurfaceVariant,
                                )
                            }
                            Text(detail, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                        }
                        if (place != null) PlaceTag(place)
                    }
                }
                trailing?.invoke()
            }
            if (action != null) Box(Modifier.padding(end = 8.dp)) { action() }
        }
    }
}

internal data class Option<T>(val value: T, val label: String, val heading: String? = null)

/** A dialog that picks one of a list of options and closes. */
@Composable
internal fun <T> ChoiceDialog(
    title: String,
    options: List<Option<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                options.forEach { option ->
                    if (option.heading !=
                        null
                    ) {
                        SectionTitle(option.heading, Modifier.padding(top = 12.dp, bottom = 4.dp))
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = option.value == selected, role = Role.RadioButton) {
                                onSelect(option.value)
                                onDismiss()
                            }
                            .heightIn(min = 48.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = option.value == selected, onClick = null)
                        Text(option.label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
