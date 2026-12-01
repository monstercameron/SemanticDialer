// Choosing who the keypad's keys 2 to 9 call.

package dev.smartdialer.feature.everyday

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.smartdialer.domain.data.matchesText
import dev.smartdialer.model.Contact
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.SPEED_DIAL_KEYS
import dev.smartdialer.ui.format.rememberPhoneNumberFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A row of a dialog's list: a title and perhaps a second line, pressed as a whole. */
@Composable
internal fun DialogRow(title: String, onClick: () -> Unit, supporting: String? = null) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(vertical = 8.dp),
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        if (supporting != null) {
            Text(
                supporting,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** The keys and who each calls. Pressing one changes it. */
@Composable
internal fun SpeedDialList(assigned: Map<Int, String>, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.everyday_speed_title)) },
        text = {
            LazyColumn {
                items(SPEED_DIAL_KEYS.toList(), key = { it }) { key ->
                    DialogRow(
                        stringResource(R.string.everyday_speed_key, key),
                        onClick = { onPick(key) },
                        supporting = assigned[key] ?: stringResource(R.string.everyday_speed_not_set),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.everyday_close)) } },
    )
}

/** Picks the contact and number that [key] calls. */
@Composable
internal fun SpeedDialPicker(
    key: Int,
    choices: List<Contact>,
    assigned: Boolean,
    onChoose: (PersonId, PhoneNumber) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val numbers = rememberPhoneNumberFormat()
    // Off the main thread, as there may be tens of thousands. Null until the first search is done.
    val shown by produceState<List<Pair<Contact, PhoneNumber>>?>(null, choices, query) {
        value = withContext(Dispatchers.Default) {
            choices.filter { it.matchesText(query) }.flatMap { contact -> contact.numbers.map { contact to it.number } }
        }
    }
    val search = stringResource(R.string.everyday_search_contacts)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.everyday_speed_set, key)) },
        text = {
            Column {
                OutlinedTextField(
                    query,
                    { query = it },
                    Modifier.fillMaxWidth(),
                    label = { Text(search) },
                    singleLine = true,
                )
                LazyColumn {
                    // A contact may hold one number twice, so the place in the list is part of the key.
                    itemsIndexed(shown.orEmpty(), key = { index, (contact, _) ->
                        "${contact.id.value}#$index"
                    }) { _, row ->
                        val (contact, number) = row
                        DialogRow(
                            contact.name,
                            onClick = { onChoose(contact.id, number) },
                            supporting = numbers.display(number),
                        )
                    }
                    if (shown?.isEmpty() == true) {
                        item { Text(stringResource(R.string.everyday_search_none), Modifier.padding(top = 12.dp)) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.everyday_cancel)) } },
        dismissButton = if (assigned) {
            { TextButton(onClick = onClear) { Text(stringResource(R.string.everyday_speed_clear)) } }
        } else {
            null
        },
    )
}
