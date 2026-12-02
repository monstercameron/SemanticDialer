// Creating and editing a contact, and merging contacts, as both contact pages do it.

package dev.smartdialer.feature.everyday

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.smartdialer.domain.data.ContactChangeResult
import dev.smartdialer.domain.data.ContactDraft
import dev.smartdialer.domain.data.ContactManager
import dev.smartdialer.domain.data.ContactProblem
import dev.smartdialer.domain.data.EditableEmail
import dev.smartdialer.domain.data.EditableNumber
import dev.smartdialer.model.NumberKind
import dev.smartdialer.model.PersonId
import dev.smartdialer.ui.components.FilterChipRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

@get:StringRes
internal val ContactProblem.words: Int
    get() = when (this) {
        ContactProblem.NoPermission -> R.string.everyday_book_no_permission
        ContactProblem.NotFound -> R.string.everyday_book_not_found
        ContactProblem.ReadOnly -> R.string.everyday_book_read_only
        ContactProblem.Empty -> R.string.everyday_book_empty
        ContactProblem.NotMerged -> R.string.everyday_book_not_merged
        ContactProblem.Failed -> R.string.everyday_book_failed
    }

/**
 * The changes a page makes to the contacts. The draft is kept here while it is written, so that
 * turning the phone loses nothing.
 */
internal class ContactChanges(
    private val scope: CoroutineScope,
    private val manager: ContactManager?,
    /** Moves what the app keeps about people to the contact they were merged into or renamed to. */
    private val follow: suspend (former: List<PersonId>, merged: PersonId) -> Unit,
    private val say: (Int) -> Unit,
) {
    private val shown = MutableStateFlow<ContactDraft?>(null)
    private var busy = false

    /** The contact being written, or null when no editor is open. */
    val draft: StateFlow<ContactDraft?> = shown.asStateFlow()

    fun start(draft: ContactDraft) {
        // A contact without a number gets a field to put one in.
        shown.value = if (draft.numbers.isEmpty()) draft.copy(numbers = listOf(EditableNumber(""))) else draft
    }

    fun change(draft: ContactDraft) {
        if (shown.value != null) shown.value = draft
    }

    fun cancel() {
        shown.value = null
    }

    /** Saves the draft. A refused save keeps the editor open with what was written. */
    fun save(saved: (PersonId?) -> Unit = {}) {
        val manager = manager ?: return
        val draft = shown.value ?: return
        once {
            when (val result = manager.save(draft)) {
                is ContactChangeResult.Done -> {
                    shown.value = null
                    val former = draft.id
                    val now = result.person
                    // A change, such as a new name, can give the contact a new id.
                    val kept = former == null || now == null || former == now ||
                        attempt { follow(listOf(former), now) }
                    say(if (kept) R.string.everyday_book_saved else R.string.everyday_book_saved_choices_left)
                    saved(now)
                }

                is ContactChangeResult.Refused -> say(result.problem.words)
            }
        }
    }

    /** Joins [people] into one contact; the first is the one the user started from. */
    fun merge(people: List<PersonId>, merged: (PersonId?) -> Unit = {}) {
        val manager = manager ?: return
        once {
            when (val result = manager.merge(people)) {
                is ContactChangeResult.Done -> {
                    val into = result.person
                    val moved = into != null && attempt { follow(people, into) }
                    say(if (moved) R.string.everyday_book_merged else R.string.everyday_book_merged_choices_left)
                    merged(into)
                }

                is ContactChangeResult.Refused -> say(result.problem.words)
            }
        }
    }

    // A second tap while a change is being made starts no second one.
    private fun once(work: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                if (!attempt(work)) say(R.string.everyday_book_failed)
            } finally {
                busy = false
            }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun attempt(work: suspend () -> Unit): Boolean = try {
        work()
        true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failed: Exception) {
        false
    }
}

/** The editor of a name, phone numbers and email addresses. */
@Composable
internal fun ContactEditorDialog(
    draft: ContactDraft,
    onChange: (ContactDraft) -> Unit,
    onSave: () -> Unit,
    onOtherApp: () -> Unit,
    onDismiss: () -> Unit,
) {
    val name = stringResource(R.string.everyday_book_name)
    val number = stringResource(R.string.everyday_book_number)
    val kinds = NumberKind.entries.map { stringResource(it.label) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (draft.id == null) R.string.everyday_contacts_new_description else R.string.everyday_book_edit,
                ),
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    draft.name,
                    { onChange(draft.copy(name = it)) },
                    Modifier.fillMaxWidth(),
                    label = { Text(name) },
                    singleLine = true,
                )
                draft.numbers.forEachIndexed { index, entry ->
                    fun put(next: EditableNumber) = onChange(
                        draft.copy(numbers = draft.numbers.mapIndexed { at, old -> if (at == index) next else old }),
                    )
                    OutlinedTextField(
                        entry.number,
                        { put(entry.copy(number = it)) },
                        Modifier.fillMaxWidth().padding(top = 12.dp),
                        label = { Text(number) },
                        supportingText = entry.customLabel?.let { label -> { Text(label) } },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        singleLine = true,
                    )
                    FilterChipRow(
                        options = kinds,
                        selected = entry.kind.ordinal,
                        onSelect = {
                            val kind = NumberKind.entries[it]
                            // The user's own name for a kind goes with that kind.
                            if (kind != entry.kind) put(entry.copy(kind = kind, customLabel = null))
                        },
                    )
                    TextButton(
                        onClick = {
                            onChange(draft.copy(numbers = draft.numbers.filterIndexed { at, _ -> at != index }))
                        },
                    ) { Text(stringResource(R.string.everyday_book_remove_number)) }
                }
                TextButton(onClick = { onChange(draft.copy(numbers = draft.numbers + EditableNumber(""))) }) {
                    Text(stringResource(R.string.everyday_book_add_number))
                }
                draft.emails.forEachIndexed { index, entry ->
                    OutlinedTextField(
                        entry.address,
                        { address ->
                            val emails = draft.emails.toMutableList().apply { this[index] = entry.copy(address) }
                            onChange(draft.copy(emails = emails))
                        },
                        Modifier.fillMaxWidth().padding(top = 12.dp),
                        label = { Text(stringResource(R.string.everyday_contact_email)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        singleLine = true,
                    )
                    TextButton(
                        onClick = {
                            onChange(draft.copy(emails = draft.emails.filterIndexed { at, _ -> at != index }))
                        },
                    ) { Text(stringResource(R.string.everyday_book_remove_email)) }
                }
                TextButton(onClick = { onChange(draft.copy(emails = draft.emails + EditableEmail(""))) }) {
                    Text(stringResource(R.string.everyday_book_add_email))
                }
                TextButton(onClick = onOtherApp) { Text(stringResource(R.string.everyday_book_other_app)) }
            }
        },
        confirmButton = { TextButton(onClick = onSave) { Text(stringResource(R.string.everyday_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.everyday_cancel)) } },
    )
}
