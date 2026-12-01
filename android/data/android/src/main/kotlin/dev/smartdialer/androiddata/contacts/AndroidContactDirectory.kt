package dev.smartdialer.androiddata.contacts

import dev.smartdialer.androiddata.valueOrNull
import dev.smartdialer.domain.export.ContactDirectory
import dev.smartdialer.model.Contact
import dev.smartdialer.model.PersonId
import kotlinx.coroutines.flow.first

/**
 * The contacts as export and import ask for them, to match people between phones. Unlike the
 * repository's own reads, it tells contacts that cannot be read apart from none.
 */
class AndroidContactDirectory(private val contacts: AndroidContactRepository) : ContactDirectory {
    override suspend fun everyone(): List<Contact>? = contacts.contactsResult().first().valueOrNull()

    override suspend fun named(ids: Set<PersonId>): Map<PersonId, Contact>? {
        if (everyone() == null) return null
        // The repository also follows a lookup key that has changed since it was saved.
        return contacts.people(ids).first()
            .mapNotNull { (id, person) -> (person as? Contact)?.let { id to it } }
            .toMap()
    }
}
