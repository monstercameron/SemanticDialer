package dev.smartdialer.feature.everyday

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.matchesText
import dev.smartdialer.domain.recording.RecordingRegions
import dev.smartdialer.model.Contact
import dev.smartdialer.model.Person
import dev.smartdialer.model.Region
import dev.smartdialer.model.RegionCode
import dev.smartdialer.model.SimId
import dev.smartdialer.ui.components.autoFocusKeyboard
import dev.smartdialer.ui.format.isolate
import dev.smartdialer.ui.format.listText
import dev.smartdialer.ui.format.rememberPhoneNumberFormat
import dev.smartdialer.ui.format.rememberRegionNames
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The dialogs of the contact page. */
internal enum class ContactDialog { Sim, Region, Note, Block, Screening, Merge }

private const val UNITED_STATES = "US-"

@Composable
internal fun ContactDialogs(
    dialog: ContactDialog,
    person: Person,
    name: String,
    state: ContactState,
    model: ContactViewModel,
    origin: DataOrigin,
    onDismiss: () -> Unit,
) {
    when (dialog) {
        ContactDialog.Sim -> {
            val default = stringResource(R.string.everyday_contact_sim_default)
            val sims = state.sims.map { Option<SimId?>(it.id, it.label(origin)) }
            ChoiceDialog(
                title = stringResource(R.string.everyday_contact_sim_title),
                // The sample's SIM rows start on a SIM; real calls can leave the choice to the phone.
                options = if (origin == DataOrigin.Sample) sims else listOf(Option<SimId?>(null, default)) + sims,
                selected = state.sim,
                onSelect = model::chooseSim,
                onDismiss = onDismiss,
            )
        }

        ContactDialog.Region -> {
            val (states, countries) = RecordingRegions.all.partition { it.code.value.startsWith(UNITED_STATES) }

            val names = rememberRegionNames()

            fun group(title: String, regions: List<Region>) = regions.mapIndexed { index, region ->
                val label = names(region.code) ?: region.name
                Option<RegionCode?>(region.code, label, heading = title.takeIf { index == 0 })
            }
            ChoiceDialog(
                title = stringResource(R.string.everyday_contact_region_title, isolate(name)),
                options = listOf(Option<RegionCode?>(null, regionGuess(state))) +
                    group(stringResource(R.string.everyday_contact_region_us), states) +
                    group(stringResource(R.string.everyday_contact_region_countries), countries),
                selected = state.prefs?.region,
                onSelect = model::chooseRegion,
                onDismiss = onDismiss,
            )
        }

        ContactDialog.Note -> NoteDialog(state.prefs?.note.orEmpty(), model::setNote, onDismiss)

        ContactDialog.Screening -> {
            val contact = person is Contact
            ChoiceDialog(
                title = stringResource(R.string.everyday_screening_title, isolate(name)),
                options = screeningChoices(contact).map { choice ->
                    Option(choice, stringResource(screeningOption(choice, contact)))
                },
                selected = screeningChoice(state.prefs?.screening, contact),
                onSelect = model::chooseScreening,
                onDismiss = onDismiss,
            )
        }

        ContactDialog.Merge -> MergeDialog(name, model, onDismiss)

        ContactDialog.Block -> {
            val number = person.primaryNumber?.number ?: return
            ConfirmDialog(
                title = stringResource(R.string.everyday_contact_block_title),
                text = stringResource(
                    R.string.everyday_contact_block_text,
                    rememberPhoneNumberFormat().display(number),
                ),
                confirm = stringResource(R.string.everyday_contact_block_confirm),
                onConfirm = { model.block(number) },
                onDismiss = onDismiss,
            )
        }
    }
}

/** Picks the contact to merge this one with, and asks before doing it. */
@Composable
private fun MergeDialog(name: String, model: ContactViewModel, onDismiss: () -> Unit) {
    val others by model.others.collectAsStateWithLifecycle(emptyList())
    var chosen by remember { mutableStateOf<Contact?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val numbers = rememberPhoneNumberFormat()
    val other = chosen
    if (other != null) {
        ConfirmDialog(
            title = stringResource(R.string.everyday_book_merge_title),
            text = stringResource(
                R.string.everyday_book_merge_text,
                listText(listOf(name, other.name), LocalConfiguration.current.locales[0], isolateItems = true),
            ),
            confirm = stringResource(R.string.everyday_book_merge),
            onConfirm = {
                model.mergeWith(other.id)
                onDismiss()
            },
            // The confirmation closes by itself after confirming too.
            onDismiss = { chosen = null },
        )
        return
    }
    val search = stringResource(R.string.everyday_search_contacts)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.everyday_book_merge_with)) },
        text = {
            Column {
                OutlinedTextField(
                    query,
                    { query = it },
                    Modifier.fillMaxWidth(),
                    label = { Text(search) },
                    singleLine = true,
                )
                // Off the main thread, as there may be tens of thousands.
                val matching by produceState(emptyList<Contact>(), others, query) {
                    value = withContext(Dispatchers.Default) { others.filter { it.matchesText(query) } }
                }
                LazyColumn {
                    items(matching, key = { it.id.value }) { contact ->
                        DialogRow(
                            contact.name,
                            onClick = { chosen = contact },
                            supporting = contact.primaryNumber?.number?.let(numbers::display),
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.everyday_cancel)) } },
    )
}

@Composable
private fun NoteDialog(note: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var draft by rememberSaveable { mutableStateOf(note) }
    val label = stringResource(R.string.everyday_contact_note)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(label) },
        text = {
            OutlinedTextField(
                draft,
                { draft = it },
                Modifier.fillMaxWidth().autoFocusKeyboard(),
                label = { Text(label) },
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(draft)
                    onDismiss()
                },
            ) { Text(stringResource(R.string.everyday_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.everyday_cancel)) } },
    )
}
