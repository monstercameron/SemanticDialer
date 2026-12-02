package dev.smartdialer.androiddata

import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.Photo
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.RawContacts
import dev.smartdialer.androiddata.contacts.AndroidContactRepository
import dev.smartdialer.androiddata.provider.ContactChange
import dev.smartdialer.androiddata.provider.PORTRAIT_PHOTO_TAG
import dev.smartdialer.androiddata.provider.PORTRAIT_PHOTO_VERSION
import dev.smartdialer.androiddata.provider.ProviderQuery
import dev.smartdialer.androiddata.provider.Table
import dev.smartdialer.domain.data.ContactChangeResult
import dev.smartdialer.domain.data.ContactDraft
import dev.smartdialer.domain.data.ContactPictureIntent
import dev.smartdialer.domain.data.ContactPictureWrite
import dev.smartdialer.domain.data.ContactProblem
import dev.smartdialer.domain.data.EditableEmail
import dev.smartdialer.domain.data.EditableNumber
import dev.smartdialer.domain.data.VcardExport
import dev.smartdialer.model.Contact
import dev.smartdialer.model.NumberKind
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonNumber
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.testing.platform.testAppDispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactManagerTest {
    private val phone = FakeProvider()
    private val pictureOwners = mutableMapOf<Long, String>()

    private fun TestScope.manager() = AndroidContactRepository(
        phone,
        testAppDispatchers(testScheduler),
        pictureOwner = { raw, create ->
            if (create) pictureOwners.getOrPut(raw) { "portrait-$raw" } else pictureOwners[raw]
        },
    ).manager

    private fun add(id: String, name: String, number: String): Long = phone.addContact(
        Contact(PersonId(id), name, listOf(PersonNumber(PhoneNumber(number)))),
    )

    @Test
    fun theProviderRejectsProjectingReadOnlyFlags() {
        val flags = listOf(
            Table.RawContacts to RawContacts.RAW_CONTACT_IS_READ_ONLY,
            Table.Data to Data.IS_READ_ONLY,
        )
        for ((table, flag) in flags) {
            val query = ProviderQuery(table, listOf(flag), limit = 1)
            val error = assertThrows(IllegalArgumentException::class.java) { phone.read(query) { it.number(flag) } }
            assertEquals("Invalid column $flag", error.message)
        }
    }

    @Test
    fun theProviderRejectsSelectingAColumnFromTheWrongTable() {
        val query = ProviderQuery(
            Table.RawContacts,
            listOf(RawContacts._ID),
            limit = 1,
            selection = "${Data.IS_READ_ONLY} = ?",
            args = listOf("0"),
        )
        val error = assertThrows(IllegalArgumentException::class.java) { phone.read(query) { null } }
        assertEquals("Invalid column ${Data.IS_READ_ONLY}", error.message)
    }

    @Test
    fun aNewContactIsMadeOnThePhoneWithItsNameAndNumbers() = runTest {
        val result = manager().save(
            ContactDraft(
                name = " Ada Okafor ",
                numbers = listOf(EditableNumber("415 555 0112", NumberKind.Work), EditableNumber("  ")),
            ),
        )

        assertTrue(result is ContactChangeResult.Done && result.person != null)
        assertEquals(ContactChange.NewRawContact, phone.applied.first())
        val added = phone.applied.filterIsInstance<ContactChange.AddData>()
        assertEquals(listOf(StructuredName.CONTENT_ITEM_TYPE, Phone.CONTENT_ITEM_TYPE), added.map { it.mimeType })
        assertEquals("Ada Okafor", added[0].values[StructuredName.DISPLAY_NAME])
        assertEquals("415 555 0112", added[1].values[Phone.NUMBER])
        assertEquals(Phone.TYPE_WORK, added[1].values[Phone.TYPE])
    }

    @Test
    fun aContactWithNeitherNameNorNumberIsNotMade() = runTest {
        val result = manager().save(ContactDraft(name = " ", numbers = listOf(EditableNumber(""))))
        assertEquals(ContactChangeResult.Refused(ContactProblem.Empty), result)
        assertTrue(phone.applied.isEmpty())
    }

    @Test
    fun editingChangesOnlyWhatWasChangedAndNeverAReadOnlyEntry() = runTest {
        val row = add("ada", "Ada", "4155550112")
        val mine = phone.addRaw(row)
        val theirs = phone.addRaw(row, readOnly = true)
        val name = phone.addField(mine, StructuredName.CONTENT_ITEM_TYPE, "Ada")
        val first = phone.addField(mine, Phone.CONTENT_ITEM_TYPE, "415 555 0112", Phone.TYPE_MOBILE)
        val copy = phone.addField(mine, Phone.CONTENT_ITEM_TYPE, "4155550112", Phone.TYPE_MOBILE)
        val other = phone.addField(mine, Phone.CONTENT_ITEM_TYPE, "5105550134", Phone.TYPE_HOME)
        phone.addField(mine, Phone.CONTENT_ITEM_TYPE, "9255550155", readOnly = true)
        phone.addField(theirs, Phone.CONTENT_ITEM_TYPE, "7075550190")
        val manager = manager()

        val draft = manager.draft(PersonId("ada"))!!
        // The same number saved twice is one entry, and the read-only one is not offered.
        assertEquals(listOf(listOf(first, copy), listOf(other)), draft.numbers.map { it.rows })
        assertEquals(ContactChangeResult.Done(PersonId("ada")), manager.save(draft))
        assertTrue(phone.applied.isEmpty())

        manager.save(
            draft.copy(
                name = "Ada O",
                numbers = listOf(draft.numbers[0].copy(number = "4155550999"), EditableNumber("6285550107")),
            ),
        )

        val changed = phone.applied.filterIsInstance<ContactChange.ChangeData>()
        assertEquals(listOf(name, first, copy), changed.map { it.rowId })
        assertEquals(mapOf(Phone.NUMBER to "4155550999"), changed[1].values)
        assertEquals(
            listOf(ContactChange.RemoveData(other)),
            phone.applied.filterIsInstance<ContactChange.RemoveData>(),
        )
        assertEquals(mine, phone.applied.filterIsInstance<ContactChange.AddData>().single().rawContact)
    }

    @Test
    fun emailRowsAreDisplayedAndOnlyWritableAddressesAreEdited() = runTest {
        val ada = PersonId("ada")
        val row = add(ada.value, "Ada", "4155550112")
        val ben = PersonId("ben")
        val benRaw = phone.addRaw(add(ben.value, "Ben", "4155550100"))
        phone.addField(benRaw, StructuredName.CONTENT_ITEM_TYPE, "Ben")
        val raw = phone.addRaw(row)
        val first = phone.addEmail(raw, "ada@example.com")
        phone.addEmail(raw, "ada@example.com")
        val removed = phone.addEmail(raw, "old@example.com")
        val fixed = phone.addEmail(raw, "work@example.com", readOnly = true)
        val directory = AndroidContactRepository(phone, testAppDispatchers(testScheduler))
        val manager = directory.manager

        assertEquals(
            listOf("ada@example.com", "old@example.com", "work@example.com"),
            (directory.person(ada).first() as Contact).emails,
        )
        assertEquals(emptyList<String>(), (directory.person(ben).first() as Contact).emails)

        val draft = checkNotNull(manager.draft(ada))
        assertEquals(listOf("ada@example.com", "old@example.com"), draft.emails.map { it.address })
        phone.addEmail(raw, "concurrent@example.com")
        val changed = draft.emails.first().copy(address = " new@example.com ")
        assertEquals(
            ContactChangeResult.Done(ada),
            manager.save(draft.copy(emails = listOf(changed, EditableEmail("other@example.com", listOf(fixed))))),
        )
        assertEquals(
            listOf("new@example.com", "work@example.com", "concurrent@example.com", "other@example.com"),
            (directory.person(ada).first() as Contact).emails,
        )
        val updates = phone.applied.filterIsInstance<ContactChange.ChangeData>()
        assertEquals(changed.rows, updates.map { it.rowId })
        assertEquals(mapOf(Email.ADDRESS to "new@example.com"), updates.first { it.rowId == first }.values)
        assertEquals(
            listOf(ContactChange.RemoveData(removed)),
            phone.applied.filterIsInstance<ContactChange.RemoveData>(),
        )
    }

    @Test
    fun aContactCanBeCreatedWithJustAnEmailAddress() = runTest {
        val email = EditableEmail(" person@example.com ")
        val directory = AndroidContactRepository(phone, testAppDispatchers(testScheduler))
        val result = directory.manager.save(ContactDraft(emails = listOf(email))) as ContactChangeResult.Done

        val saved = directory.person(checkNotNull(result.person)).first() as Contact
        assertEquals(listOf("person@example.com"), saved.emails)
        assertEquals("person@example.com", saved.name)
        assertEquals(Email.CONTENT_ITEM_TYPE, phone.applied.filterIsInstance<ContactChange.AddData>().single().mimeType)
    }

    @Test
    fun anEntryTheContactDoesNotHaveIsNeverTouched() = runTest {
        val row = add("ada", "Ada", "4155550112")
        phone.addRaw(row)
        val manager = manager()

        manager.save(
            ContactDraft(PersonId("ada"), "Ada", listOf(EditableNumber("1", rows = listOf(9_999)))),
        )

        // It is added as new; row 9999 belongs to someone else.
        assertTrue(phone.applied.single() is ContactChange.AddData)
    }

    @Test
    fun aReadOnlyContactAndAMissingOneAreRefused() = runTest {
        val row = add("ada", "Ada", "4155550112")
        phone.addRaw(row, readOnly = true)
        val manager = manager()

        assertEquals(
            ContactChangeResult.Refused(ContactProblem.ReadOnly),
            manager.save(ContactDraft(PersonId("ada"), "Other")),
        )
        assertEquals(
            ContactChangeResult.Refused(ContactProblem.NotFound),
            manager.save(ContactDraft(PersonId("nobody"), "Other")),
        )
        assertTrue(phone.applied.isEmpty())
    }

    @Test
    fun mergingJoinsEveryRawContactAndGivesTheContactTheyBecame() = runTest {
        val ada = add("ada", "Ada", "4155550112")
        val twin = add("ada2", "Ada O", "4155550112")
        val raws = listOf(phone.addRaw(ada), phone.addRaw(twin), phone.addRaw(twin))

        val result = manager().merge(listOf(PersonId("ada"), PersonId("ada2")))

        assertEquals(ContactChangeResult.Done(PersonId("ada")), result)
        assertEquals(
            listOf(
                ContactChange.Join(raws[0], raws[1]),
                ContactChange.Join(raws[0], raws[2]),
                ContactChange.Join(raws[1], raws[2]),
            ),
            phone.applied,
        )
        assertEquals(1, phone.contacts.size)
    }

    @Test
    fun aMergeAndroidDoesNotMakeIsSaidSo() = runTest {
        phone.addRaw(add("ada", "Ada", "1"))
        phone.addRaw(add("ben", "Ben", "2"))
        phone.keepsApart = true

        val result = manager().merge(listOf(PersonId("ada"), PersonId("ben")))

        assertEquals(ContactChangeResult.Refused(ContactProblem.NotMerged), result)
    }

    @Test
    fun exportingWritesEveryContactAndCountsThoseThatCouldNotBeRead() = runTest {
        add("ada", "Ada", "1")
        add("ben", "Ben", "2")
        phone.unreadableCards += "ben"
        val manager = manager()

        assertEquals(VcardExport.Written(1, 1), manager.exportVcard("content://picked"))
        assertEquals(listOf("ada"), phone.documents["content://picked"])

        phone.unwritable = "content://full"
        assertEquals(VcardExport.Failed(ContactProblem.Failed), manager.exportVcard("content://full"))
    }

    @Test
    fun aPortraitPhotoCanBeUpdatedAndRemovedWithoutLosingTheOriginal() = runTest {
        val row = add("ada", "Ada", "4155550112")
        val theirs = phone.addRaw(row, readOnly = true)
        val mine = phone.addRaw(row)
        phone.addField(theirs, Photo.CONTENT_ITEM_TYPE, null)
        phone.addField(mine, StructuredName.CONTENT_ITEM_TYPE, "Ada")
        val originalId = phone.addField(mine, Photo.CONTENT_ITEM_TYPE, null)
        val original = phone.fields.single { it[Data._ID] == originalId }
        original[Photo.PHOTO] = byteArrayOf(99)
        val manager = manager()
        val picture = byteArrayOf(1, 2, 3)

        assertEquals(ContactChangeResult.Done(PersonId("ada")), manager.setPicture(PersonId("ada"), picture))

        val added = phone.applied.filterIsInstance<ContactChange.AddPortraitPhoto>().single()
        assertEquals(mine, added.key.rawContact)
        assertSame(picture, added.picture)
        assertEquals(1, phone.fields.single { it[PORTRAIT_PHOTO_TAG] != null }[Data.IS_SUPER_PRIMARY])

        val next = byteArrayOf(4)
        val id = PersonId("ada")
        assertEquals(ContactChangeResult.Done(id), manager.setPicture(id, next, onlyIfOwned = true))
        assertEquals(1, phone.applied.filterIsInstance<ContactChange.RemovePortraitPhoto>().size)
        assertSame(next, phone.fields.single { it[PORTRAIT_PHOTO_TAG] != null }[Photo.PHOTO])

        // A recreated manager can still find the persisted ownership tag.
        assertEquals(ContactChangeResult.Done(id), manager().setPicture(id, null))
        assertTrue(phone.fields.none { it[PORTRAIT_PHOTO_TAG] != null })
        assertTrue(original in phone.fields)
        assertTrue(phone.fields.any { it[Data.RAW_CONTACT_ID] == theirs })
    }

    @Test
    fun aDisplayPhotoFileIdDoesNotPreventSettingOrRemovingThePortrait() = runTest {
        val raw = phone.addRaw(add("ada", "Ada", "1"))
        val originalId = phone.addField(raw, Photo.CONTENT_ITEM_TYPE, null)
        val original = byteArrayOf(1)
        phone.fields.single().apply {
            put(Photo.PHOTO, original)
            put(Photo.PHOTO_FILE_ID, 100L)
        }
        phone.portraitPhotoFileId = 101L
        val id = PersonId("ada")
        val manager = manager()

        assertEquals(ContactChangeResult.Done(id), manager.setPicture(id, byteArrayOf(2)))
        val portrait = phone.fields.single { it[Data._ID] != originalId }
        assertEquals(101L, portrait[Photo.PHOTO_FILE_ID])
        assertEquals(pictureOwners.getValue(raw), portrait[PORTRAIT_PHOTO_TAG])

        assertEquals(ContactChangeResult.Done(id), manager.setPicture(id, null))
        val remaining = phone.fields.single()
        assertEquals(originalId, remaining[Data._ID])
        assertEquals(100L, remaining[Photo.PHOTO_FILE_ID])
        assertSame(original, remaining[Photo.PHOTO])
    }

    @Test
    fun anExternalEditToTheSameRowTakesPrecedenceEvenIfItRacesRemoval() = runTest {
        phone.addRaw(add("ada", "Ada", "1"))
        val manager = manager()
        val id = PersonId("ada")
        assertEquals(ContactChangeResult.Done(id), manager.setPicture(id, byteArrayOf(1)))
        val field = phone.fields.single()
        val theirs = byteArrayOf(42)
        phone.beforeContactBatch = {
            field[Photo.PHOTO] = theirs
            field[Data.DATA_VERSION] = PORTRAIT_PHOTO_VERSION + 1
        }

        assertEquals(ContactChangeResult.Refused(ContactProblem.Failed), manager.setPicture(id, null))
        phone.beforeContactBatch = {}
        assertEquals(ContactChangeResult.Refused(ContactProblem.Failed), manager.setPicture(id, theirs, true))
        assertEquals(ContactChangeResult.Done(id), manager.setPicture(id, null))
        assertSame(theirs, phone.fields.single()[Photo.PHOTO])
    }

    @Test
    fun replayDoesNotOverwriteAnExternalEditToTheCommittedPhoto() = runTest {
        phone.addRaw(add("ada", "Ada", "1"))
        val id = PersonId("ada")
        val edit = ContactPictureIntent("enable", id, null, byteArrayOf(1), false)
        assertEquals(ContactPictureWrite.Applied, manager().writePortraitPicture(edit))
        val theirs = byteArrayOf(42)
        phone.fields.single().apply {
            put(Photo.PHOTO, theirs)
            put(Data.DATA_VERSION, PORTRAIT_PHOTO_VERSION + 1)
        }

        assertEquals(ContactPictureWrite.OwnershipChanged, manager().writePortraitPicture(edit))
        assertSame(theirs, phone.fields.single()[Photo.PHOTO])
    }

    @Test
    fun aPhotoFromAnotherInstallationIsNeverRemoved() = runTest {
        phone.addRaw(add("ada", "Ada", "1"))
        val id = PersonId("ada")
        assertEquals(ContactChangeResult.Done(id), manager().setPicture(id, byteArrayOf(1)))
        pictureOwners.clear()

        assertEquals(ContactChangeResult.Done(id), manager().setPicture(id, null))
        assertEquals(1, phone.fields.size)
    }

    @Test
    fun anotherPhotoRowThatCopiesTheTagIsNeverRemoved() = runTest {
        val raw = phone.addRaw(add("ada", "Ada", "1"))
        val id = PersonId("ada")
        val manager = manager()
        assertEquals(ContactChangeResult.Done(id), manager.setPicture(id, byteArrayOf(1)))
        val owned = phone.fields.single().toMap()
        val copied = phone.addField(raw, Photo.CONTENT_ITEM_TYPE, null)
        val other = phone.fields.single { it[Data._ID] == copied }
        other.putAll(owned - Data._ID)

        assertEquals(ContactChangeResult.Done(id), manager.setPicture(id, null))
        assertEquals(copied, phone.fields.single()[Data._ID])
    }

    @Test
    fun aPictureThatCannotBeWrittenIsRefused() = runTest {
        phone.addRaw(add("ada", "Ada", "1"), readOnly = true)
        val ben = add("ben", "Ben", "2")
        phone.addRaw(ben)
        val manager = manager()
        val picture = byteArrayOf(1)
        fun refused(problem: ContactProblem) = ContactChangeResult.Refused(problem)

        assertEquals(refused(ContactProblem.ReadOnly), manager.setPicture(PersonId("ada"), picture))
        assertEquals(refused(ContactProblem.NotFound), manager.setPicture(PersonId("nobody"), picture))
        assertEquals(refused(ContactProblem.Empty), manager.setPicture(PersonId("ben"), ByteArray(0)))
        phone.failing = true
        assertEquals(refused(ContactProblem.Failed), manager.setPicture(PersonId("ben"), picture))
        phone.failing = false
        phone.denied += "android.permission.WRITE_CONTACTS"
        assertEquals(refused(ContactProblem.NoPermission), manager.setPicture(PersonId("ben"), picture))
        assertTrue(phone.applied.isEmpty())
    }

    @Test
    fun withoutPermissionNothingIsReadOrWritten() = runTest {
        phone.addRaw(add("ada", "Ada", "1"))
        phone.denied += listOf("android.permission.READ_CONTACTS", "android.permission.WRITE_CONTACTS")
        val manager = manager()
        val refused = ContactChangeResult.Refused(ContactProblem.NoPermission)

        assertNull(manager.draft(PersonId("ada")))
        assertEquals(refused, manager.save(ContactDraft(name = "New")))
        assertEquals(refused, manager.merge(listOf(PersonId("ada"), PersonId("ben"))))
        assertEquals(VcardExport.Failed(ContactProblem.NoPermission), manager.exportVcard("content://picked"))
        assertTrue(phone.applied.isEmpty())
        assertTrue(phone.documents.isEmpty())
        assertEquals("Ada", phone.contacts.single()[Contacts.DISPLAY_NAME_PRIMARY])
        assertTrue(phone.fields.none { it[Data.MIMETYPE] != null })
    }
}
