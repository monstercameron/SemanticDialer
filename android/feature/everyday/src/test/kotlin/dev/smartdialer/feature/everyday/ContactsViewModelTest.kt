package dev.smartdialer.feature.everyday

import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.model.Contact
import dev.smartdialer.testing.capability.FakeFeatureRegistry
import dev.smartdialer.testing.data.FakeRepositories
import kotlinx.coroutines.flow.flow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.util.Locale

class ContactsViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    @Test
    fun listsTheContactsAndFollowsChanges() = main.run {
        val fakes = filledRepositories()
        val state = watch(ContactsViewModel(fakes.origin, fakes.contacts, allAvailable()).state)
        assertEquals(2, (state().contacts as Load.Ready).value.size)

        fakes.contacts.remove(BEN.id)

        assertEquals(listOf(ADA), (state().contacts as Load.Ready).value)
    }

    @Test
    fun aFeatureThatIsNotEnabledIsSaidOnTheUsersOwnData() = main.run {
        val fakes = FakeRepositories()
        val state = watch(ContactsViewModel(fakes.origin, fakes.contacts, FakeFeatureRegistry()).state)

        assertEquals(CapabilityState.NotEnabled, state().access)
        assertEquals(CapabilityState.NotEnabled, FakeFeatureRegistry().state(FeatureId.Recents).value)
    }

    @Test
    fun anUnreadableListFailsAndCanBeReadAgain() = main.run {
        val fakes = filledRepositories()
        var broken = true
        val contacts = object : ContactRepository by fakes.contacts {
            override fun contacts(query: String, limit: Int) = flow<List<Contact>> {
                if (broken) error("unreadable")
                fakes.contacts.contacts(query, limit).collect { emit(it) }
            }
        }
        val model = ContactsViewModel(fakes.origin, contacts, allAvailable())
        val state = watch(model.state)
        assertEquals(Load.Failed, state().contacts)

        broken = false
        model.retry()

        assertEquals(2, (state().contacts as Load.Ready).value.size)
    }

    @Test
    fun aNewContactIsMadeInTheContactsApp() = main.run {
        val fakes = FakeRepositories(DataOrigin.Real)
        val model = ContactsViewModel(fakes.origin, fakes.contacts, allAvailable())
        val sent = events(model)

        model.newContact()

        assertEquals(listOf(PageEvent.External(ExternalRequest.NewContact())), sent())
    }

    @Test
    fun theSamplePageOpensNothing() = main.run {
        val fakes = FakeRepositories(DataOrigin.Sample)
        val model = ContactsViewModel(fakes.origin, fakes.contacts, allAvailable())
        val sent = events(model)

        model.newContact()

        assertEquals(listOf(PageEvent.Say(R.string.everyday_not_enabled)), sent())
    }

    @Test
    fun sectionsFollowTheLanguagesOrderAndNeverRepeat() {
        val people = listOf("zed", "Émile", "Eva", "ben", "4U Pizza", "Ada")
            .map { contact(it, it, "5550100") }

        val sections = letterSections(people, Locale.US)

        assertEquals(listOf("#", "A", "B", "E", "Z"), sections.map { it.letter })
        assertEquals(listOf("Émile", "Eva"), sections[3].contacts.map { it.name })
    }

    @Test
    fun otherScriptsKeepTheirOwnFirstLetter() {
        assertEquals("Й", indexLetter("йод", Locale.US))
        assertEquals("İ", indexLetter("inci", Locale.forLanguageTag("tr")))
    }
}
