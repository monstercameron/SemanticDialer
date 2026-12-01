package dev.smartdialer.testing.data

import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.data.defaultPortrait
import dev.smartdialer.domain.data.followRenamed
import dev.smartdialer.model.Contact
import dev.smartdialer.model.Person
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.PersonScreening
import dev.smartdialer.model.RegionCode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** What is kept about someone follows their contact when Android gives it a new id. */
class FollowRenamedTest {
    private val former = PersonId("0r1-ADA")
    private val now = PersonId("0r1-ADA.OKAFOR")
    private val other = PersonId("0r2-BEN")
    private val unsaved = PersonId("5550134")

    private val fake = FakeRepositories()
    private val settings = fakeSettingsStores()

    /** Contacts that still find someone by a former id, as Android's lookup keys do. */
    private fun repositories(moved: Map<PersonId, Person>) = Repositories(
        origin = DataOrigin.Real,
        contacts = object : ContactRepository by fake.contacts {
            override fun people(ids: Set<PersonId>): Flow<Map<PersonId, Person>> =
                flowOf(moved.filterKeys { it in ids })
        },
        callLog = fake.callLog,
        notes = fake.notes,
        transcripts = fake.transcripts,
        recordings = fake.recordings,
        messages = fake.messages,
        personPrefs = fake.personPrefs,
        rules = fake.rules,
        places = fake.places,
        portraits = fake.portraits,
        sounds = fake.sounds,
        settings = settings,
    )

    private val renamed = mapOf(
        former to Contact(now, "Ada Okafor"),
        other to Contact(other, "Ben"),
    )

    @Test
    fun choicesPortraitAndRecordingChoiceMoveToTheNewId() = runTest {
        val repositories = repositories(renamed)
        val own = PersonPrefs(former, note = "Afternoons", region = RegionCode("US-CA"))
        repositories.personPrefs.update(former) { own }
        repositories.personPrefs.update(other) { it.copy(note = "Stays") }
        repositories.personPrefs.update(unsaved) { it.copy(note = "A number") }
        repositories.portraits.save(defaultPortrait(former))
        repositories.settings.recording.update { it.copy(selectedPeople = setOf(former, other)) }

        repositories.followRenamed()
        // Asking again changes nothing more.
        repositories.followRenamed()

        val kept = repositories.personPrefs.changed().first()
        assertEquals(setOf(now, other, unsaved), kept.keys)
        assertEquals(own.copy(person = now), kept[now])
        assertEquals(setOf(now), repositories.portraits.saved().first().keys)
        assertEquals(setOf(now, other), repositories.settings.recording.value.value.selectedPeople)
    }

    @Test
    fun theNewIdsOwnChoicesStayWithTheStricterRegionAndScreening() = runTest {
        val repositories = repositories(renamed)
        repositories.personPrefs.update(former) {
            it.copy(note = "Old", region = RegionCode("AU"), screening = PersonScreening.Never)
        }
        repositories.personPrefs.update(now) {
            it.copy(note = "New", region = RegionCode("US-TX"), screening = PersonScreening.Ring)
        }

        repositories.followRenamed()

        val kept = repositories.personPrefs.prefs(now).first()
        assertEquals("New\nOld", kept.note)
        assertEquals(RegionCode("AU"), kept.region)
        assertEquals(PersonScreening.Never, kept.screening)
        assertEquals(PersonPrefs(former), repositories.personPrefs.prefs(former).first())
    }

    @Test
    fun nothingMovesWhileTheContactsCannotSay() = runTest {
        val repositories = repositories(emptyMap())
        repositories.personPrefs.update(former) { it.copy(region = RegionCode("AU")) }
        repositories.settings.recording.update { it.copy(selectedPeople = setOf(former)) }

        repositories.followRenamed()

        assertEquals(setOf(former), repositories.personPrefs.changed().first().keys)
        assertEquals(setOf(former), repositories.settings.recording.value.value.selectedPeople)
    }
}
