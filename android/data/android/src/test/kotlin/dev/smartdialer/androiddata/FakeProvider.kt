package dev.smartdialer.androiddata

import android.provider.CallLog.Calls
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.Photo
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.PhoneLookup
import android.provider.ContactsContract.RawContacts
import dev.smartdialer.androiddata.calllog.olderThanCursor
import dev.smartdialer.androiddata.provider.ContactChange
import dev.smartdialer.androiddata.provider.PORTRAIT_PHOTO_VERSION
import dev.smartdialer.androiddata.provider.PortraitPhotoKey
import dev.smartdialer.androiddata.provider.ProviderGateway
import dev.smartdialer.androiddata.provider.ProviderQuery
import dev.smartdialer.androiddata.provider.Row
import dev.smartdialer.androiddata.provider.Table
import dev.smartdialer.model.Contact
import dev.smartdialer.model.NumberKind
import dev.smartdialer.model.PhoneNumber

internal typealias Columns = MutableMap<String, Any?>

private const val CURSOR_ARGS = 3

/** The number column of every table, by which whole tables are paged. */
private const val ID = "_id"

/**
 * The contacts and call log of a pretend phone. It understands the selections the module writes:
 * `column IN (?,…)` and `column != ?`, and for pages `_id > n`.
 */
internal class FakeProvider : ProviderGateway {
    val contacts = mutableListOf<Columns>()
    val phones = mutableListOf<Columns>()
    val calls = mutableListOf<Columns>()
    val rawContacts = mutableListOf<Columns>()
    val fields = mutableListOf<Columns>()

    /** Every change to the contacts, oldest first. */
    val applied = mutableListOf<ContactChange>()
    var beforeContactBatch: () -> Unit = {}

    /** Whether joining raw contacts has no effect, as when Android keeps them apart. */
    var keepsApart = false

    /** The lookup keys written to each document, the contacts that give no vCard, and a bad document. */
    val documents = mutableMapOf<String, List<String>>()
    val unreadableCards = mutableSetOf<String>()
    var unwritable: String? = null

    /** Lookup keys that now point somewhere else, old to new. */
    val movedKeys = mutableMapOf<String, String>()

    /** Permissions that are not granted. */
    val denied = mutableSetOf<String>()

    /** Whether every read and write fails. */
    var failing = false

    /** Whether the provider gives everything, whatever limit and offset are asked. */
    var ignoresPaging = false

    /** Whether asking for the rows after one is ignored, so that the first page comes again. */
    var repeatsFirstPage = false

    val reads = mutableListOf<ProviderQuery>()
    private val observers = mutableListOf<Pair<Boolean, () -> Unit>>()
    private var nextRow = 0L
    private var nextPhone = 0L

    val observerCount get() = observers.size

    fun addContact(contact: Contact, photo: String? = null): Long {
        val row = ++nextRow
        contacts += mutableMapOf(
            Contacts._ID to row,
            Contacts.LOOKUP_KEY to contact.id.value,
            Contacts.DISPLAY_NAME_PRIMARY to contact.name,
            Contacts.STARRED to if (contact.favorite) 1 else 0,
            Contacts.PHOTO_URI to photo,
        )
        contact.numbers.forEach { addPhone(row, it.number.raw, phoneType(it.kind)) }
        announce(calls = false)
        return row
    }

    fun addPhone(contactRow: Long, number: String, type: Int = Phone.TYPE_OTHER) {
        phones += mutableMapOf(
            Phone._ID to ++nextPhone,
            Phone.CONTACT_ID to contactRow,
            Phone.NUMBER to number,
            Phone.TYPE to type,
        )
    }

    private fun phoneType(kind: NumberKind) = when (kind) {
        NumberKind.Mobile -> Phone.TYPE_MOBILE
        NumberKind.Home -> Phone.TYPE_HOME
        NumberKind.Work -> Phone.TYPE_WORK
        NumberKind.Other -> Phone.TYPE_OTHER
    }

    fun addCall(
        date: Long,
        number: String = "7075550190",
        type: Int = Calls.INCOMING_TYPE,
        presentation: Int = Calls.PRESENTATION_ALLOWED,
        new: Int = 0,
        read: Int = 1,
    ): Columns {
        val call: Columns = mutableMapOf(
            Calls._ID to ++nextRow,
            Calls.NUMBER to number,
            Calls.NUMBER_PRESENTATION to presentation,
            Calls.TYPE to type,
            Calls.DATE to date,
            Calls.DURATION to 0L,
            Calls.NEW to new,
            Calls.IS_READ to read,
        )
        calls += call
        announce(calls = true)
        return call
    }

    /** Tells those watching that a table changed. */
    fun announce(calls: Boolean) {
        observers.filter { it.first == calls }.forEach { it.second() }
    }

