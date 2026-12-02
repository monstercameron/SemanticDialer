package dev.smartdialer.feature.everyday

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.data.followMerge
import dev.smartdialer.model.Contact
import dev.smartdialer.ui.components.Avatar
import dev.smartdialer.ui.components.AvatarSubject
import dev.smartdialer.ui.format.listText
import dev.smartdialer.ui.format.rememberPhoneNumberFormat
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.LocalFeatures
import dev.smartdialer.ui.nav.LocalRepositories
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page
import kotlinx.coroutines.Dispatchers

/** The entry of Contacts: it reads what the app hands to pages. */
@Composable
internal fun ContactsPage(navigator: Navigator, modifier: Modifier = Modifier) {
    val data = LocalRepositories.current
    val features = LocalFeatures.current
    val model = viewModel(key = "everyday:contacts:${data.origin}") {
        ContactsViewModel(data.origin, data.contacts, features, data::followMerge, Dispatchers.Default)
    }
    val state by model.state.collectAsStateWithLifecycle()
    PageEffects(model, navigator)
    ContactsScreen(state, model, navigator, modifier)
    ContactsDialogs(model)
}

/** The editor for a new contact and the duplicates, whichever is open. */
@Composable
private fun ContactsDialogs(model: ContactsViewModel) {
    val draft by model.changes.draft.collectAsStateWithLifecycle()
    draft?.let {
        ContactEditorDialog(
            it,
            onChange = model.changes::change,
            onSave = { model.changes.save() },
            onOtherApp = model::newInContactsApp,
            onDismiss = model.changes::cancel,
        )
    }
    val showing by model.showingDuplicates.collectAsStateWithLifecycle()
    if (showing) {
        val found by model.duplicates.collectAsStateWithLifecycle(null)
        DuplicatesDialog(
            found,
            onMerge = { group -> model.changes.merge(group.map { it.id }) },
            onDismiss = model::hideDuplicates,
        )
    }
}

/** Each group that may be one contact; merging one asks first. */
@Composable
internal fun DuplicatesDialog(found: List<List<Contact>>?, onMerge: (List<Contact>) -> Unit, onDismiss: () -> Unit) {
    var chosen by remember { mutableStateOf<List<Contact>?>(null) }
    val numbers = rememberPhoneNumberFormat()
    val locale = LocalConfiguration.current.locales[0]
    val group = chosen
    if (group != null) {
        ConfirmDialog(
            title = stringResource(R.string.everyday_book_merge_title),
            text = stringResource(
                R.string.everyday_book_merge_text,
                listText(group.map { it.name }, locale, isolateItems = true),
            ),
            confirm = stringResource(R.string.everyday_book_merge),
            onConfirm = { onMerge(group) },
            onDismiss = { chosen = null },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.everyday_book_duplicates)) },
        text = {
            LazyColumn {
                if (found == null) {
                    item { Text(stringResource(R.string.everyday_loading)) }
                } else if (found.isEmpty()) {
                    item { Text(stringResource(R.string.everyday_book_no_duplicates)) }
                }
                // i18n-ok: a stable item key.
                items(found.orEmpty(), key = { group -> group.joinToString { it.id.value } }) { same ->
                    val phones = same.flatMap { it.numbers }.map { numbers.display(it.number) }.distinct()
                    DialogRow(
                        listText(same.map { it.name }, locale, isolateItems = true),
                        onClick = { chosen = same },
                        supporting = listText(phones, locale),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.everyday_close)) } },
    )
}

/** Merging duplicates, and files of contacts through the phone's own file pickers. */
@Composable
private fun ContactsMenu(model: ContactsViewModel) {
    var open by remember { mutableStateOf(false) }
    val fileName = stringResource(R.string.everyday_book_file_name)
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { picked ->
        picked?.let { model.importFrom(it.toString()) }
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(VCARD_TYPE)) { picked ->
        picked?.let { model.exportTo(it.toString()) }
    }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(
                Icons.Rounded.MoreVert,
                contentDescription = stringResource(R.string.everyday_history_more_description),
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            fun choose(action: () -> Unit) {
                open = false
                action()
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.everyday_book_duplicates)) },
                onClick = { choose(model::showDuplicates) },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.everyday_book_import)) },
                onClick = {
                    // Files of contacts go by either of two types.
                    choose { if (model.canTransfer()) import.launch(arrayOf(VCARD_TYPE, "text/vcard")) }
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.everyday_book_export)) },
                onClick = { choose { if (model.canTransfer()) export.launch(fileName) } },
            )
        }
    }
}

@Composable
private fun ContactsScreen(
    state: ContactsState,
    model: ContactsViewModel,
    navigator: Navigator,
    modifier: Modifier = Modifier,
) {
    val locale = LocalConfiguration.current.locales[0]
    LaunchedEffect(model, locale) { model.orderBy(locale) }
    val loaded = state.contacts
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
            ContactsMenu(model)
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
        state.sections.forEach { section ->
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
                    leading = { Avatar(contact.name, subject = AvatarSubject(contact.id)) },
                    trailing = if (contact.favorite) {
                        {
                            Icon(
                                Icons.Rounded.Star,
                                contentDescription = favorite,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    } else {
                        null
                    },
                )
            }
        }
    }
}
