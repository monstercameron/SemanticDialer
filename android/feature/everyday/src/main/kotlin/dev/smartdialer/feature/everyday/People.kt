// How the pages know the other end of a call: by typed ids and numbers, never by a shown name.

package dev.smartdialer.feature.everyday

import androidx.compose.runtime.Immutable
import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.personId
import dev.smartdialer.model.NumberKind
import dev.smartdialer.model.Party
import dev.smartdialer.model.Person
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonNumber
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.SAMPLE_ID_PREFIX
import dev.smartdialer.model.UnsavedPerson
import dev.smartdialer.ui.components.AvatarSubject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** The other end of a call, as far as it is known. All parts are null for a hidden number. */
@Immutable
internal data class Who(
    val id: PersonId? = null,
    val name: String? = null,
    val number: PhoneNumber? = null,
    /** Marked as likely spam. */
    val spam: Boolean = false,
) {
    /** What stands for this person in an avatar: never a formatted number. Empty when hidden. */
    val avatarName: String get() = name ?: number?.raw.orEmpty()

    /** Whose picture the avatar shows. Null for a hidden number. */
    val avatarSubject: AvatarSubject? get() = id?.let(::AvatarSubject)
}

/** Who [party] is, using the [people] already looked up and the [spam] numbers. */
internal fun whoIs(party: Party, people: Map<PersonId, Person>, spam: Set<PhoneNumber> = emptySet()): Who {
    val id = party.personId
    val person = id?.let { people[it] }
    val number = (party as? Party.Known)?.number
    return Who(id, person?.name, number, likelySpam(person, number, spam))
}

/** The number to call or text when none was picked: a mobile before any other. */
internal val Person.primaryNumber: PersonNumber?
    get() = numbers.firstOrNull { it.kind == NumberKind.Mobile } ?: numbers.firstOrNull()

private const val NUMBER_CHARACTERS = "0123456789+*#()-. "

/**
 * The person behind [id] when the contacts do not have them: for an id made from a number, someone
 * known by that number; otherwise null.
 */
internal fun personFromNumber(id: PersonId): Person? {
    val text = id.value.removePrefix(SAMPLE_ID_PREFIX)
    if (text.none { it.isDigit() } || !text.all { it in NUMBER_CHARACTERS }) return null
    return UnsavedPerson(id, listOf(PersonNumber(PhoneNumber(text))))
}

/** The person with [id]: from the contacts, or known only by the number the id was made from. */
internal fun ContactRepository.personOrNumber(id: PersonId): Flow<Person?> =
    person(id).map { it ?: personFromNumber(id) }
