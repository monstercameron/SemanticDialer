package dev.smartdialer.testing.data

import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.PersonPrefsRepository
import dev.smartdialer.domain.data.PortraitRepository
import dev.smartdialer.domain.data.defaultPortrait
import dev.smartdialer.domain.data.matchesDialed
import dev.smartdialer.domain.data.matchesText
import dev.smartdialer.domain.data.samePhone
import dev.smartdialer.model.Contact
import dev.smartdialer.model.Person
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.UnsavedPerson
import kotlinx.coroutines.flow.Flow

/** Contacts, and the other people who are known, kept in memory. */
class FakeContactRepository : ContactRepository {
    private val people = State(emptyMap<PersonId, Person>())

    /** Adds a contact or an unsaved person, or replaces the one with the same id. */
    fun put(person: Person) = people.change { it + (person.id to person) }

    /** Removes a person. */
    fun remove(id: PersonId) = people.change { it - id }

    /** Whether the person with this id or number is a contact. */
    internal fun isContact(id: PersonId?, number: PhoneNumber?): Boolean =
        people.value[id] is Contact || (number != null && find(number) is Contact)

    private fun sorted(all: Map<PersonId, Person>): List<Contact> =
        all.values.filterIsInstance<Contact>().sortedBy { it.name.lowercase() }

    private fun find(number: PhoneNumber): Person? {
        val matches = people.value.values.filter { person ->
            person.numbers.any { samePhone(it.number, number) }
        }
        return matches.firstOrNull { it is Contact } ?: matches.firstOrNull { it is UnsavedPerson }
    }

    override fun contacts(query: String, limit: Int): Flow<List<Contact>> =
        people.watch { all -> sorted(all).filter { it.matchesText(query) }.take(limit) }

    override fun favorites(): Flow<List<Contact>> = people.watch { all -> sorted(all).filter { it.favorite } }

    override fun dialMatches(digits: String, limit: Int): Flow<List<Contact>> =
        people.watch { all -> sorted(all).filter { it.matchesDialed(digits) }.take(limit) }

    override fun person(id: PersonId): Flow<Person?> = people.watch { it[id] }

    override fun people(ids: Set<PersonId>): Flow<Map<PersonId, Person>> =
        people.watch { all -> all.filterKeys { it in ids } }

    override suspend fun lookup(number: PhoneNumber): Person? = find(number)

    override suspend fun setFavorite(id: PersonId, favorite: Boolean) = people.change { all ->
        val contact = all[id] as? Contact
        if (contact == null) all else all + (id to contact.copy(favorite = favorite))
    }
}

/** Person preferences kept in memory. */
class FakePersonPrefsRepository : PersonPrefsRepository {
    private val saved = State(emptyMap<PersonId, PersonPrefs>())

    override fun prefs(id: PersonId): Flow<PersonPrefs> = saved.watch { it[id] ?: PersonPrefs(id) }

    override fun changed(): Flow<Map<PersonId, PersonPrefs>> = saved.watch { it }

    override suspend fun update(id: PersonId, change: (PersonPrefs) -> PersonPrefs) = saved.change { all ->
        val next = change(all[id] ?: PersonPrefs(id))
        require(next.person == id) { "A change must keep the person." }
        if (next == PersonPrefs(id)) all - id else all + (id to next)
    }

    override suspend fun searchNotes(text: String, limit: Int): List<PersonPrefs> {
        val wanted = text.trim()
        if (wanted.isEmpty()) return emptyList()
        return saved.value.values.filter { it.note.contains(wanted, ignoreCase = true) }.take(limit)
    }

    /** Applies [change] to everyone who has choices of their own. */
    internal suspend fun updateAll(change: (PersonPrefs) -> PersonPrefs) {
        saved.value.keys.forEach { update(it, change) }
    }
}

/** Portraits kept in memory. */
class FakePortraitRepository : PortraitRepository {
    private val portraits = State(emptyMap<PersonId, Portrait>())

    override fun portrait(id: PersonId): Flow<Portrait> = portraits.watch { it[id] ?: defaultPortrait(id) }

    override fun saved(): Flow<Map<PersonId, Portrait>> = portraits.watch { it }

    override suspend fun save(portrait: Portrait) = portraits.change { it + (portrait.person to portrait) }

    override suspend fun reset(id: PersonId) = portraits.change { it - id }
}
