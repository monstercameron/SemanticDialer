package dev.smartdialer.feature.everyday

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.ui.components.Avatar
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.LocalFeatures
import dev.smartdialer.ui.nav.LocalRepositories
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

/** The entry of Contacts: it reads what the app hands to pages. */
@Composable
internal fun ContactsPage(navigator: Navigator, modifier: Modifier = Modifier) {
    val data = LocalRepositories.current
    val features = LocalFeatures.current
    val model = viewModel(key = "everyday:contacts:${data.origin}") {
        ContactsViewModel(data.origin, data.contacts, features)
    }
    val state by model.state.collectAsStateWithLifecycle()
    PageEffects(model, navigator)
    ContactsScreen(state, model, navigator, modifier)
}

@Composable
private fun ContactsScreen(
    state: ContactsState,
    model: ContactsViewModel,
    navigator: Navigator,
    modifier: Modifier = Modifier,
) {
    val locale = LocalConfiguration.current.locales[0]
    val loaded = state.contacts
    val sections = remember(loaded, locale) { letterSections(loaded.valueOr(emptyList()), locale) }
    val favorite = stringResource(R.string.everyday_favorite_description)

    TopBarPage(
        title = stringResource(R.string.everyday_contacts_title),
        navigator = navigator,
        modifier = modifier,
        large = true,
        actions = {
            IconButton(onClick = { navigator.open(Page.Portraits) }) {
                Icon(
                    Icons.Rounded.PhotoLibrary,
                    contentDescription = stringResource(R.string.everyday_contacts_portraits_description),
                )
            }
            IconButton(onClick = { navigator.open(Page.Search) }) {
                Icon(
                    Icons.Rounded.Search,
                    contentDescription = stringResource(R.string.everyday_contacts_search_description),
                )
            }
            IconButton(onClick = model::newContact) {
                Icon(
                    Icons.Rounded.PersonAdd,
                    contentDescription = stringResource(R.string.everyday_contacts_new_description),
                )
            }
        },
    ) {
        if (state.access.needsNotice) {
            item(key = "access") {
                AccessNotice(FeatureId.Recents, state.access, navigator, Destination.of(Page.Contacts))
            }
        }
        when (loaded) {
            Load.Loading -> item(key = "loading") { LoadingRow() }

            Load.Failed -> item(key = "failed") { FailedRow(model::retry) }

            is Load.Ready -> if (loaded.value.isEmpty() && !state.access.needsNotice) {
                item(key = "none") { MessageRow(stringResource(R.string.everyday_contacts_none)) }
            }
        }
        sections.forEach { section ->
            segmentedItems(
                items = section.contacts,
                key = { "contact:${it.id.value}" },
                headingKey = "letter:${section.letter}",
                heading = { section.letter },
            ) { contact, segment ->
                SegmentRow(
                    title = contact.name,
                    segment = segment,
                    onClick = { navigator.open(Destination.Contact(contact.id)) },
                    leading = { Avatar(contact.name) },
                    trailing = if (contact.favorite) {
                        { Icon(Icons.Rounded.Star, contentDescription = favorite) }
                    } else {
                        null
                    },
                )
            }
        }
    }
}
