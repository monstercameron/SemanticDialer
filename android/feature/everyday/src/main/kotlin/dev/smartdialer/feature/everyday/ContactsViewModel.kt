package dev.smartdialer.feature.everyday

import androidx.compose.runtime.Immutable
import androidx.lifecycle.viewModelScope
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.capability.FeatureRegistry
import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.domain.data.ContactDraft
import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.VcardExport
import dev.smartdialer.domain.data.likelyDuplicates
import dev.smartdialer.model.Contact
import dev.smartdialer.model.PersonId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.text.Collator
import java.text.Normalizer
import java.util.Locale
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

@Immutable
internal data class ContactsState(
    val contacts: Load<List<Contact>> = Load.Loading,
    val access: CapabilityState = CapabilityState.Paused(PauseReason.Unknown),
    /** The contacts as the list shows them, in the order of the page's language. */
    val sections: List<LetterSection> = emptyList(),
)

/** The list of contacts, and what is done to all of them. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class ContactsViewModel(
    private val origin: DataOrigin,
    private val contacts: ContactRepository,
    features: FeatureRegistry,
    /** Moves what the app keeps about people to the contact they were merged into. */
    follow: suspend (former: List<PersonId>, merged: PersonId) -> Unit = { _, _ -> },
    /** Where names are sorted and duplicates looked for; the page gives a background one. */
    compute: CoroutineContext = EmptyCoroutineContext,
) : PageViewModel() {
    private val retry = Retry()

    // A sample page changes nothing on the phone.
    private val manager = contacts.manager.takeIf { origin == DataOrigin.Real }

    val changes = ContactChanges(viewModelScope, manager, follow) { emit(PageEvent.Say(it)) }

    /** The language that orders the names: the phone's, until the page says which it uses. */
    private val language = MutableStateFlow(Locale.getDefault())

    private val book: Flow<Pair<Load<List<Contact>>, List<LetterSection>>> = combine(
        retry.load { contacts.contacts() },
        language,
    ) { load, locale -> load to letterSections(load.valueOr(emptyList()), locale) }.flowOn(compute)

    val state: StateFlow<ContactsState> = combine(
        book,
        features.access(origin, FeatureId.Recents),
    ) { (load, sections), access -> ContactsState(load, access, sections) }.asState(ContactsState())

    private val merging = MutableStateFlow(false)

    /** Whether the likely duplicates are on show. */
    val showingDuplicates: StateFlow<Boolean> = merging.asStateFlow()

    /** The groups that look like one contact saved more than once. Null while they are looked for. */
    val duplicates: Flow<List<List<Contact>>?> = merging.flatMapLatest { wanted ->
        if (wanted) {
            contacts.contacts().orElse(emptyList())
                .map<List<Contact>, List<List<Contact>>?>(::likelyDuplicates)
                .flowOn(compute)
        } else {
            flowOf(null)
        }
    }

    fun retry() = retry.again()

    /** Orders the names as the language of [locale] does. */
    fun orderBy(locale: Locale) {
        language.value = locale
    }

    /** Opens the editor for a new contact, or the contacts app where this app cannot write one. */
    fun newContact() {
        when {
            origin == DataOrigin.Sample -> emit(PageEvent.Say(R.string.everyday_not_enabled))
            manager == null -> emit(PageEvent.External(ExternalRequest.NewContact()))
            else -> changes.start(ContactDraft())
        }
    }

    /** Leaves the editor for the contacts app, which has every field. */
    fun newInContactsApp() {
        changes.cancel()
        emit(PageEvent.External(ExternalRequest.NewContact()))
    }

    fun showDuplicates() {
        if (manager == null) emit(PageEvent.Say(R.string.everyday_not_enabled)) else merging.value = true
    }

    fun hideDuplicates() {
        merging.value = false
    }

    /** Whether files of contacts can be read and written here; says so when not. */
    fun canTransfer(): Boolean {
        if (manager != null) return true
        emit(PageEvent.Say(R.string.everyday_not_enabled))
        return false
    }

    /** Hands the picked vCard file to the contacts app, which asks before importing. */
    fun importFrom(document: String) {
        if (canTransfer()) emit(PageEvent.External(ExternalRequest.ImportContacts(document)))
    }

    /** Writes every contact to the picked document. */
    fun exportTo(document: String) {
        val manager = manager ?: return
        viewModelScope.launch {
            val result = try {
                manager.exportVcard(document)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            emit(
                when (result) {
                    is VcardExport.Written -> PageEvent.Say(
                        if (result.skipped == 0) {
                            R.string.everyday_book_exported
                        } else {
                            R.string.everyday_book_exported_partly
                        },
                        result.contacts.toString(),
                    )

                    is VcardExport.Failed -> PageEvent.Say(R.string.everyday_book_export_failed)

                    null -> PageEvent.Say(R.string.everyday_book_export_failed)
                },
            )
        }
    }
}

/** The contacts that start with one letter. */
@Immutable
internal data class LetterSection(val letter: String, val contacts: List<Contact>)

/** The first letter of [name] as an index heading, without its accent; `#` for anything else. */
internal fun indexLetter(name: String, locale: Locale): String {
    val trimmed = name.trim()
    if (trimmed.isEmpty() || !Character.isLetter(trimmed.codePointAt(0))) return "#"
    val first = String(Character.toChars(trimmed.codePointAt(0)))
    // Only a Latin letter's accent is dropped; other scripts would be taken apart.
    val plain = Normalizer.normalize(first, Normalizer.Form.NFD).first()
    val letter = if (plain in 'a'..'z' || plain in 'A'..'Z') plain.toString() else first
    return letter.uppercase(locale)
}

/** Sorts [contacts] as the language of [locale] orders names, in sections by first letter. */
internal fun letterSections(contacts: List<Contact>, locale: Locale): List<LetterSection> {
    val order = Collator.getInstance(locale)
    return contacts
        .sortedWith { first, second -> order.compare(first.name, second.name) }
        .groupBy { indexLetter(it.name, locale) }
        .map { (letter, found) -> LetterSection(letter, found) }
}
