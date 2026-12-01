package dev.smartdialer.testing.data

import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.PersonPrefsRepository
import dev.smartdialer.domain.data.PortraitRepository
import dev.smartdialer.domain.data.defaultPortrait
import dev.smartdialer.model.Contact
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonNumber
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.PersonSound
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.PortraitType
import dev.smartdialer.model.RingMode
import dev.smartdialer.model.SimId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope

/** An empty contact list, and a way to add to it as the phone would. */
class ContactHarness(val contacts: ContactRepository, val add: suspend (Contact) -> Contact)

/** What every [ContactRepository] must do. */
class ContactContract(harness: suspend TestScope.() -> ContactHarness) : Contract<ContactHarness>(harness) {
    private suspend fun ContactHarness.person(name: String, number: String, favorite: Boolean = false) = add(
        Contact(PersonId(name), name, listOf(PersonNumber(PhoneNumber(number))), favorite),
    )

    private fun List<Contact>.names() = map { it.name }

    init {
        case("lists by name and searches name and number") { h ->
            h.person("ben", "(415) 555-0134")
            h.person("Ada Okafor", "(415) 555-0112")
            expectEquals(listOf("Ada Okafor", "ben"), h.contacts.contacts().first().names())
            expectEquals(listOf("Ada Okafor"), h.contacts.contacts(" oka ").first().names())
            expectEquals(listOf("ben"), h.contacts.contacts("555-0134").first().names())
            expectEquals(emptyList<String>(), h.contacts.contacts("zed").first().names())
            expectEquals(listOf("Ada Okafor"), h.contacts.contacts(limit = 1).first().names())
        }
        case("matches keypad digits against name words and numbers") { h ->
            h.person("Ada Okafor", "(415) 555-0112")
            h.person("Zoë Brandt", "(510) 555-0166")
            expectEquals(listOf("Ada Okafor"), h.contacts.dialMatches("652", 5).first().names())
            expectEquals(listOf("Zoë Brandt"), h.contacts.dialMatches("963", 5).first().names())
            expectEquals(listOf("Zoë Brandt"), h.contacts.dialMatches("5550166", 5).first().names())
            expectEquals(emptyList<String>(), h.contacts.dialMatches("", 5).first().names())
            expectEquals(1, h.contacts.dialMatches("555", 1).first().size)
        }
        case("finds people by id and by number however it is written") { h ->
            val ada = h.person("Ada", "(415) 555-0112")
            expectEquals(ada, h.contacts.person(ada.id).first())
            expectEquals(mapOf(ada.id to ada), h.contacts.people(setOf(ada.id, PersonId("nobody"))).first())
            expectEquals(null, h.contacts.person(PersonId("nobody")).first())
            listOf("4155550112", "+1 415 555 0112", "14155550112").forEach {
                expectEquals(ada.id, h.contacts.lookup(PhoneNumber(it))?.id)
            }
            expectEquals(null, h.contacts.lookup(PhoneNumber("4155550113")))
        }
        case("marks favorites and tells collectors") { h ->
            val ada = h.person("Ada", "4155550112")
            expectUpdate(h.contacts.favorites(), { it.names() == listOf("Ada") }) {
                h.contacts.setFavorite(ada.id, true)
            }
            h.contacts.setFavorite(ada.id, false)
            expectEquals(emptyList<Contact>(), h.contacts.favorites().first())
            h.contacts.setFavorite(PersonId("nobody"), true)
            expectEquals(1, h.contacts.contacts().first().size)
        }
    }
}

/** What every [PersonPrefsRepository] must do. */
class PersonPrefsContract(harness: suspend TestScope.() -> PersonPrefsRepository) :
    Contract<PersonPrefsRepository>(harness) {
    private val ada = PersonId("ada")
    private val ben = PersonId("ben")

    init {
        case("starts with defaults and keeps only what differs") { prefs ->
            expectEquals(PersonPrefs(ada), prefs.prefs(ada).first())
            val chosen = PersonPrefs(ada, sim = SimId("2"), sound = PersonSound(mode = RingMode.Vibrate))
            expectUpdate(prefs.prefs(ada), { it == chosen }) { prefs.update(ada) { chosen } }
            expectEquals(mapOf(ada to chosen), prefs.changed().first())
            prefs.update(ada) { PersonPrefs(ada) }
            expectEquals(emptySet<PersonId>(), prefs.changed().first().keys)
        }
        case("builds each change on the last") { prefs ->
            prefs.update(ada) { it.copy(note = "Prefers afternoons") }
            prefs.update(ada) { it.copy(sim = SimId("2")) }
            expectEquals(PersonPrefs(ada, note = "Prefers afternoons", sim = SimId("2")), prefs.prefs(ada).first())
        }
        case("saves nothing from a change that fails or moves to another person") { prefs ->
            expectThrows<IllegalStateException> { prefs.update(ada) { error("no") } }
            expectThrows<IllegalArgumentException> { prefs.update(ada) { PersonPrefs(ben, note = "x") } }
            expectEquals(emptySet<PersonId>(), prefs.changed().first().keys)
        }
        case("searches notes") { prefs ->
            prefs.update(ada) { it.copy(note = "Prefers Afternoons") }
            prefs.update(ben) { it.copy(note = "afternoon shift") }
            expectEquals(setOf(ada, ben), prefs.searchNotes(" afternoon ", 5).map { it.person }.toSet())
            expectEquals(1, prefs.searchNotes("afternoon", 1).size)
            expectEquals(emptyList<PersonPrefs>(), prefs.searchNotes(" ", 5))
        }
    }
}

/** What every [PortraitRepository] must do. */
class PortraitContract(harness: suspend TestScope.() -> PortraitRepository) : Contract<PortraitRepository>(harness) {
    private val ada = PersonId("ada")

    init {
        case("shows the default until one is saved, and again after a reset") { portraits ->
            expectEquals(defaultPortrait(ada), portraits.portrait(ada).first())
            expectEquals(emptySet<PersonId>(), portraits.saved().first().keys)
            val chosen = defaultPortrait(ada).copy(type = PortraitType.Preset, nameAtBottom = true)
            expectUpdate(portraits.portrait(ada), { it == chosen }) { portraits.save(chosen) }
            expectEquals(mapOf(ada to chosen), portraits.saved().first())
            portraits.reset(ada)
            expectEquals(defaultPortrait(ada), portraits.portrait(ada).first())
            expectEquals(emptySet<PersonId>(), portraits.saved().first().keys)
        }
    }
}
