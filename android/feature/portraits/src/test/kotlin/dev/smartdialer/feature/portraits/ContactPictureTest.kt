@file:OptIn(ExperimentalCoroutinesApi::class)

package dev.smartdialer.feature.portraits

import dev.smartdialer.domain.data.ContactChangeResult
import dev.smartdialer.domain.data.ContactDraft
import dev.smartdialer.domain.data.ContactManager
import dev.smartdialer.domain.data.ContactProblem
import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.VcardExport
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.PortraitType
import dev.smartdialer.model.PresetArt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.test.TestScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** Using a portrait as the contact's picture. */
class ContactPictureTest : EditorHarness() {
    private val still = byteArrayOf(1, 2, 3)

    /** The portraits a still was made of, with the name it was to draw. */
    private val drawn = mutableListOf<Pair<Portrait, String>>()
    private var made: ByteArray? = still

    private class Book : ContactManager {
        val written = mutableListOf<Pair<PersonId, ByteArray>>()
        var result: ContactChangeResult? = null
        var broken = false
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun setPicture(id: PersonId, picture: ByteArray): ContactChangeResult {
            gate?.await()
            check(!broken)
            written += id to picture
            return result ?: ContactChangeResult.Done(id)
        }

        override suspend fun draft(id: PersonId): ContactDraft? = null

        override suspend fun save(draft: ContactDraft) = error("not used")

        override suspend fun merge(people: List<PersonId>) = error("not used")

        override suspend fun exportVcard(destination: String): VcardExport = error("not used")
    }

    private val book = Book()

    private fun TestScope.model(changeable: Boolean = true): PortraitEditorViewModel {
        val contacts = if (changeable) {
            object : ContactRepository by repositories.contacts {
                override val manager: ContactManager = book
            }
        } else {
            repositories.contacts
        }
        val model = PortraitEditorViewModel(ada.id, contacts, portraits, files) { portrait, name ->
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

        model.setContactPicture()

        assertEquals(listOf(portrait to ada.name), drawn)
        assertEquals(ada.id, book.written.single().first)
        assertSame(still, book.written.single().second)
        assertEquals(ContactPictureStatus.Saved, model.state.value.contactPicture)

        model.change { it.copy(nameAtBottom = true) }

        assertEquals(ContactPictureStatus.Idle, model.state.value.contactPicture)
        assertEquals(1, book.written.size)
    }

    @Test
    fun askingAgainWhileItIsWrittenWritesOnce() = test {
        withPicture()
        book.gate = CompletableDeferred()
        val model = model()

        model.setContactPicture()
        model.setContactPicture()
        assertEquals(ContactPictureStatus.Saving, model.state.value.contactPicture)
        book.gate?.complete(Unit)

        assertEquals(1, book.written.size)
        assertEquals(ContactPictureStatus.Saved, model.state.value.contactPicture)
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
            model.setContactPicture()
            assertEquals(said, shown())
        }

        book.broken = true
        model.setContactPicture()
        assertEquals(ContactPictureProblem.Failed, shown())

        made = null
        model.setContactPicture()
        assertEquals(ContactPictureProblem.NoPicture, shown())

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
