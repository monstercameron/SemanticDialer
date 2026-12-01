package dev.smartdialer.domain.data

import dev.smartdialer.model.Contact
import dev.smartdialer.model.Party
import dev.smartdialer.model.Person
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import kotlinx.coroutines.flow.Flow
import java.text.Normalizer

/** The people in the phone's contacts. Lists are ordered by name, ignoring case. */
interface ContactRepository {
    /** The contacts [matching][matchesText] [query]; a blank query matches everyone. */
    fun contacts(query: String = "", limit: Int = Int.MAX_VALUE): Flow<List<Contact>>

    /** The contacts marked as favorites. */
    fun favorites(): Flow<List<Contact>>

    /** The contacts [matching][matchesDialed] the keys typed so far; none for no keys. */
    fun dialMatches(digits: String, limit: Int): Flow<List<Contact>>

    /** One person, or null when [id] is not known. */
    fun person(id: PersonId): Flow<Person?>

    /** The known people among [ids], to name the entries of a list. */
    fun people(ids: Set<PersonId>): Flow<Map<PersonId, Person>>

    /**
     * Who has [number]: a contact before anyone else, or null. Numbers that [match][samePhone]
     * must be found.
     */
    suspend fun lookup(number: PhoneNumber): Person?

    /** Marks or unmarks a favorite. Does nothing for someone who is not a contact. */
    suspend fun setFavorite(id: PersonId, favorite: Boolean)

    /** Creating, editing, merging and exporting these contacts, or null where they cannot be changed. */
    val manager: ContactManager? get() = null
}

/** The id this party's history and choices are kept under, or null for a hidden number. */
val Party.personId: PersonId?
    get() = when (this) {
        is Party.Known -> person ?: PersonId.ofNumber(number)
        Party.Hidden -> null
    }

/**
 * Whether two numbers are written for the same phone: the same once formatting is removed, or the
 * same North American number with and without its leading `1` or `+1`. For naming callers only,
 * not for blocking or emergency decisions.
 */
fun samePhone(first: PhoneNumber, second: PhoneNumber): Boolean = national(first) == national(second)

internal fun national(number: PhoneNumber): String {
    val text = number.normalized().raw
    return when {
        text.length == 12 && text.startsWith("+1") -> text.drop(2)
        text.length == 11 && text.startsWith("1") -> text.drop(1)
        else -> text
    }
}

/**
 * Whether a typed search finds this contact: part of the name, ignoring case, or, for a search
 * written like a number, part of one of the numbers.
 */
fun Contact.matchesText(query: String): Boolean = ContactSearch(this).matchesText(query)

/**
 * Keypad matching: [typed] spells the start of any word of the name, ignoring accents, or is part
 * of one of the numbers.
 */
fun Contact.matchesDialed(typed: String): Boolean = ContactSearch(this).matchesDialed(typed)

/**
 * A contact ready to be searched. What [matchesText] and [matchesDialed] compare is worked out when
 * first needed and then kept, so that each further key typed over a large directory stays cheap.
 */
class ContactSearch(val contact: Contact) {
    /** The digits of each number, apart from one another. */
    private val numberDigits: String by lazy(LazyThreadSafetyMode.PUBLICATION) {
        contact.numbers.joinToString(" ") { it.number.raw.filter(Char::isDigit) }
    }

    /** The keys that spell each word of the name, each after a space. */
    private val spelled: String by lazy(LazyThreadSafetyMode.PUBLICATION) {
        contact.name.split(' ', '-').joinToString("") { " " + keypadDigits(it) }
    }

    /** As the function [Contact.matchesText]. */
    fun matchesText(query: String): Boolean {
        val wanted = query.trim()
        if (contact.name.contains(wanted, ignoreCase = true)) return true
        if (!wanted.all { it.isDigit() || it in "+-() ." }) return false
        val digits = wanted.filter(Char::isDigit)
        return digits.isNotEmpty() && digits in numberDigits
    }

    /** As the function [Contact.matchesDialed]. */
    fun matchesDialed(typed: String): Boolean {
        if (typed.isEmpty() || ' ' in typed) return false
        return " $typed" in spelled || typed in numberDigits
    }
}

private val keypadLetters = listOf("ABC", "DEF", "GHI", "JKL", "MNO", "PQRS", "TUV", "WXYZ")

private fun keypadDigits(word: String): String = buildString {
    Normalizer.normalize(word, Normalizer.Form.NFD).uppercase().forEach { char ->
        if (char.isDigit()) {
            append(char)
        } else {
            val key = keypadLetters.indexOfFirst { char in it }
            if (key >= 0) append(key + 2)
        }
    }
}
