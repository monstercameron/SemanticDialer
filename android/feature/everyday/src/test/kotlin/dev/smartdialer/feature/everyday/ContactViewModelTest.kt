package dev.smartdialer.feature.everyday

import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.PersonPrefsRepository
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.model.Contact
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RegionCode
import dev.smartdialer.model.UnsavedPerson
import dev.smartdialer.testing.capability.FakeFeatureRegistry
import dev.smartdialer.testing.data.FakeRepositories
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.Page
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ContactViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val telecom = FakeTelecom()

    private fun model(data: Repositories, id: PersonId? = ADA.id, features: FakeFeatureRegistry = allAvailable()) =
        ContactViewModel(id, data, telecom, features, RegionCode("US-TX"))

    private fun ContactState.shown() = (person as Load.Ready).value

    private val number = ADA.numbers.single().number

    @Test
    fun showsTheContactWithTheirChoicesAndAGuessOfWhereTheyAre() = main.run {
        val state = watch(model(filledRepositories().repositories).state)

        assertEquals(ADA, state().shown())
        assertEquals(RegionCode("US-CA"), state().guess)
        // The phone chooses the SIM until one is chosen here.
        assertNull(state().sim)
    }

    @Test
    fun theSamplePhonesFirstSimIsTheOneUsed() = main.run {
        val state = watch(model(filledRepositories(DataOrigin.Sample).repositories).state)

        assertEquals(FIRST_SIM, state().sim)
    }

    @Test
    fun aNumberWithoutAContactIsStillAPage() = main.run {
        val id = PersonId("+14155550199")
        val state = watch(model(filledRepositories().repositories, id).state)

        val person = state().shown() as UnsavedPerson
        assertEquals(PhoneNumber("+14155550199"), person.primaryNumber?.number)
    }

    @Test
    fun anUnknownIdOrNobodyShowsNoPerson() = main.run {
        val data = filledRepositories().repositories

        assertNull(watch(model(data, PersonId("gone")).state)().shown())
        assertNull(watch(model(data, null).state)().shown())
    }

    @Test
    fun theChosenSimIsKeptAndUsedForTheNextCall() = main.run {
        val fakes = filledRepositories()
        val contact = model(fakes.repositories)
        val state = watch(contact.state)
        state()

        contact.chooseSim(SECOND_SIM)
        assertEquals(SECOND_SIM, state().sim)
        contact.call(number)
        state()

        assertEquals(SECOND_SIM, fakes.personPrefs.prefs(ADA.id).first().sim)
        assertEquals(listOf(FakeTelecom.Dialed(number, SECOND_SIM)), telecom.dialed)
    }

    @Test
    fun aFavoriteIsSetInTheContacts() = main.run {
        val fakes = filledRepositories()
        val contact = model(fakes.repositories)
        val state = watch(contact.state)
        val sent = events(contact)
        state()

        contact.setFavorite(false)

        assertEquals(false, (state().shown() as Contact).favorite)
        assertEquals(emptyList<PageEvent>(), sent())
    }

    @Test
    fun aFavoriteThePhoneDoesNotChangeIsSaid() = main.run {
        val fakes = filledRepositories()
        val refusing = object : ContactRepository by fakes.contacts {
            override suspend fun setFavorite(id: PersonId, favorite: Boolean) = Unit
        }
        val contact = model(fakes.with(contacts = refusing))
        val sent = events(contact)

        contact.setFavorite(false)
        watch(contact.state)()

        assertEquals(listOf(PageEvent.Say(R.string.everyday_contact_favorite_failed)), sent())
    }

    @Test
    fun aNoteIsSavedAndMarkedAsEdited() = main.run {
        val contact = model(filledRepositories().repositories)
        val state = watch(contact.state)
        assertEquals(false, state().noteEdited)

        contact.setNote("  Prefers mornings ")

        assertEquals("Prefers mornings", state().prefs?.note)
        assertTrue(state().noteEdited)
    }

    @Test
    fun aChoiceTheAppCannotKeepYetSaysSo() = main.run {
        val fakes = filledRepositories()
        val unavailable = object : PersonPrefsRepository by fakes.personPrefs {
            override suspend fun update(id: PersonId, change: (PersonPrefs) -> PersonPrefs) =
                throw UnsupportedOperationException("not yet")
        }
        val contact = model(fakes.with(personPrefs = unavailable))
        val sent = events(contact)

        contact.chooseRegion(RegionCode("DE"))

        assertEquals(listOf(PageEvent.Say(R.string.everyday_not_enabled)), sent())
    }

    @Test
    fun messagesAndEditingGoToThePhonesApps() = main.run {
        val contact = model(filledRepositories().repositories)
        val state = watch(contact.state)
        val sent = events(contact)
        state()

        contact.message(number)
        contact.edit()

        assertEquals(
            listOf(
                PageEvent.External(ExternalRequest.SendText(number)),
                PageEvent.External(ExternalRequest.EditContact(ADA.id)),
            ),
            sent(),
        )
    }

    @Test
    fun aSamplePageOpensNoOtherApp() = main.run {
        val contact = model(filledRepositories(DataOrigin.Sample).repositories)
        val state = watch(contact.state)
        val sent = events(contact)
        state()

        contact.message(number)
        contact.edit()

        assertEquals(List(2) { PageEvent.Say(R.string.everyday_not_enabled) }, sent())
    }

    @Test
    fun aBlockedNumberIsAddedAndShown() = main.run {
        val fakes = filledRepositories()
        val contact = model(fakes.repositories)
        val sent = events(contact)

        contact.block(number)
        contact.block(number)

        assertEquals(List(2) { PageEvent.Open(Destination.of(Page.Blocking)) }, sent())
        assertEquals(listOf(number), fakes.rules.rules().first().blockedNumbers)
    }

    @Test
    fun nothingClaimsToBlockWhileBlockingIsNotEnabled() = main.run {
        val fakes = filledRepositories()
        val features = allAvailable().apply { set(FeatureId.Blocking, CapabilityState.NotEnabled) }
        val contact = model(fakes.repositories, features = features)
        val sent = events(contact)

        contact.block(number)

        assertEquals(listOf(PageEvent.Say(R.string.everyday_not_enabled)), sent())
        assertEquals(emptyList<PhoneNumber>(), fakes.rules.rules().first().blockedNumbers)
    }

    @Test
    fun featuresThatAreOffAreToldToTheRows() = main.run {
        val data = FakeRepositories().repositories
        val state = watch(model(data, features = FakeFeatureRegistry()).state)

        assertEquals(CapabilityState.NotEnabled, state().features[FeatureId.Portraits])
        assertEquals(CapabilityState.NotEnabled, state().access)
    }
}
