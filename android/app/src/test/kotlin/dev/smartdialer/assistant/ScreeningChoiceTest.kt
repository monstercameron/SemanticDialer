package dev.smartdialer.assistant

import dev.smartdialer.domain.data.PersonPrefsRepository
import dev.smartdialer.model.Contact
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonNumber
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.PersonScreening
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.testing.data.FakeRepositories
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Finding the choice saved for whoever is calling. */
class ScreeningChoiceTest {
    private val fakes = FakeRepositories()
    private val ada = Contact(PersonId("ada"), "Ada", listOf(PersonNumber(PhoneNumber("(415) 555-0112"))))

    private suspend fun choice(number: String, prefs: PersonPrefsRepository = fakes.personPrefs) =
        screeningChoice(Party.Known(PhoneNumber(number)), fakes.contacts, prefs)

    private suspend fun save(id: PersonId, choice: PersonScreening) =
        fakes.personPrefs.update(id) { PersonPrefs(it.person, screening = choice) }

    @Test
    fun theChoiceOfAContactAndOfAnUnsavedNumberIsFoundFromTheCallingNumber() = runTest {
        fakes.contacts.put(ada)
        save(ada.id, PersonScreening.Never)
        save(PersonId("2125550100"), PersonScreening.Automatic)

        assertEquals(PersonScreening.Never, choice("+14155550112"))
        assertEquals(PersonScreening.Automatic, choice("+1 212 555 0100"))
        assertNull(choice("5105550134"))
        assertNull(screeningChoice(Party.Hidden, fakes.contacts, fakes.personPrefs))
    }

    @Test
    fun aChoiceThatCannotBeReadKeepsTheAssistantFromActingByItself() = runTest {
        val unreadable = object : PersonPrefsRepository by fakes.personPrefs {
            override fun prefs(id: PersonId): Flow<PersonPrefs> = flow { error("unreadable") }
        }

        assertEquals(PersonScreening.Ring, choice("2125550100", unreadable))
    }
}
