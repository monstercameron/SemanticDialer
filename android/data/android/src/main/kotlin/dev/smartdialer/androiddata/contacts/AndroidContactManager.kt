// Creating, editing, merging and exporting contacts in Android's own contacts.

package dev.smartdialer.androiddata.contacts

import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.Photo
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.RawContacts
import dev.smartdialer.androiddata.DataResult
import dev.smartdialer.androiddata.UnavailableReason
import dev.smartdialer.androiddata.provider.ContactChange
import dev.smartdialer.androiddata.provider.PAGE_ROWS
import dev.smartdialer.androiddata.provider.PORTRAIT_PHOTO_OPERATION
import dev.smartdialer.androiddata.provider.PORTRAIT_PHOTO_TAG
import dev.smartdialer.androiddata.provider.PORTRAIT_PHOTO_VERSION
import dev.smartdialer.androiddata.provider.PortraitPhotoKey
import dev.smartdialer.androiddata.provider.ProviderGateway
import dev.smartdialer.androiddata.provider.ProviderQuery
import dev.smartdialer.androiddata.provider.Row
import dev.smartdialer.androiddata.provider.Table
import dev.smartdialer.androiddata.provider.inClause
import dev.smartdialer.androiddata.provider.readEvery
import dev.smartdialer.domain.data.ContactChangeResult
import dev.smartdialer.domain.data.ContactDraft
import dev.smartdialer.domain.data.ContactManager
import dev.smartdialer.domain.data.ContactPictureIntent
import dev.smartdialer.domain.data.ContactPictureWrite
import dev.smartdialer.domain.data.ContactProblem
import dev.smartdialer.domain.data.EditableEmail
import dev.smartdialer.domain.data.EditableNumber
import dev.smartdialer.domain.data.VcardExport
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.model.NumberKind
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

// AOSP exposes the read-only flags in its SQL views but omits them from the URI projection maps.
// Filter on the raw-contact flag for write targets and on the separate data flag for field edits.
private fun rawContactsOf(contacts: List<Long>, writableOnly: Boolean = false): ProviderQuery {
    val inContacts = inClause(RawContacts.CONTACT_ID, contacts.size)
    return ProviderQuery(
        Table.RawContacts,
        listOf(RawContacts._ID),
        limit = PAGE_ROWS,
        selection = if (writableOnly) "$inContacts AND ${RawContacts.RAW_CONTACT_IS_READ_ONLY} = ?" else inContacts,
        args = contacts.map(Long::toString).let { if (writableOnly) it + "0" else it },
    )
}

private fun rawContact(id: Long) = ProviderQuery(
    Table.RawContacts,
    listOf(RawContacts.CONTACT_ID),
    limit = 1,
    selection = inClause(RawContacts._ID, 1),
    args = listOf(id.toString()),
)

private fun fieldsOf(contact: Long, column: String, value: String) = ProviderQuery(
    Table.Data,
    listOf(
        Data._ID,
        Data.RAW_CONTACT_ID,
        Data.MIMETYPE,
        Data.DATA1,
        Data.DATA2,
        Data.DATA3,
        PORTRAIT_PHOTO_OPERATION,
        PORTRAIT_PHOTO_TAG,
        Data.DATA13,
        Data.DATA_VERSION,
        Data.IS_SUPER_PRIMARY,
    ),
    limit = PAGE_ROWS,
    selection = "${Data.CONTACT_ID} = ? AND $column = ?",
    args = listOf(contact.toString(), value),
)

private data class Field(
    val id: Long,
    val rawContact: Long,
    val mimeType: String,
    val value: String?,
    val type: Int?,
    val label: String?,
    val pictureRow: Long?,
    val pictureTag: String?,
    val pictureOperation: String?,
    val version: Long?,
    val superPrimary: Boolean,
)

