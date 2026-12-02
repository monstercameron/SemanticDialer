@file:OptIn(ExperimentalCoroutinesApi::class)

package dev.smartdialer.feature.portraits

import dev.smartdialer.domain.data.ContactChangeResult
import dev.smartdialer.domain.data.ContactDraft
import dev.smartdialer.domain.data.ContactManager
import dev.smartdialer.domain.data.ContactPictureIntent
import dev.smartdialer.domain.data.ContactPictureJournal
import dev.smartdialer.domain.data.ContactPictureSync
import dev.smartdialer.domain.data.ContactProblem
import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.VcardExport
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.PortraitType
import dev.smartdialer.model.PresetArt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.test.TestScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Using a portrait as the contact's picture. */
class ContactPictureTest : EditorHarness() {
    private val still = byteArrayOf(1, 2, 3)

    /** The portraits a still was made of, with the name it was to draw. */
    private val drawn = mutableListOf<Pair<Portrait, String>>()
    private var made: ByteArray? = still

    private class Book : ContactManager {
        val written = mutableListOf<Pair<PersonId, ByteArray?>>()
        val refreshes = mutableListOf<Boolean>()
        var result: ContactChangeResult? = null
        var broken = false
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun setPicture(id: PersonId, picture: ByteArray?, onlyIfOwned: Boolean): ContactChangeResult {
            gate?.await()
            check(!broken)
            written += id to picture
            refreshes += onlyIfOwned
            return result ?: ContactChangeResult.Done(id)
        }

        override suspend fun draft(id: PersonId): ContactDraft? = null

        override suspend fun save(draft: ContactDraft) = error("not used")

        override suspend fun merge(people: List<PersonId>) = error("not used")

        override suspend fun exportVcard(destination: String): VcardExport = error("not used")
    }

    private val book = Book()

    private val journal = object : ContactPictureJournal {
        private var intent: ContactPictureIntent? = null

        override suspend fun pending() = listOfNotNull(intent?.person)

        override suspend fun read(person: PersonId) = intent?.takeIf { it.person == person }

        override suspend fun begin(intent: ContactPictureIntent, expected: Portrait) {
            check(this.intent == null && saved() == expected)
            this.intent = intent
        }

        override suspend fun finish(intent: ContactPictureIntent) {
            val portrait = intent.portrait
            if (portrait == null) portraits.reset(intent.person) else portraits.save(portrait)
            discard(intent)
        }

        override suspend fun discard(intent: ContactPictureIntent) {
            check(this.intent === intent)
            this.intent = null
        }
    }
    private val sync = ContactPictureSync({ journal }, book)

    private fun TestScope.model(changeable: Boolean = true, sample: Boolean = false): PortraitEditorViewModel {
        val contacts = if (changeable) {
            object : ContactRepository by repositories.contacts {
                override val manager: ContactManager = book
            }
        } else {
            repositories.contacts
        }
        val model = PortraitEditorViewModel(
            ada.id,
            contacts,
            portraits,
            files,
            sample = sample,
            contactPictures = sync.takeIf { changeable },
        ) { portrait, name ->
            drawn += portrait to name
            made
        }
        model.state.launchIn(backgroundScope)
        return model
    }

    @Test
    fun nothingIsWrittenUntilItIsAskedFor() = test {
        withPicture()
        val model = model()
        model.change { it.copy(nameAtBottom = true) }
        model.usePreset(PresetArt.Lagoon)
        model.usePicture()

        assertEquals(true, model.state.value.offersContactPicture)
        assertEquals(ContactPictureStatus.Idle, model.state.value.contactPicture)
        assertEquals(emptyList<Any>(), book.written)
        assertEquals(0, drawn.size)
    }

    @Test
    fun theStillOfTheSavedPortraitIsWrittenToTheContact() = test {
        val portrait = withPicture()
        val model = model()

        model.setContactPicture(true)

        assertEquals(listOf(portrait to ada.name), drawn)
        assertEquals(ada.id, book.written.single().first)
        assertSame(still, book.written.single().second)
        assertEquals(ContactPictureStatus.Saved(true), model.state.value.contactPicture)
        assertTrue(saved().useAsContactPicture)

        model.change { it.copy(nameAtBottom = true) }

        assertEquals(ContactPictureStatus.Idle, model.state.value.contactPicture)
        assertEquals(1, book.written.size)
    }

