package dev.smartdialer.feature.everyday

import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.data.ContactChangeResult
import dev.smartdialer.domain.data.ContactDraft
import dev.smartdialer.domain.data.ContactManager
import dev.smartdialer.domain.data.ContactProblem
import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.EditableNumber
import dev.smartdialer.domain.data.PersonPrefsRepository
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.data.VcardExport
import dev.smartdialer.domain.telecom.VideoBlocker
import dev.smartdialer.model.Contact
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.PersonScreening
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RegionCode
import dev.smartdialer.model.UnknownCallerAction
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
    fun aVideoCallAsksForTheCameraAndUsesTheContactsSim() = main.run {
        val fakes = filledRepositories()
        fakes.personPrefs.update(ADA.id) { PersonPrefs(it.person, sim = SECOND_SIM) }
        val contact = model(fakes.repositories)
        val state = watch(contact.state)
        state()

        contact.video(number)
        state()
        assertEquals(number, contact.videoWanted.value)
        assertTrue(telecom.videoDialed.isEmpty())
        contact.startVideo(cameraAllowed = true)
        state()

        assertEquals(listOf(FakeTelecom.Dialed(number, SECOND_SIM)), telecom.videoDialed)
        assertTrue(telecom.dialed.isEmpty())
    }

    @Test
    fun aVideoCallThatCannotBeMadeSaysWhyAndDialsNothing() = main.run {
        telecom.videoRefusal = VideoBlocker.NoVideoAccount
        val contact = model(filledRepositories().repositories)
        val state = watch(contact.state)
        val sent = events(contact)
        state()

        contact.video(number)
        state()
        telecom.videoRefusal = null
        contact.video(number)
        state()
        contact.startVideo(cameraAllowed = false)

        assertEquals(
            listOf(
                PageEvent.Say(R.string.everyday_video_no_account),
                PageEvent.Say(R.string.everyday_video_no_camera),
            ),
            sent(),
        )
        assertTrue(telecom.videoDialed.isEmpty())
        assertTrue(telecom.dialed.isEmpty())
    }

    @Test
    fun anEmailActionHandsOffAndTheSampleStaysInTheApp() = main.run {
        val email = "ada@example.com"
        val real = model(filledRepositories().repositories)
        val sample = model(filledRepositories(DataOrigin.Sample).repositories)
        val realEvents = events(real)
        val sampleEvents = events(sample)

        real.email(email)
        sample.email(email)

        assertEquals(listOf(PageEvent.External(ExternalRequest.SendEmail(email))), realEvents())
        assertEquals(listOf(PageEvent.Say(R.string.everyday_not_enabled)), sampleEvents())
    }

    @Test
    fun aSamplePageMakesNoVideoCall() = main.run {
        val contact = model(filledRepositories(DataOrigin.Sample).repositories)
        val sent = events(contact)

        contact.video(number)

        assertEquals(listOf(PageEvent.Say(R.string.everyday_video_sample)), sent())
        assertNull(contact.videoWanted.value)
        assertTrue(telecom.videoDialed.isEmpty())
    }

    @Test
    fun theScreeningChoiceIsSavedForThisPerson() = main.run {
        val fakes = filledRepositories()
        val contact = model(fakes.repositories)
        val state = watch(contact.state)

        contact.chooseScreening(PersonScreening.Never)

        assertEquals(PersonScreening.Never, state().prefs?.screening)
        assertEquals(PersonScreening.Never, fakes.personPrefs.prefs(ADA.id).first().screening)
        contact.chooseScreening(null)
        assertNull(state().prefs?.screening)
    }

    @Test
    fun aContactIsNeverOfferedAutomaticScreening() {
        assertEquals(listOf(null, PersonScreening.Never), screeningChoices(contact = true))
        assertTrue(PersonScreening.Automatic in screeningChoices(contact = false))
        // One saved while they were not a contact no longer applies.
        assertNull(screeningChoice(PersonScreening.Automatic, contact = true))
        assertEquals(
            R.string.everyday_contact_screening_never,
            screeningWords(PersonScreening.Automatic, contact = true, UnknownCallerAction.Screen),
        )
    }

    /** Contacts that can be changed, answering as [result] says. */
    private class Book(var result: ContactChangeResult) : ContactManager {
        val saved = mutableListOf<ContactDraft>()
        val merged = mutableListOf<List<PersonId>>()

        override suspend fun draft(id: PersonId) =
            ContactDraft(id, ADA.name, listOf(EditableNumber("4155550112", rows = listOf(1))))

        override suspend fun save(draft: ContactDraft): ContactChangeResult {
            saved += draft
            return result
        }

        override suspend fun merge(people: List<PersonId>): ContactChangeResult {
            merged += people
            return result
        }

        override suspend fun exportVcard(destination: String) = VcardExport.Written(2, 0)
    }

    private fun FakeRepositories.writable(book: Book) = with(
        contacts = object : ContactRepository by contacts {
            override val manager: ContactManager = book
        },
    )

    @Test
    fun editingHappensHereAndARefusedSaveKeepsWhatWasWritten() = main.run {
        val book = Book(ContactChangeResult.Refused(ContactProblem.ReadOnly))
        val contact = model(filledRepositories().writable(book))
        val state = watch(contact.state)
        val sent = events(contact)
        state()

        contact.edit()
        state()
        contact.changes.change(contact.changes.draft.value!!.copy(name = "Ada O"))
        contact.saveContact()
        state()

        assertEquals("Ada O", contact.changes.draft.value?.name)
        assertEquals(listOf(PageEvent.Say(R.string.everyday_book_read_only)), sent())
        book.result = ContactChangeResult.Done(PersonId("renamed"))
        contact.saveContact()
        state()

        assertNull(contact.changes.draft.value)
        assertEquals(PageEvent.Replace(Destination.Contact(PersonId("renamed"))), sent().last())
    }

    @Test
    fun aChangeThatGivesAContactANewIdKeepsTheAppsChoicesWithIt() = main.run {
        val fakes = filledRepositories()
        fakes.personPrefs.update(ADA.id) { PersonPrefs(it.person, note = "One", region = RegionCode("US-CA")) }
        val renamed = PersonId("renamed")
        val contact = model(fakes.writable(Book(ContactChangeResult.Done(renamed))))
        watch(contact.state)()

        contact.edit()
        watch(contact.state)()
        contact.changes.change(contact.changes.draft.value!!.copy(name = "Ada O"))
        contact.saveContact()
        watch(contact.state)()

        assertEquals(
            PersonPrefs(renamed, note = "One", region = RegionCode("US-CA")),
            fakes.personPrefs.prefs(renamed).first(),
        )
        assertEquals(PersonPrefs(ADA.id), fakes.personPrefs.prefs(ADA.id).first())
    }

    @Test
    fun mergingMovesTheAppsChoicesToTheMergedContact() = main.run {
        val fakes = filledRepositories()
        fakes.personPrefs.update(ADA.id) { PersonPrefs(it.person, note = "One", screening = PersonScreening.Ring) }
        fakes.personPrefs.update(BEN.id) {
            PersonPrefs(it.person, sim = SECOND_SIM, region = RegionCode("US-CA"), screening = PersonScreening.Never)
        }
        val merged = PersonId("both")
        val book = Book(ContactChangeResult.Done(merged))
        val contact = model(fakes.writable(book))
        watch(contact.state)()

        contact.mergeWith(BEN.id)
        watch(contact.state)()

        assertEquals(listOf(listOf(ADA.id, BEN.id)), book.merged)
        assertEquals(
            PersonPrefs(
                merged,
                note = "One",
                sim = SECOND_SIM,
                region = RegionCode("US-CA"),
                screening = PersonScreening.Never,
            ),
            fakes.personPrefs.prefs(merged).first(),
        )
        assertEquals(PersonPrefs(BEN.id), fakes.personPrefs.prefs(BEN.id).first())
    }

    @Test
    fun theContactsPageImportsAndExportsThroughTheContactsOwnStore() = main.run {
        val data = filledRepositories().writable(Book(ContactChangeResult.Done(null)))
        val contacts = ContactsViewModel(DataOrigin.Real, data.contacts, allAvailable())
        val sent = events(contacts)

        contacts.importFrom("content://picked.vcf")
        contacts.exportTo("content://new.vcf")

        assertEquals(
            listOf(
                PageEvent.External(ExternalRequest.ImportContacts("content://picked.vcf")),
                PageEvent.Say(R.string.everyday_book_exported, "2"),
            ),
            sent(),
        )
    }

    @Test
    fun theSampleContactsAreNeverImportedExportedOrChanged() = main.run {
        val data = filledRepositories(DataOrigin.Sample).writable(Book(ContactChangeResult.Done(null)))
        val contacts = ContactsViewModel(DataOrigin.Sample, data.contacts, allAvailable())
        val sent = events(contacts)

        contacts.newContact()
        contacts.importFrom("content://picked.vcf")
        contacts.showDuplicates()

        assertEquals(List(3) { PageEvent.Say(R.string.everyday_not_enabled) }, sent())
        assertNull(contacts.changes.draft.value)
    }

    @Test
    fun featuresThatAreOffAreToldToTheRows() = main.run {
        val data = FakeRepositories().repositories
        val state = watch(model(data, features = FakeFeatureRegistry()).state)

        assertEquals(CapabilityState.NotEnabled, state().features[FeatureId.Portraits])
        assertEquals(CapabilityState.NotEnabled, state().access)
    }
}
