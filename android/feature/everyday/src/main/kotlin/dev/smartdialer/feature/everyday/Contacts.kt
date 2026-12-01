package dev.smartdialer.feature.everyday

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.smartdialer.ui.components.Avatar
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.data.LocalAppState
import dev.smartdialer.ui.data.SampleData
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

@Composable
internal fun ContactsPage(navigator: Navigator, modifier: Modifier = Modifier) {
    val app = LocalAppState.current
    val store = rememberEverydayStore()
    val letters = SampleData.contacts.sortedBy { it.name.lowercase() }.groupBy { it.name.first().uppercaseChar() }

    val notYet = rememberNotYet()

    TopBarPage(
        title = "Contacts",
        navigator = navigator,
        modifier = modifier,
        large = true,
        actions = {
            IconButton(onClick = { navigator.open(Page.Portraits) }) {
                Icon(Icons.Rounded.PhotoLibrary, contentDescription = "Portraits")
            }
            IconButton(onClick = { navigator.open(Page.Search) }) {
                Icon(Icons.Rounded.Search, contentDescription = "Search")
            }
            // The design has no page for adding a contact yet.
            IconButton(onClick = notYet) {
                Icon(Icons.Rounded.PersonAdd, contentDescription = "New contact")
            }
        },
    ) {
        letters.forEach { (letter, contacts) ->
            item(key = letter.toString()) {
                SegmentedGroup(title = letter.toString()) {
                    contacts.forEach { contact ->
                        ListRow(
                            title = contact.name,
                            leading = { Avatar(contact.name) },
                            trailing = if (store.isFavorite(contact)) {
                                { Icon(Icons.Rounded.Star, contentDescription = "Favorite") }
                            } else {
                                null
                            },
                            onClick = {
                                app.person = contact.name
                                navigator.open(Page.Contact)
                            },
                        )
                    }
                }
            }
        }
    }
}
