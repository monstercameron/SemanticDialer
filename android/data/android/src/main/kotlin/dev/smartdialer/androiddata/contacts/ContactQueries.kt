// The contacts queries and what their rows mean.

package dev.smartdialer.androiddata.contacts

import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.PhoneLookup
import dev.smartdialer.androiddata.DataResult
import dev.smartdialer.androiddata.provider.PAGE_ROWS
import dev.smartdialer.androiddata.provider.ProviderGateway
import dev.smartdialer.androiddata.provider.ProviderQuery
import dev.smartdialer.androiddata.provider.Row
import dev.smartdialer.androiddata.provider.Table
import dev.smartdialer.androiddata.provider.inClause
import dev.smartdialer.androiddata.provider.readEvery
import dev.smartdialer.model.Contact
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.NumberKind
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonNumber
import dev.smartdialer.model.PhoneNumber
import java.text.Collator

/** The most contacts one number is looked up among. */
private const val MAX_SHARING_A_NUMBER = 20

private val contactColumns = listOf(
    Contacts._ID,
    Contacts.LOOKUP_KEY,
    Contacts.DISPLAY_NAME_PRIMARY,
    Contacts.STARRED,
    Contacts.PHOTO_URI,
    Contacts.PHOTO_THUMBNAIL_URI,
)

/** All contacts, or those with the [lookupKeys], a page of them. [readContacts] reads every page. */
internal fun contactsQuery(lookupKeys: List<String>? = null) = ProviderQuery(
    Table.Contacts,
    contactColumns,
    limit = PAGE_ROWS,
    selection = lookupKeys?.let { inClause(Contacts.LOOKUP_KEY, it.size) },
    args = lookupKeys.orEmpty(),
)

internal fun ProviderGateway.readContacts(lookupKeys: List<String>? = null): DataResult<List<ContactRow>> =
    readEvery(contactsQuery(lookupKeys), Contacts._ID, ::contactRow)

/** The contact kept in the row [rowId]. */
internal fun contactsByRowQuery(rowId: Long) = ProviderQuery(
    Table.Contacts,
    contactColumns,
    limit = 1,
    selection = inClause(Contacts._ID, 1),
    args = listOf(rowId.toString()),
)

/** The contact [lookupKey] points to now. */
internal fun contactByKeyQuery(lookupKey: String) =
    ProviderQuery(Table.ContactByKey(lookupKey), contactColumns, limit = 1)

/** All numbers, or those of the contacts with the [contactIds], a page of them. */
internal fun phonesQuery(contactIds: List<Long>? = null) = ProviderQuery(
    Table.Phones,
    listOf(
        Phone._ID,
        Phone.CONTACT_ID,
        Phone.NUMBER,
        Phone.TYPE,
        Phone.LABEL,
        Phone.IS_SUPER_PRIMARY,
        Phone.IS_PRIMARY,
    ),
    limit = PAGE_ROWS,
    selection = contactIds?.let { inClause(Phone.CONTACT_ID, it.size) },
    args = contactIds.orEmpty().map(Long::toString),
)

internal fun ProviderGateway.readPhones(contactIds: List<Long>? = null): DataResult<List<PhoneRow>> =
    readEvery(phonesQuery(contactIds), Phone._ID, ::phoneRow)

/** Email is a Data MIME type; its address lives in data1. */
internal fun ProviderGateway.readEmails(contactIds: List<Long>? = null): DataResult<List<EmailRow>> {
    val forContacts = contactIds?.let { " AND ${inClause(Data.CONTACT_ID, it.size)}" }.orEmpty()
    val query = ProviderQuery(
        Table.Data,
        listOf(Data._ID, Data.CONTACT_ID, Email.ADDRESS),
        limit = PAGE_ROWS,
        selection = "${Data.MIMETYPE} = ?$forContacts",
        args = listOf(Email.CONTENT_ITEM_TYPE) + contactIds.orEmpty().map(Long::toString),
    )
    return readEvery(query, Data._ID) { row ->
        val id = row.number(Data.CONTACT_ID) ?: return@readEvery null
        row.text(Email.ADDRESS)?.trim()?.takeIf { it.isNotEmpty() }?.let { EmailRow(id, it) }
    }
}

internal data class EmailRow(val contactId: Long, val address: String)

/** Android's search for who has [number], which gives lookup keys. */
internal fun phoneLookupQuery(number: String) = ProviderQuery(
    Table.PhoneLookup(number),
    listOf(PhoneLookup.LOOKUP_KEY),
    limit = MAX_SHARING_A_NUMBER,
)

internal fun lookupKey(row: Row): String? = row.text(PhoneLookup.LOOKUP_KEY)?.takeIf { it.isNotEmpty() }

