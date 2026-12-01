/*
 * Finding on this phone the person a file means. A contact's id is its lookup key, which another
 * phone may give differently, so the file also says each person's name and numbers. Where those do
 * not point to exactly one contact, nobody is guessed (docs/export-format.md).
 */
package dev.smartdialer.domain.export

import dev.smartdialer.domain.data.samePhone
import dev.smartdialer.model.Contact
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import java.text.Normalizer
import java.util.Locale

/** Who an id of the file stands for, in a form another phone can recognise. */
data class ContactIdentity(
    /** The id the file uses. */
    val person: PersonId,
    val name: String,
    /** Without formatting. */
    val numbers: List<PhoneNumber>,
)

/** What the file says about a contact of the phone that writes it. */
fun Contact.identity(under: PersonId = id) =
    ContactIdentity(under, name, numbers.map { it.number.normalized() }.distinct())

/**
 * Whether an id is a contact's lookup key, as opposed to the number of someone who is not a
 * contact. A number means the same on every phone.
 */
val PersonId.isContactKey: Boolean
    get() = value.isNotBlank() && '/' !in value && !value.all { it.isDigit() || it in "+*#,;" }

private val spaces = Regex("\\s+")

private fun nameKey(name: String): String =
    Normalizer.normalize(name, Normalizer.Form.NFKC).trim().replace(spaces, " ").lowercase(Locale.ROOT)

private const val ENDING_LENGTH = 10

/** This phone's contacts, arranged for finding people. */
class ContactIndex(contacts: List<Contact>) {
    private val byId = contacts.associateBy { it.id }
    private val byName = contacts.groupBy { nameKey(it.name) }

    // Numbers that are the same phone end alike, so only those need comparing.
    private val byEnding: Map<String, List<Pair<PhoneNumber, Contact>>> = contacts
        .flatMap { contact -> contact.numbers.map { it.number to contact } }
        .groupBy { ending(it.first) }

    private fun ending(number: PhoneNumber) = number.normalized().raw.takeLast(ENDING_LENGTH)

    fun contact(id: PersonId): Contact? = byId[id]

    fun named(name: String): List<Contact> = byName[nameKey(name)].orEmpty()

    /** Everyone who has [number]. */
    fun having(number: PhoneNumber): List<Contact> =
        byEnding[ending(number)].orEmpty().filter { samePhone(it.first, number) }.map { it.second }.distinct()
}

/** Where what the file holds about one id belongs on this phone. */
sealed interface Placement {
    /** It is this person here. */
    data class Matched(val person: PersonId) : Placement

    /** The number of someone who is not a contact here either. It stays under the number. */
    data object SameNumber : Placement

    /**
     * Nobody here is this person. [numbers] are the ids this phone gives calls with their numbers
     * while they are not a contact.
     */
    data class Unmatched(val numbers: List<PersonId> = emptyList()) : Placement

    /**
     * It could be any of [candidates], or the name and numbers disagree, so it is given to none of
     * them. [numbers] are their numbers that no contact here has.
     */
    data class Ambiguous(val candidates: List<PersonId>, val numbers: List<PersonId> = emptyList()) : Placement
}

/**
 * The place of [person] among [contacts]. [identity] is what the file says about them, or null when
 * it says nothing, as files of version 1 do not.
 *
 * A lookup key that is also here, for someone with the same name or a shared number, is that
 * person. Otherwise exactly one contact must have both the name and one of the numbers. A shared
 * number under another name, several contacts that fit, or a key that is here for someone with
 * neither, is ambiguous. A name alone is enough only for someone with no numbers at all.
 */
fun placement(person: PersonId, identity: ContactIdentity?, contacts: ContactIndex): Placement {
    if (!person.isContactKey) {
        val owners = contacts.having(PhoneNumber(person.value))
        return when (owners.size) {
            0 -> Placement.SameNumber
            1 -> Placement.Matched(owners.single().id)
            else -> Placement.Ambiguous(owners.map { it.id })
        }
    }
    val sameKey = contacts.contact(person)
    if (identity == null) return if (sameKey != null) Placement.Matched(person) else Placement.Unmatched()

    val sharing = identity.numbers.flatMap(contacts::having).distinct()
    val namesakes = contacts.named(identity.name)
    if (sameKey != null && (sameKey in sharing || sameKey in namesakes)) return Placement.Matched(person)

    val free = identity.numbers.filter { contacts.having(it).isEmpty() }.map(PersonId::ofNumber).distinct()
    val both = if (identity.numbers.isEmpty()) namesakes else sharing.filter { it in namesakes }
    if (both.size == 1) return Placement.Matched(both.single().id)
    // Whoever has the file's key here may be the person, renamed and renumbered.
    val doubtful = (both.ifEmpty { sharing } + listOfNotNull(sameKey)).map { it.id }
    return if (doubtful.isEmpty()) Placement.Unmatched(free) else Placement.Ambiguous(doubtful, free)
}
