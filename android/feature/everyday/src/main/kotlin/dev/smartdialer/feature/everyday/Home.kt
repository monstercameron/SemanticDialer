package dev.smartdialer.feature.everyday

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMade
import androidx.compose.material.icons.automirrored.rounded.CallMissed
import androidx.compose.material.icons.automirrored.rounded.CallReceived
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.smartdialer.designsystem.LocalCallColors
import dev.smartdialer.ui.components.Avatar
import dev.smartdialer.ui.components.FilterChipRow
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.data.CallType
import dev.smartdialer.ui.data.Contact
import dev.smartdialer.ui.data.FavoritesLayout
import dev.smartdialer.ui.data.LocalAppState
import dev.smartdialer.ui.data.RecentCall
import dev.smartdialer.ui.data.SampleData
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

private val TypeFilters = listOf<Pair<String, (RecentCall) -> Boolean>>(
    "All" to { _ -> true },
    "Missed" to { call -> call.type == CallType.Missed },
    "Contacts" to { call -> contactNamed(call.name) != null },
    "Screened" to { call -> call.type == CallType.Screened },
    "Spam" to { call -> call.type == CallType.Blocked },
)

internal val CallType.icon
    get() = when (this) {
        CallType.Incoming -> Icons.AutoMirrored.Rounded.CallReceived
        CallType.Outgoing -> Icons.AutoMirrored.Rounded.CallMade
        CallType.Missed -> Icons.AutoMirrored.Rounded.CallMissed
        CallType.Screened -> Icons.Rounded.SupportAgent
        CallType.Blocked -> Icons.Rounded.Block
    }

@Composable
internal fun HomePage(navigator: Navigator, modifier: Modifier = Modifier) {
    val app = LocalAppState.current
    val store = rememberEverydayStore()
    val open: (String, Page) -> Unit = { name, page ->
        app.person = name
        navigator.open(page)
    }

    val favorites = SampleData.contacts.filter(store::isFavorite)
    val recents = store.recents()
    val tagging = app.places.tagging
    val usedPlaces = app.places.places.filter { place -> recents.any { it.placeId == place.id } }
    // A filter for a place that has gone, or with tagging off, shows everything.
    val placeFilter = store.placeFilter.takeIf { id -> tagging && usedPlaces.any { it.id == id } }
    val shown = recents.filter { call ->
        TypeFilters[store.typeFilter].second(call) && (placeFilter == null || call.placeId == placeFilter)
    }

    PageColumn(modifier) {
        item(key = "search") { HomeSearchBar(navigator, Modifier.padding(bottom = 12.dp)) }
        if (!store.bannerDismissed) {
            item(key = "banner") {
                AssistantBanner(
                    onClick = { navigator.open(Page.Setup) },
                    onDismiss = { store.bannerDismissed = true },
                    modifier = Modifier.padding(bottom = 16.dp),
                )
            }
        }
        if (favorites.isNotEmpty()) {
            item(key = "favorites") {
                Column(Modifier.padding(bottom = 16.dp)) {
                    SectionTitle("Favorites")
                    Favorites(favorites, app.favoritesLayout) { open(it, Page.InCall) }
                }
            }
        }
        item(key = "filters") {
            Column(Modifier.padding(bottom = 8.dp)) {
                FilterChipRow(TypeFilters.map { it.first }, store.typeFilter, { store.typeFilter = it })
                if (tagging && usedPlaces.isNotEmpty()) {
                    FilterChipRow(
                        options = listOf("Anywhere") + usedPlaces.map { it.name },
                        selected = usedPlaces.indexOfFirst { it.id == placeFilter } + 1,
                        onSelect = { store.placeFilter = usedPlaces.getOrNull(it - 1)?.id },
                    )
                }
            }
        }
        listOf("Today", "Yesterday", "Older").forEach { day ->
            val calls = shown.filter { it.day == day }
            if (calls.isNotEmpty()) {
                item(key = day) {
                    SegmentedGroup(title = day) {
                        calls.forEach { call ->
                            CallRow(
                                title = if (call.count > 1) "${call.name} (${call.count})" else call.name,
                                detail = "${call.note ?: call.type.name.lowercase()} · ${call.time}",
                                avatarName = call.name,
                                detailIcon = call.type.icon,
                                detailIconLabel = call.type.name,
                                place = if (tagging) app.places.byId(call.placeId)?.name else null,
                                alert = call.type == CallType.Missed || call.type == CallType.Blocked,
                                onClick = { open(call.name, Page.History) },
                                action = {
                                    IconButton(onClick = { open(call.name, Page.InCall) }) {
                                        Icon(Icons.Rounded.Call, contentDescription = "Call ${call.name}")
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
        if (shown.isEmpty()) {
            item(key = "none") { SegmentedGroup { ListRow("No calls") } }
        }
    }
}

@Composable
private fun HomeSearchBar(navigator: Navigator, modifier: Modifier = Modifier) {
    Surface(modifier, color = MaterialTheme.colorScheme.surfaceBright, shape = RoundedCornerShape(28.dp)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { navigator.open(Page.Contacts) }) {
                Icon(Icons.Rounded.Menu, contentDescription = "Contacts and settings")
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
                    "Search contacts",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = { navigator.open(Page.Settings) }) {
                Icon(Icons.Rounded.Settings, contentDescription = "Settings")
            }
        }
    }
}

/** One compact line that opens Setup and can be closed. */
@Composable
private fun AssistantBanner(onClick: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalCallColors.current
    Surface(
        modifier = modifier,
        color = colors.warnContainer,
        contentColor = colors.onWarnContainer,
        shape = RoundedCornerShape(20.dp),
    ) {
        BoxWithConstraints {
            // The longer wording needs this much room to stay on one line.
            val text = if (maxWidth >= 460.dp) {
                "Assistant paused: Shizuku isn’t running. Tap to fix."
            } else {
                "Assistant paused. Tap to fix."
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier
                        .weight(1f)
                        .clickable(role = Role.Button, onClick = onClick)
                        .heightIn(min = 48.dp)
                        .padding(start = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Warning, contentDescription = null)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Dismiss until the next restart")
                }
            }
        }
    }
}

@Composable
private fun Favorites(favorites: List<Contact>, layout: FavoritesLayout, onCall: (String) -> Unit) {
    when (layout) {
        FavoritesLayout.Row -> LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            items(favorites, key = { it.name }) { Favorite(it.name, 62.dp, onCall) }
        }

        FavoritesLayout.Grid -> Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            favorites.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    row.forEach { contact ->
                        Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
                            Favorite(contact.name, 76.dp, onCall)
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun Favorite(name: String, size: Dp, onCall: (String) -> Unit) {
    Column(
        Modifier
            .clickable(onClickLabel = "Call $name", role = Role.Button) { onCall(name) }
            .padding(2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Avatar(name, size = size)
        Text(firstName(name), style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}
