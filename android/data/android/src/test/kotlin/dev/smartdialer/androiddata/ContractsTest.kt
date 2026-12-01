package dev.smartdialer.androiddata

import dev.smartdialer.androiddata.calllog.AndroidCallLogRepository
import dev.smartdialer.androiddata.calllog.CallPlaces
import dev.smartdialer.androiddata.calllog.callIdOf
import dev.smartdialer.androiddata.calllog.callTypes
import dev.smartdialer.androiddata.contacts.AndroidContactRepository
import dev.smartdialer.model.CallId
import dev.smartdialer.model.Contact
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonNumber
import dev.smartdialer.model.PlaceTag
import dev.smartdialer.testing.data.CallLogContract
import dev.smartdialer.testing.data.CallLogHarness
import dev.smartdialer.testing.data.ContactContract
import dev.smartdialer.testing.data.ContactHarness
import dev.smartdialer.testing.platform.testAppDispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.junit.Test

/** What every contacts and call history repository must do, run over a pretend phone. */
class ContractsTest {
    @Test
    fun contacts() = ContactContract {
        val phone = FakeProvider()
        val contacts = AndroidContactRepository(phone, testAppDispatchers(testScheduler))
        ContactHarness(contacts) { contact -> contact.also { phone.addContact(it) } }
    }.verify()

    @Test
    fun callLog() = CallLogContract {
        val phone = FakeProvider()
        val dispatchers = testAppDispatchers(testScheduler)
        val contacts = AndroidContactRepository(phone, dispatchers)
        val tags = MutableStateFlow(emptyMap<CallId, PlaceTag>())
        val callLog = AndroidCallLogRepository(phone, contacts.matching, CallPlaces { tags }, dispatchers)
        fun addContact(contact: Contact) = contact.also { phone.addContact(it) }
        CallLogHarness(
            callLog,
            addCall = { entry ->
                val known = entry.party as? Party.Known
                // The phone knows who someone is only from its contacts.
                val person = known?.person
                if (person != null && phone.contacts.none { person.value in it.values }) {
                    addContact(Contact(person, person.value, listOf(PersonNumber(known.number))))
                }
                val date = entry.startedAt.toEpochMilli()
                val number = known?.number?.raw.orEmpty()
                val id = callIdOf(date, number)
                entry.place?.let { place -> tags.update { it + (id to place) } }
                phone.addCall(
                    date = date,
                    number = number,
                    type = callTypes(entry.kind).first(),
                    presentation = if (known == null) 2 else 1,
                    new = if (entry.seen) 0 else 1,
                    read = if (entry.seen) 1 else 0,
                )
                entry.copy(id = id)
            },
            addContact = ::addContact,
        )
    }.verify()
}
