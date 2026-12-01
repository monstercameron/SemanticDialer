package dev.smartdialer.androiddata

import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.Contacts
import dev.smartdialer.androiddata.contacts.AndroidContactRepository
import dev.smartdialer.androiddata.provider.PAGE_ROWS
import dev.smartdialer.androiddata.provider.Table
import dev.smartdialer.domain.data.ContactChangeResult
import dev.smartdialer.domain.data.VcardExport
import dev.smartdialer.domain.data.likelyDuplicates
import dev.smartdialer.model.Contact
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonNumber
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.testing.platform.testAppDispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** More than the 10,000 contacts and 30,000 numbers that were once read at most. */
private const val PEOPLE = 32_000
private const val DOCUMENT = "content://documents/all.vcf"

/** A directory of tens of thousands, read in pages, with everyone in it reachable. */
class LargeContactStoreTest {
    private val phone = FakeProvider()

    private fun TestScope.repository() = AndroidContactRepository(phone, testAppDispatchers(testScheduler))

    private fun number(index: Int) = "415${(2_000_000 + index)}"

    /**
     * Everyone is "Person n" with one number. The last is a favorite named apart, whose number is
     * also the last of all.
     */
    private fun fill(): Long {
        for (index in 1 until PEOPLE) {
            phone.addContact(
                Contact(PersonId("key-$index"), "Person $index", listOf(PersonNumber(PhoneNumber(number(index))))),
            )
        }
        return phone.addContact(
            Contact(
                PersonId("key-last"),
                "Zyx Wwwwww",
                listOf(PersonNumber(PhoneNumber("7075550199"))),
                favorite = true,
            ),
        )
    }

    @Test
    fun readsEveryoneInPages() = runTest {
        fill()
        val all = repository().contacts().first()
        assertEquals(PEOPLE, all.size)
        assertEquals(PEOPLE, all.sumOf { it.numbers.size })
        for (table in listOf(Table.Contacts, Table.Phones)) {
            val pages = phone.reads.filter { it.table == table }
            // One more than are full, which ends the reading.
            assertEquals(PEOPLE / PAGE_ROWS + 1, pages.size)
            assertTrue(pages.all { it.limit == PAGE_ROWS && it.offset == 0 })
        }
    }

    @Test
    fun findsTheLastOneByNameKeysAndNumber() = runTest {
        fill()
        val repository = repository()
        assertEquals(listOf("Zyx Wwwwww"), repository.contacts("zyx").first().map { it.name })
        assertEquals(listOf("Zyx Wwwwww"), repository.contacts("555-0199").first().map { it.name })
        // 999999 spells "Wwwwww", and no number here has those digits in a row.
        assertEquals(listOf("Zyx Wwwwww"), repository.dialMatches("999999", 3).first().map { it.name })
        assertEquals(listOf("Zyx Wwwwww"), repository.dialMatches("7075550199", 3).first().map { it.name })
        assertEquals(listOf("Zyx Wwwwww"), repository.favorites().first().map { it.name })
        assertEquals("Zyx Wwwwww", repository.lookup(PhoneNumber("7075550199"))?.name)
        assertEquals("Zyx Wwwwww", repository.person(PersonId("key-last")).first()?.name)
    }

    @Test
    fun readsNothingMoreForEachKeyTyped() = runTest {
        fill()
        val repository = repository()
        repository.dialMatches("9", 3).first()
        val read = phone.reads.size
        for (keys in listOf("99", "999", "9995", "707", "7075")) repository.dialMatches(keys, 3).first()
        for (text in listOf("z", "zy", "zyx", "person 31999")) repository.contacts(text).first()
        assertEquals(read, phone.reads.size)
    }

    @Test
    fun readsAgainOnceTheContactsChange() = runTest {
        val last = fill()
        val repository = repository()
        assertEquals(emptyList<Contact>(), repository.contacts("5550111").first())
        phone.addPhone(last, "7075550111")
        phone.announce(calls = false)
        assertEquals(listOf("Zyx Wwwwww"), repository.contacts("5550111").first().map { it.name })
    }

    @Test
    fun editsAContactPastTheOldCaps() = runTest {
        val last = fill()
        val raw = phone.addRaw(last)
        phone.addField(raw, Phone.CONTENT_ITEM_TYPE, "7075550199", Phone.TYPE_MOBILE)
        val manager = repository().manager
        val draft = checkNotNull(manager.draft(PersonId("key-last")))
        assertEquals("Zyx Wwwwww", draft.name)
        val changed = draft.copy(numbers = draft.numbers.map { it.copy(number = "7075550142") })
        assertTrue(manager.save(changed) is ContactChangeResult.Done)
        assertEquals("7075550142", phone.fields.single()[Phone.NUMBER])
    }

    @Test
    fun findsAndMergesDuplicatesPastTheOldCaps() = runTest {
        val last = fill()
        val twin = phone.addContact(
            Contact(PersonId("key-twin"), "Zyx Wwwwww", listOf(PersonNumber(PhoneNumber("7075550177")))),
        )
        phone.addRaw(last)
        phone.addRaw(twin)
        val repository = repository()
        val groups = likelyDuplicates(repository.contacts().first())
        assertEquals(listOf(listOf("key-last", "key-twin")), groups.map { group -> group.map { it.id.value }.sorted() })
        val merged = repository.manager.merge(groups.single().map { it.id })
        assertTrue(merged is ContactChangeResult.Done)
        assertEquals(PEOPLE, repository.contacts().first().size)
        assertEquals(2, repository.contacts("zyx").first().single().numbers.size)
    }

    @Test
    fun exportsEveryoneAndCountsWhoWasSkipped() = runTest {
        fill()
        phone.unreadableCards += listOf("key-17", "key-31000")
        // A row without a lookup key cannot be written, and is counted.
        phone.contacts[20_000][Contacts.LOOKUP_KEY] = ""
        val result = repository().manager.exportVcard(DOCUMENT)
        assertEquals(VcardExport.Written(PEOPLE - 3, 3), result)
        assertEquals(PEOPLE - 3, phone.documents.getValue(DOCUMENT).toSet().size)
        assertTrue("key-last" in phone.documents.getValue(DOCUMENT))
    }

    @Test
    fun failsRatherThanLeavingSomeOut() = runTest {
        fill()
        // A provider that gives the first page again and again.
        phone.repeatsFirstPage = true
        val failed = DataResult.Unavailable(UnavailableReason.ProviderFailed)
        assertEquals(failed, repository().contactsResult().first())
    }
}