    override fun blocker(table: Table, write: Boolean): UnavailableReason? {
        val group = if (table == Table.Calls) "CALL_LOG" else "CONTACTS"
        val permission = "android.permission.${if (write) "WRITE" else "READ"}_$group"
        return if (permission in denied) UnavailableReason.PermissionMissing(permission) else null
    }

    override fun <T : Any> read(query: ProviderQuery, map: (Row) -> T?): DataResult<List<T>> {
        blocker(query.table)?.let { return DataResult.Unavailable(it) }
        if (failing) return DataResult.Unavailable(UnavailableReason.ProviderFailed)
        reads += query
        val rows = rows(query.table).filter(matcher(query.selection, query.args))
        val sorted = when (query.table) {
            Table.Calls -> rows.sortedWith(
                compareByDescending<Columns> { it.long(Calls.DATE) }.thenByDescending { it.long(Calls._ID) },
            )

            else -> if (query.sort == ID) rows.sortedBy { it.long(ID) } else rows
        }
        val page = if (ignoresPaging) sorted else sorted.drop(query.offset).take(query.limit)
        return DataResult.Ready(page.mapNotNull { map(FakeRow(it)) })
    }

    private fun rows(table: Table): List<Columns> = when (table) {
        Table.Contacts -> contacts

        is Table.ContactByKey -> {
            val key = movedKeys[table.lookupKey] ?: table.lookupKey
            contacts.filter { it[Contacts.LOOKUP_KEY] == key }
        }

        is Table.Contact -> contacts.filter { it[Contacts._ID] == table.rowId }

        Table.Phones -> phones

        // Android ignores formatting here.
        is Table.PhoneLookup -> {
            val wanted = PhoneNumber(table.number).normalized()
            val owners = phones.filter { PhoneNumber(it[Phone.NUMBER] as String).normalized() == wanted }
                .map { it[Phone.CONTACT_ID] }
            contacts.filter { it[Contacts._ID] in owners }
                .map { mutableMapOf(PhoneLookup.LOOKUP_KEY to it[Contacts.LOOKUP_KEY]) }
        }

        Table.Calls -> calls

        Table.RawContacts -> rawContacts

        Table.Data -> fields
    }

    /** Adds a raw contact to a contact, giving its id. */
    fun addRaw(contactRow: Long, readOnly: Boolean = false): Long {
        val id = ++nextRow
        rawContacts += mutableMapOf(
            RawContacts._ID to id,
            RawContacts.CONTACT_ID to contactRow,
            RawContacts.RAW_CONTACT_IS_READ_ONLY to if (readOnly) 1 else 0,
        )
        return id
    }

    /** Adds one field to a raw contact, giving its row id. */
    fun addField(raw: Long, mimeType: String, value: String?, type: Int? = null, readOnly: Boolean = false): Long {
        val id = ++nextRow
        fields += mutableMapOf(
            Data._ID to id,
            Data.RAW_CONTACT_ID to raw,
            Data.CONTACT_ID to contactOf(raw),
            Data.MIMETYPE to mimeType,
            Data.DATA1 to value,
            Data.DATA2 to type,
            Data.IS_READ_ONLY to if (readOnly) 1 else 0,
        )
        return id
    }

    private fun contactOf(raw: Long) = rawContacts.single { it[RawContacts._ID] == raw }.long(RawContacts.CONTACT_ID)

    override fun apply(changes: List<ContactChange>): DataResult<Long?> {
        blocker(Table.Data, write = true)?.let { return DataResult.Unavailable(it) }
        if (failing) return DataResult.Unavailable(UnavailableReason.ProviderFailed)
        beforeContactBatch()
        val removals = changes.filterIsInstance<ContactChange.RemovePortraitPhoto>()
        if (removals.any { change -> fields.none { it[Data._ID] == change.rowId && it.matches(change.key) } }) {
            return DataResult.Unavailable(UnavailableReason.ProviderFailed)
        }
        applied += changes
        var added: Long? = null
        for (change in changes) {
            when (change) {
                ContactChange.NewRawContact -> {
                    val contact = ++nextRow
                    contacts += mutableMapOf(Contacts._ID to contact, Contacts.LOOKUP_KEY to "new-$contact")
                    added = addRaw(contact)
                }

                is ContactChange.AddData -> {
                    val raw = change.rawContact ?: checkNotNull(added)
                    val id = addField(raw, change.mimeType, null)
                    fields.single { it[Data._ID] == id }.putAll(change.values)
                }

                is ContactChange.ChangeData ->
                    fields.single { it[Data._ID] == change.rowId }.putAll(change.values)

                is ContactChange.RemoveData -> fields.removeAll { it[Data._ID] == change.rowId }

                is ContactChange.AddPortraitPhoto -> {
                    val id = addField(change.key.rawContact, Photo.CONTENT_ITEM_TYPE, null)
                    fields.single { it[Data._ID] == id }.apply {
                        put(Data.DATA13, id.toString())
                        put(Data.DATA14, change.key.tag)
                        put(Data.DATA_VERSION, PORTRAIT_PHOTO_VERSION)
                        put(Data.IS_SUPER_PRIMARY, 1)
                        put(Photo.PHOTO, change.picture)
                    }
                }

                is ContactChange.RemovePortraitPhoto -> fields.removeAll { it[Data._ID] == change.rowId }

                is ContactChange.Join -> if (!keepsApart) join(change.first, change.second)
            }
        }
        announce(calls = false)
        return DataResult.Ready(added)
    }

