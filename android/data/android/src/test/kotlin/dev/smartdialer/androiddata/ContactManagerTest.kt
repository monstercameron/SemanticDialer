package dev.smartdialer.androiddata

import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.Photo
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.Data
import dev.smartdialer.androiddata.contacts.AndroidContactRepository
import dev.smartdialer.androiddata.provider.ContactChange
import dev.smartdialer.domain.data.ContactChangeResult
import dev.smartdialer.domain.data.ContactDraft
import dev.smartdialer.domain.data.ContactProblem
import dev.smartdialer.domain.data.EditableNumber
import dev.smartdialer.domain.data.VcardExport
import dev.smartdialer.model.Contact
import dev.smartdialer.model.NumberKind
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonNumber
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.testing.platform.testAppDispatchers
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactManagerTest {
    private val phone = FakeProvider()

    private fun TestScope.manager() = AndroidContactRepository(phone, testAppDispatchers(testScheduler)).manager

    private fun add(id: String, name: String, number: String): Long = phone.addContact(
        Contact(PersonId(id), name, listOf(PersonNumber(PhoneNumber(number)))),
    )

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
    fun aPictureIsAddedWhereTheContactMayBeChangedAndReplacesItsOwn() = runTest {
        val row = add("ada", "Ada", "4155550112")
        val theirs = phone.addRaw(row, readOnly = true)
        val mine = phone.addRaw(row)
        phone.addField(theirs, Photo.CONTENT_ITEM_TYPE, null)
        phone.addField(mine, StructuredName.CONTENT_ITEM_TYPE, "Ada")
        val manager = manager()
        val picture = byteArrayOf(1, 2, 3)

        assertEquals(ContactChangeResult.Done(PersonId("ada")), manager.setPicture(PersonId("ada"), picture))

        val added = phone.applied.single() as ContactChange.AddData
        assertEquals(mine, added.rawContact)
        assertEquals(Photo.CONTENT_ITEM_TYPE, added.mimeType)
        assertSame(picture, added.values[Photo.PHOTO])
        assertEquals(1, added.values[Data.IS_SUPER_PRIMARY])

        val next = byteArrayOf(4)
        manager.setPicture(PersonId("ada"), next)

        val changed = phone.applied.last() as ContactChange.ChangeData
        assertSame(next, changed.values[Photo.PHOTO])
        assertEquals(2, phone.applied.size)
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
