package dev.smartdialer.feature.everyday

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.recording.RecordingRegions
import dev.smartdialer.model.Person
import dev.smartdialer.model.Region
import dev.smartdialer.model.RegionCode
import dev.smartdialer.model.SimId
import dev.smartdialer.ui.format.isolate
import dev.smartdialer.ui.format.rememberPhoneNumberFormat

/** The dialogs of the contact page. */
internal enum class ContactDialog { Sim, Region, Note, Block }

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

            fun group(title: String, regions: List<Region>) = regions.mapIndexed { index, region ->
                Option<RegionCode?>(region.code, region.name, heading = title.takeIf { index == 0 })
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

@Composable
private fun NoteDialog(note: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var draft by rememberSaveable { mutableStateOf(note) }
    val label = stringResource(R.string.everyday_contact_note)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(label) },
        text = { OutlinedTextField(draft, { draft = it }, Modifier.fillMaxWidth(), label = { Text(label) }) },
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
