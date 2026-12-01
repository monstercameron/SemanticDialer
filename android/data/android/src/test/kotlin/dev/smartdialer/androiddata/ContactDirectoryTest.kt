package dev.smartdialer.androiddata

import dev.smartdialer.androiddata.contacts.AndroidContactDirectory
import dev.smartdialer.androiddata.contacts.AndroidContactRepository
import dev.smartdialer.model.Contact
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonNumber
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.testing.platform.testAppDispatchers
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ContactDirectoryTest {
    private val phone = FakeProvider()

    private fun TestScope.directory() =
        AndroidContactDirectory(AndroidContactRepository(phone, testAppDispatchers(testScheduler)))

    private val ada = Contact(PersonId("new"), "Ada", listOf(PersonNumber(PhoneNumber("4155550112"))))

    @Test
    fun givesEveryoneAndFollowsAKeyThatChanged() = runTest {
        phone.addContact(ada)
        phone.movedKeys["old"] = "new"
        val directory = directory()

        assertEquals(listOf("Ada"), directory.everyone()?.map { it.name })
        val named = directory.named(setOf(PersonId("old"), PersonId("gone")))!!
        assertEquals(setOf(PersonId("old")), named.keys)
        assertEquals(ada.numbers.map { it.number }, named.getValue(PersonId("old")).numbers.map { it.number })
    }

    @Test
    fun tellsContactsThatCannotBeReadFromNone() = runTest {
        val directory = directory()
        assertEquals(emptyList<Contact>(), directory.everyone())

        phone.denied += "android.permission.READ_CONTACTS"

        assertNull(directory.everyone())
        assertNull(directory.named(setOf(PersonId("new"))))
    }
}