    @Test
    fun changingMediaUpdatesTheStillAndTheChoiceCanBeDisabledAfterRestart() = test {
        withPicture()
        val first = model()
        first.setContactPicture(true)
        first.importPicture("content://picked/new")

        assertEquals(FileRef("portrait/1"), drawn.last().first.media?.file)
        assertEquals(listOf(false, true), book.refreshes)
        assertTrue(saved().useAsContactPicture)

        files.kept.clear()
        val reopened = model()
        assertTrue(reopened.state.value.offersContactPicture)
        assertTrue(reopened.state.value.portrait?.useAsContactPicture == true)
        reopened.setContactPicture(false)

        assertEquals(ada.id to null, book.written.last())
        assertFalse(saved().useAsContactPicture)
        assertEquals(ContactPictureStatus.Saved(false), reopened.state.value.contactPicture)
    }

    @Test
    fun resettingRemovesTheContactPictureAndThePortrait() = test {
        withPicture()
        val model = model()
        model.setContactPicture(true)
        model.reset()

        assertEquals(ada.id to null, book.written.last())
        assertFalse(saved().useAsContactPicture)
        assertFalse(model.state.value.custom)
        assertFalse(old in files.kept)
    }

    @Test
    fun aRefusedRemovalLeavesTheChoiceAndPortraitAvailableForRetry() = test {
        withPicture()
        val model = model()
        model.setContactPicture(true)
        book.result = ContactChangeResult.Refused(ContactProblem.NoPermission)

        model.setContactPicture(false)
        assertTrue(saved().useAsContactPicture)
        assertEquals(ContactPictureStatus.Failed(ContactPictureProblem.NoPermission), model.state.value.contactPicture)
        model.reset()
        assertTrue(saved().useAsContactPicture)
        assertTrue(old in files.kept)
    }

    @Test
    fun sampleChoicesNeverChangeThePhonesContacts() = test {
        withPicture()
        val model = model(sample = true)
        model.setContactPicture(true)
        assertTrue(saved().useAsContactPicture)
        model.setContactPicture(false)
        assertFalse(saved().useAsContactPicture)
        assertTrue(book.written.isEmpty())
    }

    @Test
    fun askingAgainWhileItIsWrittenWritesOnce() = test {
        withPicture()
        book.gate = CompletableDeferred()
        val model = model()

        model.setContactPicture(true)
        model.setContactPicture(true)
        assertEquals(ContactPictureStatus.Saving, model.state.value.contactPicture)
        book.gate?.complete(Unit)

        assertEquals(1, book.written.size)
        assertEquals(ContactPictureStatus.Saved(true), model.state.value.contactPicture)
    }

    @Test
    fun everyFailureIsSaid() = test {
        withPicture()
        val model = model()
        fun shown() = (model.state.value.contactPicture as? ContactPictureStatus.Failed)?.problem

        val refusals = mapOf(
            ContactProblem.NoPermission to ContactPictureProblem.NoPermission,
            ContactProblem.NotFound to ContactPictureProblem.NotFound,
            ContactProblem.ReadOnly to ContactPictureProblem.ReadOnly,
            ContactProblem.Failed to ContactPictureProblem.Failed,
        )
        refusals.forEach { (refused, said) ->
            book.result = ContactChangeResult.Refused(refused)
            model.setContactPicture(true)
            assertEquals(said, shown())
            assertFalse(saved().useAsContactPicture)
        }

        made = null
        model.setContactPicture(true)
        assertEquals(ContactPictureProblem.NoPicture, shown())

        made = still
        book.broken = true
        model.setContactPicture(true)
        assertEquals(ContactPictureProblem.Failed, shown())

        model.contactAccessRefused()
        assertEquals(ContactPictureProblem.NoPermission, shown())
    }

    @Test
    fun itIsOfferedOnlyForAPictureOfAContactThatCanBeChanged() = test {
        val model = model()
        // Typography leaves the initials.
        assertEquals(false, model.state.value.offersContactPicture)
        model.usePreset(PresetArt.Plum)
        assertEquals(true, model.state.value.offersContactPicture)

        assertEquals(false, model(changeable = false).state.value.offersContactPicture)

        // A picture whose file is gone has nothing to give.
        withPicture()
        files.kept.clear()
        assertEquals(false, model().state.value.offersContactPicture)
    }

    @Test
    fun theVideosSoundIsChosenAndSaved() = test {
        withPicture(video.copy(hasSound = true))
        val model = model()

        model.change { it.copy(media = it.media?.copy(useVideoSound = true)) }

        assertEquals(PortraitType.Video, saved().type)
        assertEquals(true, saved().media?.useVideoSound)
    }
}
