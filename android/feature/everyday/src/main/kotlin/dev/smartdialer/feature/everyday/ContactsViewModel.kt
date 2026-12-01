package dev.smartdialer.feature.everyday

import androidx.compose.runtime.Immutable
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.capability.FeatureRegistry
import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.model.Contact
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import java.text.Collator
import java.text.Normalizer
import java.util.Locale

@Immutable
internal data class ContactsState(
    val contacts: Load<List<Contact>> = Load.Loading,
    val access: CapabilityState = CapabilityState.Paused(PauseReason.Unknown),
)

/** The list of contacts. */
internal class ContactsViewModel(
    private val origin: DataOrigin,
    contacts: ContactRepository,
    features: FeatureRegistry,
) : PageViewModel() {
    private val retry = Retry()

    val state: StateFlow<ContactsState> = combine(
        retry.load { contacts.contacts() },
        features.access(origin, FeatureId.Recents),
        ::ContactsState,
    ).asState(ContactsState())

    fun retry() = retry.again()

    /** A new contact is made in the contacts app. A sample page changes nothing on the phone. */
    fun newContact() = emit(
        if (origin == DataOrigin.Sample) {
            PageEvent.Say(R.string.everyday_not_enabled)
        } else {
            PageEvent.External(ExternalRequest.NewContact())
        },
    )
}

/** The contacts that start with one letter. */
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