private fun field(row: Row): Field? {
    val mime = row.text(Data.MIMETYPE) ?: return null
    val photo = mime == Photo.CONTENT_ITEM_TYPE
    return Field(
        id = row.number(Data._ID) ?: return null,
        rawContact = row.number(Data.RAW_CONTACT_ID) ?: return null,
        mimeType = mime,
        value = row.text(Data.DATA1),
        type = row.number(Data.DATA2)?.toInt(),
        label = row.text(Data.DATA3),
        pictureRow = if (photo) row.text(Data.DATA13)?.toLongOrNull() else null,
        pictureTag = if (photo) row.text(PORTRAIT_PHOTO_TAG) else null,
        pictureOperation = if (photo) row.text(PORTRAIT_PHOTO_OPERATION) else null,
        version = row.number(Data.DATA_VERSION),
        superPrimary = row.number(Data.IS_SUPER_PRIMARY) == 1L,
    )
}

private fun phoneType(kind: NumberKind) = when (kind) {
    NumberKind.Mobile -> Phone.TYPE_MOBILE
    NumberKind.Home -> Phone.TYPE_HOME
    NumberKind.Work -> Phone.TYPE_WORK
    NumberKind.Other -> Phone.TYPE_OTHER
}

private fun phoneValues(number: EditableNumber) =
    mapOf(Phone.NUMBER to number.number.trim(), Phone.TYPE to phoneType(number.kind), Phone.LABEL to null)

private fun emailValues(email: EditableEmail) = mapOf(Email.ADDRESS to email.address.trim())

/** The structured parts are emptied, so that Android takes the name apart again. */
private fun nameValues(name: String) = mapOf(
    StructuredName.DISPLAY_NAME to name,
    StructuredName.GIVEN_NAME to null,
    StructuredName.FAMILY_NAME to null,
    StructuredName.PREFIX to null,
    StructuredName.MIDDLE_NAME to null,
    StructuredName.SUFFIX to null,
    StructuredName.PHONETIC_GIVEN_NAME to null,
    StructuredName.PHONETIC_MIDDLE_NAME to null,
    StructuredName.PHONETIC_FAMILY_NAME to null,
)

/** Ends a step of a change with why it cannot go on. */
private class Stop(val problem: ContactProblem, val externalPicture: Boolean = false) : Exception()

private fun problemOf(reason: UnavailableReason) = when (reason) {
    is UnavailableReason.PermissionMissing -> ContactProblem.NoPermission
    UnavailableReason.ProviderFailed -> ContactProblem.Failed
}

private fun <T> DataResult<T>.orStop(): T = when (this) {
    is DataResult.Ready -> value
    is DataResult.Unavailable -> throw Stop(problemOf(reason))
}

