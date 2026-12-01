package dev.smartdialer.androiddata

import android.content.Intent
import android.provider.ContactsContract.CommonDataKinds.Phone
import dev.smartdialer.androiddata.contacts.AndroidContactRepository
import dev.smartdialer.androiddata.contacts.ContactRow
import dev.smartdialer.androiddata.contacts.EditorTarget
import dev.smartdialer.androiddata.contacts.MAX_CONTACTS
import dev.smartdialer.androiddata.contacts.MAX_NUMBERS
import dev.smartdialer.androiddata.contacts.PhoneRow
import dev.smartdialer.androiddata.contacts.addNumberRequest
import dev.smartdialer.androiddata.contacts.assemble
import dev.smartdialer.androiddata.contacts.contactsQuery
import dev.smartdialer.androiddata.contacts.editRequest
import dev.smartdialer.androiddata.contacts.isContactPhoto
import dev.smartdialer.androiddata.contacts.lookupForms
import dev.smartdialer.androiddata.contacts.mayBeLookupKey
import dev.smartdialer.androiddata.contacts.newContactRequest
import dev.smartdialer.androiddata.contacts.numberKind
import dev.smartdialer.androiddata.contacts.phonesQuery
import dev.smartdialer.androiddata.contacts.readAtMost
import dev.smartdialer.androiddata.provider.Table
import dev.smartdialer.model.Contact
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.NumberKind
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonNumber
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.testing.platform.testAppDispatchers
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactsTest {
    private val phone = FakeProvider()

    private fun TestScope.repository() = AndroidContactRepository(phone, testAppDispatchers(testScheduler))

    private fun contact(name: String, number: String, id: String = "key-$name") =
        Contact(PersonId(id), name, listOf(PersonNumber(PhoneNumber(number))))

    @Test
    fun everyQueryHasALimit() {
        assertEquals(MAX_CONTACTS, contactsQuery().limit)
        assertEquals(MAX_NUMBERS, phonesQuery().limit)
        assertNull(contactsQuery().selection)
        // Favorites first, so a limit never drops one.
        assertTrue(contactsQuery().sort!!.startsWith("starred DESC"))
        val some = contactsQuery(listOf("a", "b"))
        assertEquals("lookup IN (?,?)", some.selection)
        assertEquals(listOf("a", "b"), some.args)
        assertEquals("contact_id IN (?)", phonesQuery(listOf(7)).selection)
        assertEquals(listOf("7"), phonesQuery(listOf(7)).args)
    }

    @Test
    fun putsContactsAndNumbersTogether() {
        val rows = listOf(
            ContactRow(1, "z", "Zed", starred = false, photo = "content://com.android.contacts/photo/1"),
            ContactRow(2, "e", "émile", starred = true, photo = null),
            ContactRow(3, "n", null, starred = false, photo = null),
            ContactRow(4, "x", null, starred = false, photo = null),
        )
        fun number(row: Long, raw: String) = PhoneRow(row, PersonNumber(PhoneNumber(raw)))
        val all = assemble(rows, listOf(number(1, "415 555 0112"), number(1, "(415) 555-0112"), number(3, "911")))
        // Accented names sort among the others, a nameless contact shows its number, and one with
        // neither is left out.
        assertEquals(listOf("911", "émile", "Zed"), all.map { it.contact.name })
        val zed = all.last().contact
        assertEquals(listOf(PhoneNumber("415 555 0112")), zed.numbers.map { it.number })
        assertEquals(FileRef("content://com.android.contacts/photo/1"), zed.photo)
        assertTrue(all[1].contact.favorite)
    }

    @Test
    fun readsNumberKinds() {
        assertEquals(NumberKind.Mobile, numberKind(Phone.TYPE_MOBILE))
        assertEquals(NumberKind.Home, numberKind(Phone.TYPE_HOME))
        assertEquals(NumberKind.Work, numberKind(Phone.TYPE_WORK_MOBILE))
        assertEquals(NumberKind.Other, numberKind(Phone.TYPE_CUSTOM))
        assertEquals(NumberKind.Other, numberKind(null))
    }

    @Test
    fun writesANumberEveryWayItMayBeSaved() {
        val forms = lookupForms(PhoneNumber("(415) 555-0112"))
        assertEquals(listOf("(415) 555-0112", "4155550112", "+14155550112", "14155550112"), forms)
        assertEquals(listOf("+442079460000"), lookupForms(PhoneNumber("+442079460000")))
        assertEquals(listOf("911"), lookupForms(PhoneNumber("911")))
        assertEquals(emptyList<String>(), lookupForms(PhoneNumber("  ")))
    }

    @Test
    fun tellsLookupKeysFromNumbers() {
        assertTrue(mayBeLookupKey(PersonId("0r1-4F2B")))
        assertFalse(mayBeLookupKey(PersonId("+14155550112")))
        assertFalse(mayBeLookupKey(PersonId("*67#")))
        assertFalse(mayBeLookupKey(PersonId("a/b")))
    }

    @Test
    fun readsTheListOnceUntilItChanges() = runTest {
        val repository = repository()
        phone.addContact(contact("Ada", "4155550112"))
        repository.contacts().first()
        repository.contacts("ad").first()
        repository.dialMatches("23", 3).first()
        repository.favorites().first()
        assertEquals(1, phone.reads.count { it.table == Table.Contacts })
        assertEquals(1, phone.observerCount)

        phone.addContact(contact("Ben", "5105550134"))
        assertEquals(2, repository.contacts().first().size)
        assertEquals(2, phone.reads.count { it.table == Table.Contacts })

        repository.close()
        assertEquals(0, phone.observerCount)
    }

    @Test
    fun looksUpACallerWithoutReadingEveryone() = runTest {
        phone.addContact(contact("Ada", "+1 415 555 0112"))
        phone.addContact(contact("Ben", "5105550134"))
        val found = repository().lookup(PhoneNumber("4155550112"))
        assertEquals("Ada", found?.name)
        val lists = phone.reads.filter { it.table == Table.Contacts || it.table == Table.Phones }
        assertTrue(lists.isNotEmpty() && lists.all { it.selection != null })
    }

    @Test
    fun followsALookupKeyThatChanged() = runTest {
        phone.addContact(contact("Ada", "4155550112", id = "new"))
        phone.movedKeys["old"] = "new"
        val repository = repository()
        assertEquals("Ada", repository.person(PersonId("old")).first()?.name)
        assertEquals(setOf(PersonId("old")), repository.people(setOf(PersonId("old"))).first().keys)
        assertEquals(WriteResult.Done(1), repository.trySetFavorite(PersonId("old"), true))
        assertEquals(listOf("Ada"), repository.favorites().first().map { it.name })
    }

    @Test
    fun saysWhyWhenContactsMayNotBeRead() = runTest {
        phone.addContact(contact("Ada", "4155550112"))
        phone.denied += listOf("android.permission.READ_CONTACTS", "android.permission.WRITE_CONTACTS")
        val repository = repository()
        val missing = DataResult.Unavailable(
            UnavailableReason.PermissionMissing("android.permission.READ_CONTACTS"),
        )
        assertEquals(missing, repository.contactsResult().first())
        assertEquals(missing, repository.favoritesResult().first())
        assertEquals(missing, repository.dialMatchesResult("2", 3).first())
        assertEquals(missing, repository.personResult(PersonId("key-Ada")).first())
        assertEquals(missing, repository.lookupResult(PhoneNumber("4155550112")))
        assertEquals(emptyList<Contact>(), repository.contacts().first())
        assertNull(repository.person(PersonId("key-Ada")).first())
        assertEquals(emptyMap<PersonId, Any>(), repository.people(setOf(PersonId("key-Ada"))).first())
        assertNull(repository.lookup(PhoneNumber("4155550112")))
        repository.setFavorite(PersonId("key-Ada"), true)
        assertTrue(repository.trySetFavorite(PersonId("key-Ada"), true) is WriteResult.Unavailable)
        assertEquals(0, phone.observerCount)
    }

    @Test
    fun fillsACollectedListOnceAllowed() = runTest {
        phone.addContact(contact("Ada", "4155550112"))
        phone.denied += "android.permission.READ_CONTACTS"
        val repository = repository()
        val filled = async(start = CoroutineStart.UNDISPATCHED) { repository.contacts().first { it.isNotEmpty() } }
        runCurrent()
        assertFalse(filled.isCompleted)
        phone.denied.clear()
        repository.refresh()
        assertEquals("Ada", filled.await().single().name)
    }

    @Test
    fun forgetsTheListWhenPermissionGoesAway() = runTest {
        phone.addContact(contact("Ada", "4155550112"))
        val repository = repository()
        assertEquals(1, repository.contacts().first().size)
        phone.denied += "android.permission.READ_CONTACTS"
        assertEquals(emptyList<Contact>(), repository.contacts().first())
    }

    @Test
    fun saysWhenAndroidDoesNotAnswer() = runTest {
        phone.failing = true
        val failed = DataResult.Unavailable(UnavailableReason.ProviderFailed)
        val repository = repository()
        assertEquals(failed, repository.contactsResult().first())
        assertEquals(failed, repository.lookupResult(PhoneNumber("4155550112")))
        phone.failing = false
        assertEquals(DataResult.Ready(emptyList<Contact>()), repository.contactsResult().first())
    }

    @Test
    fun asksTheContactsAppToAddAndEdit() {
        val new = newContactRequest(PhoneNumber("4155550112"), "Ada")
        assertEquals(Intent.ACTION_INSERT, new.action)
        assertEquals(EditorTarget.NewContact, new.target)
        assertEquals(mapOf("phone" to "4155550112", "name" to "Ada"), new.filled)
        assertEquals(emptyMap<String, String>(), newContactRequest(null, " ").filled)
        assertEquals(Intent.ACTION_INSERT_OR_EDIT, addNumberRequest(PhoneNumber("911")).action)
        val edit = editRequest("key", 4)
        assertEquals(Intent.ACTION_EDIT, edit.action)
        assertEquals(EditorTarget.Existing("key", 4), edit.target)
    }

    @Test
    fun opensOnlyContactPhotosAndBoundsTheirSize() {
        assertTrue(isContactPhoto(FileRef("content://com.android.contacts/display_photo/3")))
        assertFalse(isContactPhoto(FileRef("content://com.android.contacts.evil/1")))
        assertFalse(isContactPhoto(FileRef("file:///data/data/dev.smartdialer/databases/real.db")))
        val bytes = ByteArray(20_000) { it.toByte() }
        assertArrayEquals(bytes, readAtMost(bytes.inputStream(), bytes.size))
        assertNull(readAtMost(bytes.inputStream(), bytes.size - 1))
    }
}