    private fun Columns.matches(key: PortraitPhotoKey) =
        this[Data.CONTACT_ID] == key.contact && this[Data.RAW_CONTACT_ID] == key.rawContact &&
            this[Data.MIMETYPE] == Photo.CONTENT_ITEM_TYPE && this[Data.DATA13] == this[Data._ID].toString() &&
            this[Data.DATA14] == key.tag &&
            this[Data.DATA_VERSION] == PORTRAIT_PHOTO_VERSION

    private fun join(first: Long, second: Long) {
        val into = contactOf(first)
        val from = contactOf(second)
        if (into == from) return
        rawContacts.filter { it[RawContacts.CONTACT_ID] == from }.forEach { it[RawContacts.CONTACT_ID] = into }
        phones.filter { it[Phone.CONTACT_ID] == from }.forEach { it[Phone.CONTACT_ID] = into }
        val old = contacts.single { it[Contacts._ID] == from }
        movedKeys[old[Contacts.LOOKUP_KEY] as String] =
            contacts.single { it[Contacts._ID] == into }[Contacts.LOOKUP_KEY] as String
        contacts.remove(old)
    }

    override fun writeVcards(lookupKeys: List<String>, destination: String): DataResult<Int> {
        blocker(Table.Contacts)?.let { return DataResult.Unavailable(it) }
        if (failing || destination == unwritable) return DataResult.Unavailable(UnavailableReason.ProviderFailed)
        val readable = lookupKeys.filterNot { it in unreadableCards }
        documents[destination] = readable
        return DataResult.Ready(readable.size)
    }

    private fun matcher(selection: String?, args: List<String>): (Columns) -> Boolean {
        if (selection == null) return { true }
        // A page that starts past a row already read.
        if (selection.startsWith("$ID > ")) {
            val last = selection.removePrefix("$ID > ").toLong()
            return { row -> repeatsFirstPage || row.long(ID) > last }
        }
        val next = " AND $ID > "
        if (next in selection) {
            val before = matcher(selection.substringBefore(next), args)
            val last = selection.substringAfter(next).toLong()
            return { row -> (repeatsFirstPage || row.long(ID) > last) && before(row) }
        }
        // A page of the call log that starts past a row already read.
        val past = " AND $olderThanCursor"
        if (selection.endsWith(past)) {
            val before = matcher(selection.removeSuffix(past), args.dropLast(CURSOR_ARGS))
            val (date, sameDate, id) = args.takeLast(CURSOR_ARGS).map(String::toLong)
            check(date == sameDate)
            return { row ->
                val at = row.long(Calls.DATE)
                before(row) && (at < date || (at == date && row.long(Calls._ID) < id))
            }
        }
        val column = selection.substringBefore(' ')
        return when {
            selection == "$column != ?" -> { row -> row[column].toString() != args.single() }

            selection.startsWith("$column IN (") && selection.count { it == '?' } == args.size ->
                { row -> row[column].toString() in args }

            else -> error("Unexpected selection: $selection")
        }
    }

    override fun update(table: Table, values: Map<String, Int>, selection: String?, args: List<String>): WriteResult {
        blocker(table, write = true)?.let { return WriteResult.Unavailable(it) }
        if (failing) return WriteResult.Unavailable(UnavailableReason.ProviderFailed)
        val rows = rows(table).filter(matcher(selection, args))
        rows.forEach { it.putAll(values) }
        announce(table == Table.Calls)
        return WriteResult.Done(rows.size)
    }

    override fun delete(table: Table, selection: String, args: List<String>): WriteResult {
        blocker(table, write = true)?.let { return WriteResult.Unavailable(it) }
        if (failing) return WriteResult.Unavailable(UnavailableReason.ProviderFailed)
        check(table == Table.Calls) { "Only calls are deleted" }
        val wanted = matcher(selection, args)
        val before = calls.size
        calls.removeAll(wanted)
        announce(calls = true)
        return WriteResult.Done(before - calls.size)
    }

    override fun observe(table: Table, onChange: () -> Unit): AutoCloseable? {
        if (blocker(table) != null) return null
        val observer = (table == Table.Calls) to onChange
        observers += observer
        return AutoCloseable { observers -= observer }
    }

    private fun Columns.long(column: String) = (this[column] as Number).toLong()

    private class FakeRow(private val columns: Columns) : Row {
        override fun text(column: String): String? = columns[column]?.toString()

        override fun number(column: String): Long? = (columns[column] as? Number)?.toLong()
    }
}