internal data class ContactRow(
    val rowId: Long,
    val lookupKey: String,
    val name: String?,
    val starred: Boolean,
    val photo: String?,
)

internal data class PhoneRow(
    val contactId: Long,
    val number: PersonNumber,
    /** How much of a main number it is: 2 for the contact's own, 1 for one account's, else 0. */
    val main: Int = 0,
)

internal fun contactRow(row: Row): ContactRow? {
    val rowId = row.number(Contacts._ID) ?: return null
    val key = row.text(Contacts.LOOKUP_KEY)?.takeIf { it.isNotEmpty() } ?: return null
    return ContactRow(
        rowId,
        key,
        row.text(Contacts.DISPLAY_NAME_PRIMARY)?.takeIf { it.isNotBlank() },
        row.number(Contacts.STARRED) == 1L,
        row.text(Contacts.PHOTO_URI) ?: row.text(Contacts.PHOTO_THUMBNAIL_URI),
    )
}

internal fun phoneRow(row: Row): PhoneRow? {
    val contact = row.number(Phone.CONTACT_ID) ?: return null
    val number = row.text(Phone.NUMBER)?.takeIf { it.isNotBlank() } ?: return null
    val type = row.number(Phone.TYPE)?.toInt()
    val custom = row.text(Phone.LABEL)?.takeIf { type == Phone.TYPE_CUSTOM && it.isNotBlank() }
    val main = when {
        row.number(Phone.IS_SUPER_PRIMARY) == 1L -> 2
        row.number(Phone.IS_PRIMARY) == 1L -> 1
        else -> 0
    }
    return PhoneRow(contact, PersonNumber(PhoneNumber(number), numberKind(type), custom), main)
}

internal fun numberKind(type: Int?): NumberKind = when (type) {
    Phone.TYPE_MOBILE -> NumberKind.Mobile
    Phone.TYPE_HOME -> NumberKind.Home
    Phone.TYPE_WORK, Phone.TYPE_WORK_MOBILE -> NumberKind.Work
    else -> NumberKind.Other
}

/** A contact and the row Android keeps it in, which may change when contacts are merged. */
internal data class StoredContact(val rowId: Long, val contact: Contact)

/**
 * Puts contacts and their numbers together, ordered by name ignoring case. A person's main number
 * comes first, then the others as they were read. A contact without a name is known by its first
 * number or email address. A row with none of these is left out.
 */
internal fun assemble(
    contacts: List<ContactRow>,
    phones: List<PhoneRow>,
    emails: List<EmailRow>,
): List<StoredContact> {
    val numbers = phones.groupBy { it.contactId }
    val addresses = emails.groupBy({ it.contactId }, { it.address })
    val order = Collator.getInstance().apply { strength = Collator.SECONDARY }
    return contacts.mapNotNull { row ->
        // Several accounts often hold the same number.
        val own = numbers[row.rowId].orEmpty()
            .sortedByDescending { it.main }
            .map { it.number }
            .distinctBy { it.number.normalized() }
        val email = addresses[row.rowId].orEmpty().distinct()
        val name = row.name ?: own.firstOrNull()?.number?.raw ?: email.firstOrNull() ?: return@mapNotNull null
        StoredContact(
            row.rowId,
            Contact(PersonId(row.lookupKey), name, own, row.starred, row.photo?.let(::FileRef), email),
        )
    }
        // Each name is worked on once, which matters with tens of thousands of them.
        .map { order.getCollationKey(it.contact.name) to it }
        .sortedBy { it.first }
        .map { it.second }
}

/**
 * The ways to write [number] that name the same phone, the given one first: without formatting,
 * and for a North American number with and without its leading `1` or `+1`.
 */
internal fun lookupForms(number: PhoneNumber): List<String> {
    if (number.raw.isBlank()) return emptyList()
    val plain = number.normalized().raw
    val national = when {
        plain.length == 12 && plain.startsWith("+1") -> plain.drop(2)
        plain.length == 11 && plain.startsWith("1") -> plain.drop(1)
        plain.length == 10 && plain.all(Char::isDigit) && plain[0] in '2'..'9' -> plain
        else -> null
    }
    val others = national?.let { listOf(it, "+1$it", "1$it") }.orEmpty()
    return (listOf(number.raw, plain) + others).distinct()
}

/** Whether an id could be a lookup key, as opposed to the number of someone who is not a contact. */
internal fun mayBeLookupKey(id: PersonId): Boolean =
    '/' !in id.value && id.value.isNotBlank() && !id.value.all { it.isDigit() || it in "+*#,;" }