internal class AndroidContactManager(
    private val contacts: AndroidContactRepository,
    private val gateway: ProviderGateway,
    private val dispatchers: AppDispatchers,
    private val pictureOwner: suspend (Long, Boolean) -> String?,
) : ContactManager {
    private val changingPicture = Mutex()

    /** A contact as stored, with its writable raw contacts and data rows. */
    private class Stored(val row: ContactRow, val writableRaws: List<Long>, val fields: List<Field>) {
        /** The raw contact new fields go to: one that may be changed and already holds some. */
        val target: Long? =
            fields.firstOrNull { it.rawContact in writableRaws && it.mimeType in EDITED }?.rawContact
                ?: writableRaws.firstOrNull()

        fun editable(mimeType: String) = fields.filter { it.mimeType == mimeType && it.rawContact in writableRaws }

        /** The numbers that may be changed, each once. */
        fun numbers(): List<EditableNumber> = editable(Phone.CONTENT_ITEM_TYPE)
            .filter { !it.value.isNullOrBlank() }
            .groupBy { PhoneNumber(it.value.orEmpty()).normalized() }
            .values.map { same ->
                val first = same.first()
                EditableNumber(
                    number = first.value.orEmpty(),
                    kind = numberKind(first.type),
                    customLabel = first.label?.takeIf { first.type == Phone.TYPE_CUSTOM && it.isNotBlank() },
                    rows = same.map { it.id },
                )
            }

        fun emails(): List<EditableEmail> = editable(Email.CONTENT_ITEM_TYPE)
            .filter { !it.value.isNullOrBlank() }
            .groupBy { it.value.orEmpty().trim() }
            .map { (address, rows) -> EditableEmail(address, rows.map { it.id }) }
    }

    private fun stored(id: PersonId): Stored {
        gateway.blocker(Table.Contacts)?.let { throw Stop(problemOf(it)) }
        val row = contacts.rowNow(id).orStop() ?: throw Stop(ContactProblem.NotFound)
        val raws = gateway.readEvery(rawContactsOf(listOf(row.rowId), writableOnly = true), RawContacts._ID) {
            it.number(RawContacts._ID)
        }.orStop()
        val fields = gateway.readEvery(fieldsOf(row.rowId, Data.IS_READ_ONLY, "0"), Data._ID, ::field).orStop()
        return Stored(row, raws, fields)
    }

    override suspend fun draft(id: PersonId): ContactDraft? = withContext(dispatchers.io) {
        try {
            val stored = stored(id)
            ContactDraft(PersonId(stored.row.lookupKey), stored.row.name.orEmpty(), stored.numbers(), stored.emails())
        } catch (stop: Stop) {
            null
        }
    }

    override suspend fun save(draft: ContactDraft): ContactChangeResult = change {
        val name = draft.name.trim()
        val numbers = draft.numbers.filter { it.number.isNotBlank() }
        val emails = draft.emails.filter { it.address.isNotBlank() }
        if (name.isEmpty() && numbers.isEmpty() && emails.isEmpty()) throw Stop(ContactProblem.Empty)
        val id = draft.id
        if (id == null) {
            create(name, numbers, emails)
        } else {
            edit(id, draft.copy(name = name, numbers = numbers, emails = emails))
        }
    }

    private fun create(name: String, numbers: List<EditableNumber>, emails: List<EditableEmail>): PersonId? {
        val changes = buildList {
            add(ContactChange.NewRawContact)
            if (name.isNotEmpty()) {
                add(ContactChange.AddData(null, StructuredName.CONTENT_ITEM_TYPE, nameValues(name)))
            }
            numbers.forEach { add(ContactChange.AddData(null, Phone.CONTENT_ITEM_TYPE, phoneValues(it))) }
            emails.forEach { add(ContactChange.AddData(null, Email.CONTENT_ITEM_TYPE, emailValues(it))) }
        }
        val raw = apply(changes) ?: return null
        return personOf(raw)
    }

    private fun edit(id: PersonId, draft: ContactDraft): PersonId? {
        val name = draft.name
        val numbers = draft.numbers
        val stored = stored(id)
        val target = stored.target ?: throw Stop(ContactProblem.ReadOnly)
        val changes = mutableListOf<ContactChange>()

        if (name != stored.row.name.orEmpty()) {
            val names = stored.editable(StructuredName.CONTENT_ITEM_TYPE)
            if (names.isEmpty()) {
                if (name.isNotEmpty()) {
                    changes += ContactChange.AddData(target, StructuredName.CONTENT_ITEM_TYPE, nameValues(name))
                }
            } else {
                names.forEach { changes += ContactChange.ChangeData(it.id, nameValues(name)) }
            }
        }

        // Only entries this contact has now are touched, whatever the draft names.
        val now = stored.numbers()
        val keptRows = numbers.flatMap { it.rows }.toSet()
        now.flatMap { it.rows }.filterNot(keptRows::contains).forEach { changes += ContactChange.RemoveData(it) }
        for (number in numbers) {
            val before = now.firstOrNull { old -> old.rows.any { it in number.rows } }
            if (before == null) {
                changes += ContactChange.AddData(target, Phone.CONTENT_ITEM_TYPE, phoneValues(number))
                continue
            }
            val values = buildMap<String, Any?> {
                if (number.number.trim() != before.number) put(Phone.NUMBER, number.number.trim())
                // A kind left alone keeps the user's own name for it.
                if (number.kind != before.kind) {
                    put(Phone.TYPE, phoneType(number.kind))
                    put(Phone.LABEL, null)
                }
            }
            if (values.isNotEmpty()) {
                before.rows.forEach { changes += ContactChange.ChangeData(it, values) }
            }
        }
        val before = stored.emails().mapNotNull { email ->
            val rows = email.rows.filter(draft.originalEmailRows::contains)
            email.copy(rows = rows).takeIf { rows.isNotEmpty() }
        }
        changes += emailChanges(target, before, draft.emails)
        if (changes.isNotEmpty()) apply(changes)
        return personOf(target)
    }

    private fun emailChanges(target: Long, before: List<EditableEmail>, after: List<EditableEmail>) =
        buildList<ContactChange> {
            val kept = after.flatMap { it.rows }.toSet()
            before.flatMap { it.rows }.filterNot(kept::contains).forEach { add(ContactChange.RemoveData(it)) }
            for (email in after) {
                val old = before.firstOrNull { entry -> entry.rows.any { it in email.rows } }
                if (old == null) {
                    add(ContactChange.AddData(target, Email.CONTENT_ITEM_TYPE, emailValues(email)))
                } else if (old.address != email.address.trim()) {
                    old.rows.forEach { add(ContactChange.ChangeData(it, emailValues(email))) }
                }
            }
        }

    override suspend fun merge(people: List<PersonId>): ContactChangeResult = change {
        gateway.blocker(Table.Contacts, write = true)?.let { throw Stop(problemOf(it)) }
        val rows = people.map { contacts.rowNow(it).orStop() ?: throw Stop(ContactProblem.NotFound) }
            .map { it.rowId }
            .distinct()
        if (rows.size < 2) throw Stop(ContactProblem.NotFound)
        val raws = gateway.readEvery(rawContactsOf(rows), RawContacts._ID) { it.number(RawContacts._ID) }.orStop()
        if (raws.size < 2) throw Stop(ContactProblem.NotFound)
        // Every pair, so that no rule of Android's takes one of them out again.
        val joins = raws.flatMapIndexed { index, first ->
            raws.drop(index + 1).map { ContactChange.Join(first, it) }
        }
        apply(joins)
        val after = raws.map { raw ->
            gateway.read(rawContact(raw)) { it.number(RawContacts.CONTACT_ID) }.orStop().firstOrNull()
        }
        if (after.distinct().size != 1) throw Stop(ContactProblem.NotMerged)
        personOf(raws.first())
    }

    override suspend fun exportVcard(destination: String): VcardExport = withContext(dispatchers.io) {
        try {
            // Every row counts, so that one without a lookup key is reported as skipped.
            val keys = gateway.readEvery(contactsQuery(), Contacts._ID) { it.text(Contacts.LOOKUP_KEY).orEmpty() }
                .orStop()
            val written = gateway.writeVcards(keys.filter { it.isNotEmpty() }, destination).orStop()
            VcardExport.Written(written, keys.size - written)
        } catch (stop: Stop) {
            VcardExport.Failed(stop.problem)
        }
    }

    override suspend fun setPicture(id: PersonId, picture: ByteArray?, onlyIfOwned: Boolean): ContactChangeResult =
        changingPicture.withLock {
            change {
                if (picture?.isEmpty() == true) throw Stop(ContactProblem.Empty)
                gateway.blocker(Table.Contacts, write = true)?.let { throw Stop(problemOf(it)) }
                val stored = stored(id)
                val changes = pictureChanges(stored, picture, onlyIfOwned)
                if (changes.isNotEmpty()) apply(changes)
                PersonId(stored.row.lookupKey)
            }
        }

    override suspend fun writePortraitPicture(intent: ContactPictureIntent): ContactPictureWrite =
        changingPicture.withLock {
            withContext(dispatchers.io) {
                val changes = try {
                    if (intent.picture?.isEmpty() == true) throw Stop(ContactProblem.Empty)
                    gateway.blocker(Table.Contacts, write = true)?.let { throw Stop(problemOf(it)) }
                    pictureChanges(stored(intent.person), intent.picture, intent.onlyIfOwned, intent.operation)
                } catch (stop: Stop) {
                    return@withContext if (stop.externalPicture) {
                        ContactPictureWrite.OwnershipChanged
                    } else {
                        ContactPictureWrite.Refused(stop.problem)
                    }
                }
                if (changes.isNotEmpty()) {
                    if (gateway.apply(changes) is DataResult.Unavailable) {
                        return@withContext ContactPictureWrite.Uncertain
                    }
                    contacts.changed()
                }
                ContactPictureWrite.Applied
            }
        }

    private suspend fun pictureChanges(
        stored: Stored,
        picture: ByteArray?,
        onlyIfOwned: Boolean,
        operation: String? = null,
    ): List<ContactChange> {
        val contact = stored.row.rowId
        val photos = fieldsOf(contact, Data.MIMETYPE, Photo.CONTENT_ITEM_TYPE)
        val fields = gateway.readEvery(photos, Data._ID, ::field).orStop()
        val ours = fields.filter { field ->
            field.pictureRow == field.id && field.pictureTag != null &&
                field.pictureTag == pictureOwner(field.rawContact, false)
        }
        // A replay must not insert another row or retake precedence from an external photo.
        if (operation != null) {
            val applied = ours.firstOrNull { it.pictureOperation == operation }
            if (applied != null) {
                if (!applied.superPrimary || applied.version != PORTRAIT_PHOTO_VERSION) {
                    throw Stop(ContactProblem.Failed, externalPicture = true)
                }
                return emptyList()
            }
        }
        val owned = ours.filter { it.version == PORTRAIT_PHOTO_VERSION }
        val changes = owned.mapTo(mutableListOf<ContactChange>()) {
            ContactChange.RemovePortraitPhoto(
                it.id,
                PortraitPhotoKey(contact, it.rawContact, checkNotNull(it.pictureTag)),
            )
        }
        if (picture != null) {
            val visible = owned.firstOrNull { it.superPrimary }
            if (onlyIfOwned && visible == null) throw Stop(ContactProblem.Failed, externalPicture = true)
            val target = visible?.rawContact ?: stored.target ?: throw Stop(ContactProblem.ReadOnly)
            val tag = pictureOwner(target, true) ?: throw Stop(ContactProblem.Failed)
            // Keep the previous photo row and let Contacts choose it again when our row goes away.
            changes += ContactChange.AddPortraitPhoto(PortraitPhotoKey(contact, target, tag), picture, operation)
        }
        return changes
    }

    private suspend fun change(work: suspend () -> PersonId?): ContactChangeResult = withContext(dispatchers.io) {
        try {
            ContactChangeResult.Done(work())
        } catch (stop: Stop) {
            ContactChangeResult.Refused(stop.problem)
        }
    }

    private fun apply(changes: List<ContactChange>): Long? {
        val added = gateway.apply(changes).orStop()
        contacts.changed()
        return added
    }

    /** The contact the raw contact [raw] is part of now, or null when it cannot be told. */
    private fun personOf(raw: Long): PersonId? {
        val result = gateway.read(rawContact(raw)) { it.number(RawContacts.CONTACT_ID) }
        val contact = (result as? DataResult.Ready)?.value?.firstOrNull() ?: return null
        val rows = gateway.read(contactsByRowQuery(contact), ::contactRow)
        return (rows as? DataResult.Ready)?.value?.firstOrNull()?.let { PersonId(it.lookupKey) }
    }

    private companion object {
        val EDITED = setOf(StructuredName.CONTENT_ITEM_TYPE, Phone.CONTENT_ITEM_TYPE, Email.CONTENT_ITEM_TYPE)
    }
}
