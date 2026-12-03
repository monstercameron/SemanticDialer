package dev.smartdialer.feature.everyday

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.smartdialer.designsystem.LocalCallColors
import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.model.Contact
import dev.smartdialer.model.FavoritesLayout
import dev.smartdialer.model.PersonId
import dev.smartdialer.ui.a11y.announceChanges
import dev.smartdialer.ui.components.Avatar
import dev.smartdialer.ui.components.AvatarSubject
import dev.smartdialer.ui.format.PhoneNumberFormat
import dev.smartdialer.ui.format.isolate
import dev.smartdialer.ui.format.rememberPhoneNumberFormat
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

@Composable
internal fun HomeSearchBar(navigator: Navigator, modifier: Modifier = Modifier) {
    Surface(modifier, color = MaterialTheme.colorScheme.surfaceBright, shape = RoundedCornerShape(28.dp)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { navigator.open(Page.Contacts) }) {
                Icon(
                    Icons.Rounded.Menu,
                    contentDescription = stringResource(R.string.everyday_home_menu_description),
                )
            }
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button) { navigator.open(Page.Search) }
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    stringResource(R.string.everyday_search_contacts),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = { navigator.open(Page.Settings) }) {
                Icon(
                    Icons.Rounded.Settings,
                    contentDescription = stringResource(R.string.everyday_home_settings_description),
                )
            }
        }
    }
}

/** One compact line that opens Setup and can be closed. It wraps when the words need more room. */
@Composable
internal fun AssistantBanner(
    reason: PauseReason,
    onClick: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalCallColors.current
    Surface(
        modifier = modifier,
        color = colors.warnContainer,
        contentColor = colors.onWarnContainer,
        shape = RoundedCornerShape(20.dp),
    ) {
        BoxWithConstraints {
            // The longer wording, which names the reason, needs this much room to stay on one line.
            val long = reason == PauseReason.ShizukuNotRunning && maxWidth >= 460.dp
            val text = stringResource(
                if (long) R.string.everyday_home_banner_shizuku else R.string.everyday_home_banner_short,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier
                        .weight(1f)
                        .clickable(
                            onClickLabel = stringResource(R.string.everyday_home_banner_action),
                            role = Role.Button,
                            onClick = onClick,
                        )
                        .heightIn(min = 48.dp)
                        .padding(start = 16.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Warning, contentDescription = null)
                    Spacer(Modifier.width(12.dp))
                    Text(text, Modifier.announceChanges(), style = MaterialTheme.typography.bodyMedium)
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.everyday_home_banner_dismiss_description),
                    )
                }
            }
        }
    }
}

@Composable
internal fun Favorites(
    favorites: List<Favorite>,
    layout: FavoritesLayout,
    onCall: (Favorite) -> Unit,
    onRemove: ((Favorite) -> Unit)? = null,
) {
    // Made once for all of them: it asks the phone which country it is in.
    val numbers = rememberPhoneNumberFormat()
    when (layout) {
        FavoritesLayout.Row -> LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            items(favorites, key = { it.who.id?.value.orEmpty() }) {
                FavoriteButton(it, numbers, 62.dp, onCall, onRemove)
            }
        }

        FavoritesLayout.Grid -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            favorites.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    row.forEach { favorite ->
                        Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
                            FavoriteButton(favorite, numbers, 68.dp, onCall, onRemove)
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FavoriteButton(
    favorite: Favorite,
    numbers: PhoneNumberFormat,
    size: Dp,
    onCall: (Favorite) -> Unit,
    onRemove: ((Favorite) -> Unit)? = null,
) {
    val name = favorite.who.shownName(numbers)
    val haptics = LocalHapticFeedback.current
    Column(
        Modifier
            .combinedClickable(
                onClickLabel = stringResource(R.string.everyday_call_action, isolate(name)),
                role = Role.Button,
                onClick = { onCall(favorite) },
                onLongClick = onRemove?.let { remove ->
                    {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        remove(favorite)
                    }
                },
            )
            .padding(2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Avatar(favorite.who.avatarName, size = size, subject = favorite.who.avatarSubject)
        // The first name, as it is only a label under the picture. A screen reader reads the same.
        Text(
            name.substringBefore(' '),
            Modifier.widthIn(max = 104.dp),
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Quick searchable picker to star or unstar contacts as Home favorites in 1 tap. */
@Composable
internal fun ManageFavoritesDialog(
    contacts: List<Contact>,
    onToggle: (PersonId, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val numbers = rememberPhoneNumberFormat()
    val filtered = remember(contacts, query) {
        val needle = query.trim().lowercase()
        contacts
            .filter { contact ->
                if (needle.isEmpty()) {
                    true
                } else {
                    contact.name.lowercase().contains(needle) ||
                        contact.numbers.any { it.number.raw.lowercase().contains(needle) }
                }
            }
            .sortedWith(compareByDescending<Contact> { it.favorite }.thenBy { it.name.lowercase() })
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.everyday_home_favorites_manage_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(stringResource(R.string.everyday_search_contacts)) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = if (query.isNotEmpty()) {
                        {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Rounded.Close, contentDescription = null)
                            }
                        }
                    } else {
                        null
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (filtered.isEmpty()) {
                    Text(
                        stringResource(R.string.everyday_home_favorites_empty_search),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        items(filtered, key = { it.id.value }) { contact ->
                            val primary = contact.primaryNumber?.number?.let(numbers::display)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onToggle(contact.id, !contact.favorite) }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Avatar(contact.name, size = 40.dp, subject = AvatarSubject(contact.id))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        contact.name,
                                        style = MaterialTheme.typography.bodyLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (primary != null) {
                                        Text(
                                            primary,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                IconToggleButton(
                                    checked = contact.favorite,
                                    onCheckedChange = { onToggle(contact.id, it) },
                                ) {
                                    Icon(
                                        if (contact.favorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                        contentDescription = stringResource(R.string.everyday_favorite_description),
                                        tint = if (contact.favorite) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.everyday_home_favorites_done))
            }
        },
    )
}
