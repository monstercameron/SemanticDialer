package dev.smartdialer.feature.settings.assistant

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.settings.R
import dev.smartdialer.feature.settings.common.SettingsDialog
import dev.smartdialer.model.Contact
import dev.smartdialer.model.PersonId

/** Chooses the people who are always recorded. [contacts] is null while they are being read. */
@Composable
internal fun SelectedContactsDialog(
    contacts: List<Contact>?,
    selected: Set<PersonId>,
    onSelect: (PersonId, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    SettingsDialog(
        stringResource(R.string.settings_recording_selected),
        onDismiss = onDismiss,
        // The list scrolls itself, since there may be thousands of contacts.
        scrolls = false,
    ) {
        when {
            contacts == null -> Text(stringResource(R.string.settings_recording_reading_contacts))

            contacts.isEmpty() -> Text(stringResource(R.string.settings_recording_no_contacts))

            else -> LazyColumn {
                items(contacts, key = { it.id.value }) { contact ->
                    val chosen = contact.id in selected
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .toggleable(value = chosen, role = Role.Checkbox) { onSelect(contact.id, it) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = chosen, onCheckedChange = null)
                        Text(
                            contact.name,
                            Modifier.padding(start = 12.dp),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }
        }
    }
}
