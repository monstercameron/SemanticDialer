package dev.smartdialer.feature.calls

import dev.smartdialer.feature.calls.preview.PreviewPeople
import dev.smartdialer.model.Contact
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonNumber
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.PortraitMedia
import dev.smartdialer.model.PortraitType
import dev.smartdialer.testing.data.FakeRepositories
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What a preview of someone's portrait knows of them. */
class PreviewPeopleTest {
    private val ada = PersonId("ada")
    private val number = PhoneNumber("+15550100")
    private val data = FakeRepositories()
    private val people = PreviewPeople(data.repositories)

    @Test
    fun aPreviewShowsTheSavedPortraitAndTheirNumber() = runTest {
        data.contacts.put(Contact(ada, "Ada", listOf(PersonNumber(number))))
        val portrait = Portrait(ada, PortraitType.Photo, media = PortraitMedia(FileRef("portrait/a")))
        data.portraits.save(portrait)

        val about = people.callFrom(ada).first()

        assertEquals(portrait, about?.portrait)
        assertEquals("Ada", about?.name)
        assertEquals(number, about?.number)
        assertEquals(false, about?.ring?.video)
    }

    @Test
    fun aVideoThatIsToBeHeardIsNamedInPlaceOfTheRingtone() = runTest {
        data.contacts.put(Contact(ada, "Ada"))
        val media = PortraitMedia(FileRef("portrait/v"), useVideoSound = true)
        data.portraits.save(Portrait(ada, PortraitType.Video, media = media))

        val about = people.callFrom(ada).first()

        // Without a number the preview still shows.
        assertNull(about?.number)
        assertEquals(about?.ring?.tone != null, about?.ring?.video)
    }

    @Test
    fun nobodyIsPreviewedForAnUnknownPerson() = runTest {
        assertNull(people.callFrom(PersonId("gone")).first())
    }
}
