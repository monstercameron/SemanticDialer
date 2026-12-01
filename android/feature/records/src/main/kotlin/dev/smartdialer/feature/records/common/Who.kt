package dev.smartdialer.feature.records.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.res.stringResource
import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.personId
import dev.smartdialer.feature.records.R
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.ui.format.PhoneNumberFormat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map

/** Who a record is about: whatever is known of them. */
@Immutable
internal data class Who(val name: String?, val number: PhoneNumber?, val person: PersonId?) {
    /** What the avatar is drawn from: initials of a name, or a person icon. Never shown as text. */
    val avatarName: String get() = name ?: number?.raw.orEmpty()
}

/** This party, known as [name] when one is saved or found. */
internal fun Party.who(name: String? = null) = Who(name, (this as? Party.Known)?.number, personId)

/** The words to know them by: the name, else the number, else that the number is hidden. */
internal fun Who.label(numbers: PhoneNumberFormat, hidden: String): String =
    name ?: number?.let(numbers::display) ?: hidden

@Composable
internal fun Who.label(numbers: PhoneNumberFormat): String =
    label(numbers, stringResource(R.string.records_hidden_number))

/** Adds to each item who its party is, with the name the contacts have for them now. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun <T, R> Flow<List<T>>.named(
    contacts: ContactRepository,
    party: (T) -> Party,
    combine: (T, Who) -> R,
): Flow<List<R>> = flatMapLatest { items ->
    val ids = items.mapNotNull { party(it).personId }.toSet()
    contacts.people(ids).map { people ->
        items.map { item -> combine(item, party(item).who(people[party(item).personId]?.name)) }
    }
}
